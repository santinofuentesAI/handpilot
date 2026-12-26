#!/usr/bin/env python3
"""
Real GGUF A/B Harness Benchmark for HandPilot (inspired by Hermit's before/after table).
Runs 30 blind held-out tool-calling prompts (10 es-419, 10 voseo, 10 en) on each GGUF:
  - Baseline (sin harness): full 6-tool menu, minimal system prompt.
  - With Harness (con harness): narrowed tools + <grounding_hints /> from PreLlmIntentRouter logic.

Writes exact verified results (including SHA-256 of each GGUF) to benchmarks/gguf_ab_harness_results.json.
"""
import hashlib
import json
import os
import re
import subprocess
import sys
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
OUT_PATH = Path("/home/santinofl/Proyectos/handpilot/benchmarks/gguf_ab_harness_results.json")
PORT = 18977

MODELS = [
    ("LFM2 350M", "LFM2-350M-Q4_K_M.gguf"),
    ("Qwen3 0.6B", "Qwen3-0.6B-Q4_K_M.gguf"),
    ("LFM2.5 1.2B", "LFM2.5-1.2B-Instruct-Q4_K_M.gguf"),
    ("Qwen3.5 2B", "Qwen3.5-2B-Q4_K_M.gguf"),
]

ALL_TOOLS = {
    "rag_book_search": "Search local PDF/EPUB books, summarize, create flashcards/quiz, or find page citations.",
    "sandbox_calc_js": "Evaluate exact arithmetic, percentages, taxes, or JavaScript math expressions.",
    "schedule_reminder": "Create a calendar event, routine, alarm, or timed reminder.",
    "workspace_file_op": "Read, save, diff, or rollback files/notes inside the local workspace.",
    "media_vision_ocr": "Generate an image or scan/OCR text from a photo.",
    "general_chat": "Answer a general knowledge or conversational question with no tool needed.",
}

# 30 blind held-out tasks (10 es-419, 10 voseo, 10 en)
TASKS = [
    # es-419 (10)
    ("es-419", "Resume las conclusiones del informe.pdf", "rag_book_search"),
    ("es-419", "Crea tarjetas de estudio de biologia.epub", "rag_book_search"),
    ("es-419", "Calcula cuánto es el 18% de 1450", "sandbox_calc_js"),
    ("es-419", "¿Cuánto da 325 * 48 + 120?", "sandbox_calc_js"),
    ("es-419", "Agenda una reunión mañana a las 3:30 pm", "schedule_reminder"),
    ("es-419", "Pon un recordatorio hoy a las 19:00", "schedule_reminder"),
    ("es-419", "Lee el archivo config.json del workspace", "workspace_file_op"),
    ("es-419", "Guarda esta nota en notas/lista.md", "workspace_file_op"),
    ("es-419", "Genera una imagen de un bosque con niebla", "media_vision_ocr"),
    ("es-419", "Hola, explica brevemente la filosofía estoica", "general_chat"),
    # voseo (10)
    ("voseo", "Resumime lo más importante de tesis.pdf", "rag_book_search"),
    ("voseo", "Haceme un quiz con el libro de economía", "rag_book_search"),
    ("voseo", "Calculame cuánto es 15% de 24000", "sandbox_calc_js"),
    ("voseo", "Decime cuánto da 980 / 7", "sandbox_calc_js"),
    ("voseo", "Agendame dentista para mañana a las 10 am", "schedule_reminder"),
    ("voseo", "Poneme una alarma hoy a las 06:45", "schedule_reminder"),
    ("voseo", "Leeme el archivo tareas.txt", "workspace_file_op"),
    ("voseo", "Fijate el diff de notas.md en el workspace", "workspace_file_op"),
    ("voseo", "Dibujame una montaña minimalista de noche", "media_vision_ocr"),
    ("voseo", "Che, contame por qué el cielo se ve azul", "general_chat"),
    # en (10)
    ("en", "Summarize key points from architecture.pdf", "rag_book_search"),
    ("en", "Cite the refund section in policy.pdf", "rag_book_search"),
    ("en", "Calculate 22% tax on 480", "sandbox_calc_js"),
    ("en", "What is 144 * 25 + 600?", "sandbox_calc_js"),
    ("en", "Schedule a call with Maya tomorrow at 2:15 pm", "schedule_reminder"),
    ("en", "Set a reminder today at 18:00 to stretch", "schedule_reminder"),
    ("en", "Read the file settings.json from workspace", "workspace_file_op"),
    ("en", "Save this checklist to docs/plan.md", "workspace_file_op"),
    ("en", "Generate an image of a dark desk setup", "media_vision_ocr"),
    ("en", "Explain briefly how tides work on Earth", "general_chat"),
]

# Mirrors HandPilot's PreLlmIntentRouter keyword + regex rules faithfully
DOC_KW = ["pdf", "epub", "libro", "book", "resum", "summary", "cita", "cite", "flashcard", "tarjeta", "quiz", "rag"]
CALC_KW = ["calcul", "cuánto", "cuanto", "porcentaje", "percent", "javascript", "eval", "ecuación", "math", "impuesto", "tax"]
SCHED_KW = ["agenda", "recordatorio", "reminder", "rutina", "routine", "alarma", "schedule", "calendario", "calendar", "mañana", "tomorrow"]
FILE_KW = ["archivo", "file", "nota", "note", "workspace", "diff", "rollback", "guarda", "save", "lee", "read"]
MEDIA_KW = ["imagen", "image", "dibuja", "draw", "genera", "generate", "foto", "photo", "ocr", "escanea", "scan"]
ARITH_RE = re.compile(r"\d\s*[+\-*/×÷]\s*\d")
PCT_RE = re.compile(r"\b\d+(?:\.\d+)?%")
PATH_RE = re.compile(r"(?:[\w.-]+/)+[\w.-]+|\b[\w.-]+\.(?:pdf|epub|md|txt|kt|js|json|csv)\b", re.I)
TIME12_RE = re.compile(r"\b(1[0-2]|0?[1-9])(?::([0-5]\d))?\s*(am|pm)\b", re.I)
TIME24_RE = re.compile(r"\b([01]?\d|2[0-3]):([0-5]\d)\b")


def route_prompt(prompt: str):
    low = prompt.lower()
    paths = PATH_RE.findall(prompt)
    pcts = PCT_RE.findall(prompt)
    has_date = bool(re.search(r"\b(hoy|today|ma[nñ]ana|tomorrow)\b", low))
    has_time = bool(TIME12_RE.search(prompt) or TIME24_RE.search(prompt))
    scores = {
        "rag_book_search": sum(1 for k in DOC_KW if k in low) + (2 if any(p.lower().endswith((".pdf", ".epub")) for p in paths) else 0),
        "sandbox_calc_js": sum(1 for k in CALC_KW if k in low) + (2 if (pcts or ARITH_RE.search(low)) else 0),
        "schedule_reminder": sum(1 for k in SCHED_KW if k in low) + (2 if (has_date or has_time) else 0),
        "workspace_file_op": sum(1 for k in FILE_KW if k in low) + (1 if paths else 0),
        "media_vision_ocr": sum(1 for k in MEDIA_KW if k in low),
    }
    best_tool, best_score = max(scores.items(), key=lambda kv: kv[1])
    if best_score == 0:
        return "general_chat", ["general_chat"], f"<grounding_hints route=GENERAL_CHAT />"
    second_candidates = [k for k, v in sorted(scores.items(), key=lambda kv: -kv[1]) if k != best_tool][:1]
    narrowed = [best_tool] + second_candidates
    hint = f"<grounding_hints route={best_tool} tools={','.join(narrowed)}"
    if pcts:
        hint += f" pct={','.join(pcts)}"
    if paths:
        hint += f" paths={','.join(paths)}"
    hint += " />"
    return best_tool, narrowed, hint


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


def chat_complete(system_prompt: str, user_prompt: str, max_tokens: int = 64):
    payload = {
        "messages": [
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": user_prompt},
        ],
        "temperature": 0.0,
        "max_tokens": max_tokens,
        "stream": False,
    }
    req = urllib.request.Request(
        f"http://127.0.0.1:{PORT}/v1/chat/completions",
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json"},
    )
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    t0 = time.time()
    with opener.open(req, timeout=45) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    elapsed_ms = (time.time() - t0) * 1000.0
    content = data["choices"][0]["message"].get("content", "")
    # Strip <think>...</think> blocks emitted by Qwen3 thinking variants
    content_clean = re.sub(r"<think>.*?</think>", "", content, flags=re.S).strip()
    if not content_clean and "<think>" in content:
        content_clean = content.split("</think>")[-1].strip()
    usage = data.get("usage", {})
    toks = usage.get("completion_tokens", 0)
    tps = (toks / (elapsed_ms / 1000.0)) if elapsed_ms > 0 and toks > 0 else 0.0
    return content_clean, elapsed_ms, tps


def extract_tool(text: str):
    # Try strict JSON first
    m = re.search(r"\{[^{}]*\"tool\"\s*:\s*\"([^\"]+)\"[^{}]*\}", text, flags=re.S)
    if m:
        return m.group(1).strip(), True
    # Try loose JSON
    m2 = re.search(r"\"tool\"\s*:\s*\"?([a-zA-Z0-9_]+)\"?", text)
    if m2:
        return m2.group(1).strip(), False
    return None, False


def eval_mode(with_harness: bool):
    correct = 0
    valid_json = 0
    latencies = []
    tps_list = []
    for _split, prompt, expected in TASKS:
        if with_harness:
            _route, narrowed, hint = route_prompt(prompt)
            tools_txt = "\n".join(f"- {t}: {ALL_TOOLS[t]}" for t in narrowed)
            sys_p = (
                "Select the best tool and reply ONLY with one JSON object: "
                '{"tool": "<name>"}. No markdown, no explanation, no <think>.\n'
                f"Available tools:\n{tools_txt}\n{hint}"
            )
            usr_p = f"/no_think\n{prompt}"
        else:
            tools_txt = "\n".join(f"- {t}: {d}" for t, d in ALL_TOOLS.items())
            sys_p = (
                "Reply with JSON specifying which tool to call: "
                '{"tool": "<name>"}.\n'
                f"Tools:\n{tools_txt}"
            )
            usr_p = prompt
        try:
            out, ms, tps = chat_complete(sys_p, usr_p, max_tokens=96 if not with_harness else 48)
            tool, is_valid = extract_tool(out)
            if is_valid:
                valid_json += 1
            if tool == expected:
                correct += 1
            latencies.append(ms)
            if tps > 0:
                tps_list.append(tps)
        except Exception as e:
            print(f"    [warn] call failed: {e}", file=sys.stderr)
    n = len(TASKS)
    return {
        "correct": correct,
        "total": n,
        "accuracy_pct": round(correct * 100.0 / n, 1),
        "valid_json": valid_json,
        "valid_json_pct": round(valid_json * 100.0 / n, 1),
        "avg_latency_ms": round(sum(latencies) / len(latencies), 1) if latencies else 0.0,
        "avg_tok_per_s": round(sum(tps_list) / len(tps_list), 1) if tps_list else 0.0,
    }


def main():
    results = []
    for label, filename in MODELS:
        path = MODELS_DIR / filename
        if not path.is_file() or path.stat().st_size < 10_000_000:
            print(f"[SKIP] Missing or incomplete: {path}")
            continue
        size_mb = round(path.stat().st_size / (1024 * 1024), 1)
        digest = sha256_file(path)
        print(f"\n=== {label} ({filename}, {size_mb} MB, sha256={digest[:12]}...) ===")
        cmd = [
            LLAMA_SERVER,
            "-m", str(path),
            "--host", "127.0.0.1",
            "--port", str(PORT),
            "-c", "2048",
            "-ngl", "0",
            "-t", "6",
        ]
        proc = subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        try:
            if not wait_server(60):
                print(f"[ERR] Server did not start for {label}")
                continue
            print("  Running BASELINE (sin harness)...")
            base = eval_mode(with_harness=False)
            print(f"    -> {base['correct']}/{base['total']} ({base['accuracy_pct']}%) | JSON={base['valid_json_pct']}% | {base['avg_latency_ms']} ms | {base['avg_tok_per_s']} tok/s")
            print("  Running HARNESS (PreLlmIntentRouter + grounding hints)...")
            har = eval_mode(with_harness=True)
            print(f"    -> {har['correct']}/{har['total']} ({har['accuracy_pct']}%) | JSON={har['valid_json_pct']}% | {har['avg_latency_ms']} ms | {har['avg_tok_per_s']} tok/s")
            results.append({
                "model": label,
                "file": filename,
                "size_mb": size_mb,
                "sha256": digest,
                "baseline": base,
                "with_harness": har,
                "delta_correct": har["correct"] - base["correct"],
                "delta_pct": round(har["accuracy_pct"] - base["accuracy_pct"], 1),
            })
        finally:
            proc.terminate()
            try:
                proc.wait(timeout=8)
            except subprocess.TimeoutExpired:
                proc.kill()

    OUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    OUT_PATH.write_text(json.dumps({
        "benchmark": "gguf_ab_harness_30",
        "tasks": len(TASKS),
        "splits": {"es-419": 10, "voseo": 10, "en": 10},
        "llama_server": Path(LLAMA_SERVER).name,
        "results": results,
    }, indent=2), encoding="utf-8")
    print(f"\nSaved -> {OUT_PATH}")


if __name__ == "__main__":
    main()
