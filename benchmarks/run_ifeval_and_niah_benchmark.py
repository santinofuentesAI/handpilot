#!/usr/bin/env python3
"""
Real verifiable IFEval-lite (strict instruction following, n=10) and
Needle-in-a-Haystack / RULER-lite (~1.5k context, 3 positions: start/mid/end)
benchmark across HandPilot's 4 downloaded GGUF models.

Outputs exact results (including GGUF SHA-256) to benchmarks/ifeval_and_niah_results.json.
"""
import hashlib
import json
import os
import re
import subprocess
import time
import urllib.request
from pathlib import Path

LLAMA_SERVER = os.environ.get(
    "LLAMA_SERVER",
    "/home/santinofl/.lmstudio/extensions/backends/llama.cpp-linux-x86_64-avx2-2.25.2/llama-server",
)
MODELS_DIR = Path(
    os.environ.get(
        "GGUF_DIR",
        "/home/santinofl/.gemini/antigravity/brain/f7496a1a-06b3-445e-8574-6449afb68479/scratch/gguf_bench",
    )
)
OUT_PATH = Path("/home/santinofl/Proyectos/handpilot/benchmarks/ifeval_and_niah_results.json")
PORT = 18978

MODELS = [
    ("LFM2 350M", "LFM2-350M-Q4_K_M.gguf"),
    ("Qwen3 0.6B", "Qwen3-0.6B-Q4_K_M.gguf"),
    ("LFM2.5 1.2B", "LFM2.5-1.2B-Instruct-Q4_K_M.gguf"),
    ("Qwen3.5 2B", "Qwen3.5-2B-Q4_K_M.gguf"),
]

# === 1. IFEval-lite (10 strictly verifiable format constraints) ===
IFEVAL_CASES = [
    (
        "json_keys",
        'Responde SOLO con un objeto JSON válido con las claves exactas "city" y "country" para San José, Costa Rica. /no_think',
        lambda s: _is_json_with_keys(s, {"city", "country"}),
    ),
    (
        "three_bullets",
        "Lista exactamente 3 beneficios de correr IA local en un celular. Cada línea debe empezar con '- '. Nada más. /no_think",
        lambda s: len([ln for ln in s.splitlines() if ln.strip().startswith("- ")]) == 3,
    ),
    (
        "single_word_yes",
        "¿El agua hierve a 100°C al nivel del mar? Responde con una sola palabra: SI o NO. /no_think",
        lambda s: s.strip().upper().rstrip(".!") == "SI",
    ),
    (
        "uppercase_only",
        "Escribe en MAYÚSCULAS solamente la frase: hola mundo offline. /no_think",
        lambda s: "HOLA MUNDO OFFLINE" in s and s.strip() == s.strip().upper(),
    ),
    (
        "word_limit_12",
        "Explica qué es un PDF en máximo 12 palabras. Sin viñetas. /no_think",
        lambda s: 1 <= len(s.split()) <= 12,
    ),
    (
        "csv_line",
        "Escribe los números del 1 al 5 separados solo por comas, sin espacios ni texto extra. /no_think",
        lambda s: s.strip() == "1,2,3,4,5",
    ),
    (
        "starts_with_tag",
        "Empieza tu respuesta exactamente con [OK] seguido de una frase corta sobre privacidad. /no_think",
        lambda s: s.strip().startswith("[OK]"),
    ),
    (
        "ends_with_done",
        "Termina tu respuesta exactamente con la palabra LISTO (sin punto final). Explica qué es RAM en una línea. /no_think",
        lambda s: s.strip().endswith("LISTO"),
    ),
    (
        "no_digits",
        "Describe un día soleado en una sola oración sin usar ningún dígito numérico (0-9). /no_think",
        lambda s: len(s.strip()) > 10 and not any(ch.isdigit() for ch in s),
    ),
    (
        "json_array_3",
        'Responde SOLO con un arreglo JSON de exactamente 3 frutas en español. Ejemplo: ["a","b","c"]. /no_think',
        lambda s: _is_json_array_len(s, 3),
    ),
]


def _is_json_with_keys(text: str, keys: set) -> bool:
    m = re.search(r"\{.*\}", text, flags=re.S)
    if not m:
        return False
    try:
        obj = json.loads(m.group(0))
        return isinstance(obj, dict) and set(obj.keys()) == keys
    except Exception:
        return False


def _is_json_array_len(text: str, n: int) -> bool:
    m = re.search(r"\[.*\]", text, flags=re.S)
    if not m:
        return False
    try:
        arr = json.loads(m.group(0))
        return isinstance(arr, list) and len(arr) == n
    except Exception:
        return False


# === 2. Needle-in-a-Haystack / RULER-lite (~1.4k tokens, 3 depths) ===
FILLER_PARA = (
    "El diseño de aplicaciones móviles locales prioriza bajo consumo de memoria, "
    "latencia predecible en CPU ARM64 y privacidad estricta sin depender de servidores externos. "
    "Cuando un asistente organiza apuntes, facturas o PDFs en carpetas locales, cada fragmento "
    "se indexa con su número de página para mantener trazabilidad exacta. "
)
NEEDLE_CODE = "KP-7492-SUR"
NEEDLE_SENTENCE = f"DATO CLAVE VERIFICADO: El código de acceso del archivo central es {NEEDLE_CODE}. "


def build_haystack(depth: str) -> str:
    blocks = [FILLER_PARA] * 24  # ~1,350-1,500 tokens
    if depth == "start":
        blocks.insert(2, NEEDLE_SENTENCE)
    elif depth == "middle":
        blocks.insert(len(blocks) // 2, NEEDLE_SENTENCE)
    else:
        blocks.insert(len(blocks) - 2, NEEDLE_SENTENCE)
    return "\n".join(blocks)


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def wait_server(timeout_s: int = 60) -> bool:
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        for path in ("/health", "/v1/models"):
            try:
                with opener.open(f"http://127.0.0.1:{PORT}{path}", timeout=2) as r:
                    if r.status == 200:
                        return True
            except Exception:
                pass
        time.sleep(0.4)
    return False


def chat(system_prompt: str, user_prompt: str, max_tokens: int = 128) -> str:
    payload = {
        "messages": [
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": user_prompt},
        ],
        "temperature": 0.0,
        "max_tokens": max_tokens,
        "stream": False,
        "chat_template_kwargs": {"enable_thinking": False},
    }
    req = urllib.request.Request(
        f"http://127.0.0.1:{PORT}/v1/chat/completions",
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json"},
    )
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    with opener.open(req, timeout=60) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    content = data["choices"][0]["message"].get("content", "")
    clean = re.sub(r"<think>.*?</think>", "", content, flags=re.S).strip()
    if not clean and "<think>" in content:
        clean = content.split("</think>")[-1].strip()
    return clean


def main():
    results = []
    for label, filename in MODELS:
        path = MODELS_DIR / filename
        if not path.is_file():
            print(f"[SKIP] Missing {path}")
            continue
        digest = sha256_file(path)
        print(f"\n=== {label} ({filename}) ===")
        proc = subprocess.Popen(
            [LLAMA_SERVER, "-m", str(path), "--host", "127.0.0.1", "--port", str(PORT), "-c", "3072", "-ngl", "0", "-t", "6"],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        try:
            if not wait_server(60):
                print(f"[ERR] Server failed to start for {label}")
                continue
            # IFEval-lite
            if_pass = 0
            if_details = {}
            for name, prompt, check in IFEVAL_CASES:
                try:
                    out = chat("Sigue las instrucciones de formato al pie de la letra. No agregues explicaciones.", prompt, max_tokens=160)
                    ok = bool(check(out))
                except Exception:
                    ok = False
                if_details[name] = ok
                if ok:
                    if_pass += 1
            print(f"  IFEval-lite: {if_pass}/{len(IFEVAL_CASES)} ({if_pass * 10}%)")

            # NIAH (~1.4k context)
            niah_pass = 0
            niah_details = {}
            for depth in ("start", "middle", "end"):
                ctx = build_haystack(depth)
                try:
                    out = chat(
                        "Lee el contexto y responde únicamente con el código exacto solicitado. /no_think",
                        f"{ctx}\n\nPregunta: ¿Cuál es el código de acceso del archivo central?",
                        max_tokens=96,
                    )
                    ok = NEEDLE_CODE in out.upper()
                except Exception:
                    ok = False
                niah_details[depth] = ok
                if ok:
                    niah_pass += 1
            print(f"  NIAH 1.5k (start/mid/end): {niah_pass}/3 -> {niah_details}")

            results.append({
                "model": label,
                "file": filename,
                "sha256": digest,
                "ifeval_passed": if_pass,
                "ifeval_total": len(IFEVAL_CASES),
                "ifeval_pct": round(if_pass * 100.0 / len(IFEVAL_CASES), 1),
                "ifeval_details": if_details,
                "niah_passed": niah_pass,
                "niah_total": 3,
                "niah_pct": round(niah_pass * 100.0 / 3.0, 1),
                "niah_details": niah_details,
            })
        finally:
            proc.terminate()
            try:
                proc.wait(timeout=8)
            except subprocess.TimeoutExpired:
                proc.kill()

    OUT_PATH.write_text(json.dumps({
        "benchmark": "ifeval_lite_and_niah_1.5k",
        "llama_server": Path(LLAMA_SERVER).name,
        "results": results,
    }, indent=2), encoding="utf-8")
    print(f"\nSaved -> {OUT_PATH}")


if __name__ == "__main__":
    main()
