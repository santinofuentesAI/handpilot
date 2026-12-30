package com.mobilebot.app.ui

/**
 * Generates and normalizes self-contained offline HTML5/CSS/JS micro-apps rendered
 * live inside chat bubbles via HandPilot's zero-network WebView sandbox.
 */
object MicroAppBuilder {

    data class BuiltMicroApp(
        val id: String,
        val title: String,
        val intro: String,
        val html: String,
    )

    private val microAppIntentRegex = Regex(
        pattern = """\b(haz|hazme|haceme|hacer|crea|creame|crear|arma|armame|armar|construye|construyeme|construir|programa|programame|programar|genera|generame|generar|diseña|diseñame|dame|pon|ponme|quiero|jugar|juguemos|puedes|lanzar|tirar|girar|elegir|sortear|make|build|create|play|write|flip|roll|spin)\b.{0,60}\b(juego|videojuego|minijuego|game|snake|serpiente|culebrita|pong|tetris|2048|memoria|parejas|memory|gato|tic[\s-]?tac[\s-]?toe|tres\s+en\s+raya|calculad\w*|calculator|cron[oó]metro|temporizador|timer|pomodoro|tracker|checklist|todo\s*list|lista\s+de\s+tareas|notas|mini[\s-]?app|micro[\s-]?app|app\s+interactiva|html|conversor|convertidor|converter|simulador|flashcards|dado|dados|ruleta|moneda|cara\s+o\s+cruz|loter[ií]a|rifa|sorteo|n[uú]mero\w*|piedra|papel|tijera|bola\s*8|equipos?|contraseñ\w*|password|vueltas?|laps?|visor\s*3d|modelo\s*3d|3d)\b""",
        options = setOf(RegexOption.IGNORE_CASE),
    )

    private val directGameRegex = Regex(
        pattern = """^\s*(?:juego\s+(?:de\s+)?|mini[\s-]?app\s+(?:de\s+)?)?(snake|serpiente|culebrita|2048|memoria|parejas|gato|tic[\s-]?tac[\s-]?toe|tres\s+en\s+raya|pomodoro|cron[oó]metro|temporizador|calculad\w*(?:\s+cient[ií]f\w*)?|checklist|todo\s*list|conversor|dado|dados|ruleta|moneda|cara\s+o\s+cruz|loter[ií]a|bola\s*8|piedra\s+papel\s+o\s+tijera|equipos|contraseñas?|visor\s*3d|3d)\s*[\?!\.]*\s*$""",
        options = setOf(RegexOption.IGNORE_CASE),
    )

    fun isMicroAppRequest(prompt: String): Boolean {
        val clean = prompt.trim()
        if (clean.isEmpty()) return false
        val lower = clean.lowercase()
        if (lower.contains("piedra") && lower.contains("papel") && lower.contains("tijera")) return true
        return directGameRegex.matches(clean) || microAppIntentRegex.containsMatchIn(clean)
    }

    /**
     * Returns an instant verified offline micro-app for popular requests so even small
     * local models (0.6B–1.5B) deliver a genuinely playable, touch-friendly app inside chat.
     */
    fun buildBuiltInMicroApp(prompt: String): BuiltMicroApp? {
        val p = prompt.lowercase()
        val hasCreateVerb = isMicroAppRequest(prompt)
        if (!hasCreateVerb) return null

        return when {
            Regex("""\b(snake|serpiente|culebrita)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "snake",
                title = "Snake",
                intro = "Listo — armé **Snake** corriendo aquí mismo en modo offline. Usa los botones táctiles o desliza el dedo dentro del tablero para jugar.",
                html = SNAKE_HTML,
            )
            Regex("""\b(tic[\s-]?tac[\s-]?toe|tres\s+en\s+raya|gato)\b""").containsMatchIn(p) &&
                !Regex("""\b(mascota|animal|foto|imagen|dibuja)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "tictactoe",
                title = "Tres en raya",
                intro = "Aquí tienes **Tres en raya** jugable dentro del chat (contra IA local o en modo 2 jugadores).",
                html = TICTACTOE_HTML,
            )
            Regex("""\b(calculad\w*|calculator)\b""").containsMatchIn(p) &&
                Regex("""\b(cient[ií]f\w*|scientific|sin|sen|cos|tan|log|ra[ií]z|potenc)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "scientific_calculator",
                title = "Calculadora científica",
                intro = "Listo — aquí tienes una **Calculadora científica** completa 100% offline dentro del chat (DEG/RAD, trigonometría, logaritmos, potencias y raíces).",
                html = SCIENTIFIC_CALCULATOR_HTML,
            )
            Regex("""\b(calculad\w*|calculator)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "calculator",
                title = "Calculadora",
                intro = "Creé esta **Calculadora** interactiva 100% offline dentro del chat.",
                html = CALCULATOR_HTML,
            )
            Regex("""\b(pomodoro|cron[oó]metro|temporizador|timer)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "pomodoro",
                title = "Pomodoro & Cronómetro",
                intro = "Aquí tienes un **Pomodoro & Cronómetro** listo para usar sin salir del chat.",
                html = POMODORO_HTML,
            )
            Regex("""\b(todo\s*list|lista\s+de\s+tareas|checklist|tracker\s+de\s+tareas)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "checklist",
                title = "Tareas rápidas",
                intro = "Listo — tu **Checklist interactivo** está activo aquí mismo.",
                html = CHECKLIST_HTML,
            )
            Regex("""\b(memoria|parejas|memory)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "memory",
                title = "Juego de Memoria",
                intro = "Armé este juego de **Memoria** 100% offline. Encuentra todos los pares en el menor número de intentos.",
                html = MEMORY_HTML,
            )
            Regex("""\b(visor\s*3d|modelo\s*3d|malla\s*3d|obj|3d)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "viewer_3d",
                title = "Visor 3D Offline",
                intro = "Listo — aquí tienes el **Visor 3D Offline**. Arrastra para rotar 360°, usa zoom, cambia de figura o carga tu propio archivo `.obj`.",
                html = VIEWER_3D_HTML,
            )
            Regex("""\b(moneda|cara\s+o\s+cruz|coin)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "coin_flip",
                title = "Lanzar moneda",
                intro = "Aquí tienes una **Moneda animada** 3D 100% offline. Toca para lanzarla.",
                html = COIN_FLIP_HTML,
            )
            Regex("""\b(loter[ií]a|rifa|00\s*(al|a|-)\s*99)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "lottery",
                title = "Lotería 00–99",
                intro = "Listo — armé tu **Lotería animada (00 al 99)** 100% offline.",
                html = LOTTERY_HTML,
            )
            Regex("""\b(n[uú]meros?|sorteo|aleatori\w*|random|1\s*(al|a|-)\s*100)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "random_number",
                title = "Número al azar",
                intro = "Aquí tienes un **Selector de números al azar** (1 al 100 o el rango que elijas).",
                html = RANDOM_NUM_HTML,
            )
            Regex("""\bruleta\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "roulette",
                title = "Mini Ruleta",
                intro = "Listo — aquí tienes tu **Mini Ruleta giratoria** editable 100% offline.",
                html = ROULETTE_HTML,
            )
            Regex("""\b(dado|dados|dice)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "dice",
                title = "Dados y Azar",
                intro = "Aquí tienes **Dados animados** (D6, D20, Sí/No) sin internet.",
                html = DICE_HTML,
            )
            Regex("""\b(piedra|papel|tijera|rps)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "rps",
                title = "Piedra, Papel o Tijera",
                intro = "Listo — juega **Piedra, Papel o Tijera** contra la IA local.",
                html = RPS_HTML,
            )
            Regex("""\b(bola\s*8|or[aá]culo|8\s*ball)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "magic_8",
                title = "Bola 8 Mágica",
                intro = "Aquí tienes la **Bola 8 Mágica**. Piensa una pregunta y tócala.",
                html = MAGIC8_HTML,
            )
            Regex("""\b(equipos?|teams?)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "teams",
                title = "Equipos al azar",
                intro = "Creé un **Generador de equipos al azar** 100% offline.",
                html = TEAMS_HTML,
            )
            Regex("""\b(contraseñ\w*|password|clave)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "password",
                title = "Generador de contraseñas",
                intro = "Aquí tienes un **Generador de contraseñas seguras** 100% offline.",
                html = PASSWORD_HTML,
            )
            Regex("""\b(vueltas?|laps?)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "stopwatch_laps",
                title = "Cronómetro de vueltas",
                intro = "Listo — tu **Cronómetro con vueltas** está activo aquí mismo.",
                html = LAPS_HTML,
            )
            Regex("""\b(conversor|convertidor|converter)\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "converter",
                title = "Conversor de unidades",
                intro = "Creé un **Conversor de unidades** offline (distancia, peso y temperatura).",
                html = CONVERTER_HTML,
            )
            Regex("""\b2048\b""").containsMatchIn(p) -> BuiltMicroApp(
                id = "game_2048",
                title = "2048",
                intro = "Listo — aquí tienes **2048** jugable con botones o deslizando el dedo.",
                html = GAME_2048_HTML,
            )
            else -> null
        }
    }

    /**
     * Concise instruction appended when the user requests a custom micro-app that does not
     * match a built-in template, nudging small local LLMs to emit clean inline HTML5.
     */
    fun buildCustomMicroAppPromptHint(): String =
        """

[MODO MICRO-APP INLINE]
Responde con una frase corta y UN SOLO bloque ```html ... ``` autocontenido que funcione 100% offline en WebView móvil:
- Incluye <!DOCTYPE html>, <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"> y <title>Nombre Corto</title>.
- Todo el CSS y JS deben ir inline (cero CDNs, cero fetch, cero imágenes externas).
- Fondo oscuro #0A0A0D, tarjetas #141418, texto #F4F4F5, acento #10B981.
- Controles táctiles grandes (botones clicables, sin depender de teclado físico).
- Compacto para caber en ~380px de alto en móvil.
""".trimIndent()

    fun extractMicroAppTitle(code: String): String {
        val m = Regex("""<title[^>]*>([^<]{1,36})</title>""", RegexOption.IGNORE_CASE).find(code)
        val raw = m?.groupValues?.getOrNull(1)?.trim()
        return if (!raw.isNullOrBlank()) raw else "Mini-App"
    }

    /**
     * Wraps partial HTML snippets produced by smaller LLMs with a valid dark mobile shell.
     */
    fun ensureRunnableHtml(raw: String): String {
        val sb = StringBuilder(raw.trim())
        val lower = sb.toString().lowercase()
        val hasOpenStyle = lower.contains("<style") && lower.count { it == '<' } > 0 && !lower.contains("</style>")
        val hasOpenScript = lower.lastIndexOf("<script") > lower.lastIndexOf("</script>")
        if (hasOpenStyle) sb.append("\n</style>")
        if (hasOpenScript) sb.append("\n</script>")
        val fixed = sb.toString()
        val fixedLower = fixed.lowercase()
        if ("<html" in fixedLower && "<body" in fixedLower) {
            return buildString {
                append(fixed)
                if (!fixedLower.contains("</body>")) append("\n</body>")
                if (!fixedLower.contains("</html>")) append("\n</html>")
            }
        }
        return """
<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>Mini-App</title>
<style>
  *{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
  html,body{margin:0;padding:12px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,-apple-system,sans-serif;min-height:100%}
  button{background:#1F1F26;color:#F4F4F5;border:1px solid #2C2C35;border-radius:10px;padding:10px 14px;font-size:14px}
  input,select,textarea{background:#141418;color:#F4F4F5;border:1px solid #2C2C35;border-radius:10px;padding:8px 10px}
</style>
</head>
<body>
$fixed
</body>
</html>
""".trimIndent()
    }

    private const val SNAKE_HTML = """<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>Snake</title>
<style>
  *{box-sizing:border-box;user-select:none;-webkit-user-select:none;-webkit-tap-highlight-color:transparent}
  html,body{margin:0;padding:0;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,-apple-system,sans-serif;height:100%;overflow:hidden;touch-action:none}
  .wrap{display:flex;flex-direction:column;align-items:center;justify-content:space-between;height:100%;padding:10px 12px 12px;gap:8px}
  .hud{display:flex;align-items:center;justify-content:space-between;width:100%;max-width:320px;font-size:12px;color:#A1A1AA}
  .hud b{color:#F4F4F5;font-size:14px;font-variant-numeric:tabular-nums}
  .score-box{display:flex;gap:14px;align-items:center}
  .btn-sm{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:999px;padding:5px 11px;font-size:11px;font-weight:600}
  .stage{position:relative;border-radius:14px;overflow:hidden;border:1px solid #24242D;background:#101015}
  canvas{display:block;width:236px;height:236px;touch-action:none}
  .overlay{position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:10px;background:rgba(10,10,13,0.78);backdrop-filter:blur(4px);text-align:center;padding:12px}
  .overlay.hide{display:none}
  .overlay h3{margin:0;font-size:18px;letter-spacing:-0.02em}
  .overlay p{margin:0;font-size:12px;color:#A1A1AA}
  .play-btn{background:#10B981;color:#052E16;border:none;border-radius:999px;padding:9px 22px;font-size:13px;font-weight:700}
  .pad{display:grid;grid-template-columns:repeat(3,54px);grid-template-rows:repeat(2,42px);gap:6px;margin-top:2px}
  .pad button{background:#16161C;color:#E4E4E7;border:1px solid #282832;border-radius:12px;font-size:16px;font-weight:700;display:flex;align-items:center;justify-content:center;padding:0}
  .pad button:active{background:#22222C;border-color:#10B981;color:#10B981;transform:scale(0.95)}
  .empty{pointer-events:none}
</style>
</head>
<body>
<div class="wrap">
  <div class="hud">
    <div class="score-box">
      <span>PTS <b id="sc">0</b></span>
      <span>MAX <b id="hi">0</b></span>
    </div>
    <button class="btn-sm" id="pauseBtn">Pausa</button>
  </div>
  <div class="stage">
    <canvas id="cv" width="320" height="320"></canvas>
    <div class="overlay" id="ov">
      <h3 id="ovTitle">Snake</h3>
      <p id="ovSub">Desliza o usa las flechas</p>
      <button class="play-btn" id="startBtn">Jugar</button>
    </div>
  </div>
  <div class="pad" aria-label="Controles">
    <div class="empty"></div>
    <button data-dir="0,-1">▲</button>
    <div class="empty"></div>
    <button data-dir="-1,0">◀</button>
    <button data-dir="0,1">▼</button>
    <button data-dir="1,0">▶</button>
  </div>
</div>
<script>
(function(){
  const cv = document.getElementById('cv');
  const ctx = cv.getContext('2d');
  const ov = document.getElementById('ov');
  const ovTitle = document.getElementById('ovTitle');
  const ovSub = document.getElementById('ovSub');
  const scEl = document.getElementById('sc');
  const hiEl = document.getElementById('hi');
  const pauseBtn = document.getElementById('pauseBtn');
  const startBtn = document.getElementById('startBtn');
  const N = 16, S = cv.width / N;
  let snake, dir, nextDir, food, score, best = 0, timer = null, running = false, paused = false;

  function placeFood(){
    while(true){
      const x = Math.floor(Math.random()*N), y = Math.floor(Math.random()*N);
      if(!snake.some(p => p.x===x && p.y===y)){ food = {x,y}; return; }
    }
  }
  function reset(){
    snake = [{x:8,y:8},{x:7,y:8},{x:6,y:8}];
    dir = {x:1,y:0}; nextDir = {x:1,y:0};
    score = 0; paused = false; scEl.textContent = '0';
    pauseBtn.textContent = 'Pausa';
    placeFood();
    draw();
  }
  function draw(){
    ctx.fillStyle = '#101015';
    ctx.fillRect(0,0,cv.width,cv.height);
    ctx.fillStyle = '#17171F';
    for(let y=0;y<N;y++){
      for(let x=0;x<N;x++){
        if((x+y)%2===0) ctx.fillRect(x*S,y*S,S,S);
      }
    }
    // Food
    ctx.fillStyle = '#F97316';
    ctx.beginPath();
    ctx.arc(food.x*S+S/2, food.y*S+S/2, S*0.36, 0, Math.PI*2);
    ctx.fill();
    // Snake
    snake.forEach((p,i)=>{
      const pad = i===0 ? 1.2 : 2;
      ctx.fillStyle = i===0 ? '#34D399' : '#10B981';
      ctx.beginPath();
      const r = i===0 ? 5 : 4;
      const x = p.x*S+pad, y = p.y*S+pad, w = S-pad*2, h = S-pad*2;
      ctx.roundRect ? ctx.roundRect(x,y,w,h,r) : ctx.rect(x,y,w,h);
      ctx.fill();
    });
  }
  function speedMs(){ return Math.max(78, 148 - score*4); }
  function step(){
    if(!running || paused) return;
    dir = nextDir;
    const head = {x: snake[0].x + dir.x, y: snake[0].y + dir.y};
    if(head.x<0 || head.y<0 || head.x>=N || head.y>=N || snake.some(p=>p.x===head.x && p.y===head.y)){
      gameOver(); return;
    }
    snake.unshift(head);
    if(head.x===food.x && head.y===food.y){
      score++; scEl.textContent = String(score);
      if(score>best){ best = score; hiEl.textContent = String(best); }
      placeFood();
      restartLoop();
    } else {
      snake.pop();
    }
    draw();
  }
  function restartLoop(){
    if(timer) clearInterval(timer);
    timer = setInterval(step, speedMs());
  }
  function start(){
    reset();
    running = true;
    ov.classList.add('hide');
    restartLoop();
  }
  function gameOver(){
    running = false;
    if(timer){ clearInterval(timer); timer = null; }
    ovTitle.textContent = 'Fin del juego';
    ovSub.textContent = 'Puntos: ' + score + ' · Récord: ' + best;
    startBtn.textContent = 'Reintentar';
    ov.classList.remove('hide');
  }
  function setDir(dx, dy){
    if(dx === -dir.x && dy === -dir.y) return;
    nextDir = {x:dx, y:dy};
  }
  startBtn.addEventListener('click', start);
  pauseBtn.addEventListener('click', ()=>{
    if(!running) return;
    paused = !paused;
    pauseBtn.textContent = paused ? 'Seguir' : 'Pausa';
  });
  document.querySelectorAll('[data-dir]').forEach(btn=>{
    btn.addEventListener('touchstart', e=>{
      e.preventDefault();
      const [dx,dy] = btn.dataset.dir.split(',').map(Number);
      setDir(dx,dy);
    }, {passive:false});
    btn.addEventListener('click', ()=>{
      const [dx,dy] = btn.dataset.dir.split(',').map(Number);
      setDir(dx,dy);
    });
  });
  window.addEventListener('keydown', e=>{
    if(e.key==='ArrowUp') setDir(0,-1);
    else if(e.key==='ArrowDown') setDir(0,1);
    else if(e.key==='ArrowLeft') setDir(-1,0);
    else if(e.key==='ArrowRight') setDir(1,0);
  });
  let sx=0, sy=0;
  cv.addEventListener('touchstart', e=>{
    const t = e.touches[0]; sx = t.clientX; sy = t.clientY;
  }, {passive:true});
  cv.addEventListener('touchmove', e=>{
    e.preventDefault();
    const t = e.touches[0];
    const dx = t.clientX - sx, dy = t.clientY - sy;
    if(Math.hypot(dx,dy) > 18){
      if(Math.abs(dx) > Math.abs(dy)) setDir(dx>0?1:-1, 0);
      else setDir(0, dy>0?1:-1);
      sx = t.clientX; sy = t.clientY;
    }
  }, {passive:false});
  reset();
})();
</script>
</body>
</html>"""

    private const val TICTACTOE_HTML = """<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>Tres en raya</title>
<style>
  *{box-sizing:border-box;user-select:none;-webkit-tap-highlight-color:transparent}
  html,body{margin:0;padding:12px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,-apple-system,sans-serif;height:100%;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:14px}
  .top{display:flex;justify-content:space-between;align-items:center;width:100%;max-width:260px;font-size:12px;color:#A1A1AA}
  .status{font-size:14px;font-weight:600;color:#F4F4F5}
  .grid{display:grid;grid-template-columns:repeat(3,78px);gap:8px}
  .cell{width:78px;height:78px;background:#141418;border:1px solid #262630;border-radius:14px;font-size:34px;font-weight:700;color:#F4F4F5;display:flex;align-items:center;justify-content:center}
  .cell.x{color:#34D399}
  .cell.o{color:#60A5FA}
  .cell.win{border-color:#10B981;background:#0D241C}
  .row{display:flex;gap:8px}
  button.act{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:999px;padding:7px 14px;font-size:12px;font-weight:600}
</style>
</head>
<body>
  <div class="top">
    <span id="scX">X: 0</span>
    <span id="mode">vs IA</span>
    <span id="scO">O: 0</span>
  </div>
  <div class="status" id="st">Tu turno (X)</div>
  <div class="grid" id="grid"></div>
  <div class="row">
    <button class="act" id="reset">Nueva ronda</button>
    <button class="act" id="toggleMode">Cambiar a 2P</button>
  </div>
<script>
(function(){
  const grid = document.getElementById('grid'), st = document.getElementById('st');
  const scX = document.getElementById('scX'), scO = document.getElementById('scO');
  const modeEl = document.getElementById('mode'), toggleBtn = document.getElementById('toggleMode');
  const wins = [[0,1,2],[3,4,5],[6,7,8],[0,3,6],[1,4,7],[2,5,8],[0,4,8],[2,4,6]];
  let b = Array(9).fill(''), turn = 'X', over = false, vsAi = true, sx = 0, so = 0;

  function check(board){
    for(const w of wins){
      const [a,c,d] = w;
      if(board[a] && board[a]===board[c] && board[a]===board[d]) return {p:board[a], line:w};
    }
    return board.every(Boolean) ? {p:'D', line:[]} : null;
  }
  function render(winLine=[]){
    grid.innerHTML = '';
    b.forEach((v,i)=>{
      const el = document.createElement('button');
      el.className = 'cell' + (v==='X'?' x':v==='O'?' o':'') + (winLine.includes(i)?' win':'');
      el.textContent = v;
      el.onclick = () => play(i);
      grid.appendChild(el);
    });
  }
  function finish(res){
    over = true;
    if(res.p==='X'){ sx++; scX.textContent='X: '+sx; st.textContent='¡Ganó X!'; }
    else if(res.p==='O'){ so++; scO.textContent='O: '+so; st.textContent=vsAi?'Ganó la IA':'¡Ganó O!'; }
    else st.textContent='Empate';
    render(res.line);
  }
  function aiMove(){
    const empty = b.map((v,i)=>v?null:i).filter(v=>v!==null);
    if(!empty.length) return;
    // Try win, then block, then center
    for(const mark of ['O','X']){
      for(const i of empty){
        const copy = [...b]; copy[i]=mark;
        if(check(copy)?.p===mark){ b[i]='O'; return; }
      }
    }
    const pick = empty.includes(4) ? 4 : empty[Math.floor(Math.random()*empty.length)];
    b[pick] = 'O';
  }
  function play(i){
    if(over || b[i]) return;
    b[i] = turn;
    let res = check(b);
    if(res){ finish(res); return; }
    if(vsAi && turn==='X'){
      render();
      st.textContent = 'Pensando...';
      over = true;
      setTimeout(()=>{
        over = false;
        aiMove();
        res = check(b);
        if(res){ finish(res); return; }
        st.textContent = 'Tu turno (X)';
        render();
      }, 220);
      return;
    }
    turn = turn==='X' ? 'O' : 'X';
    st.textContent = 'Turno de ' + turn;
    render();
  }
  function reset(){
    b = Array(9).fill(''); turn = 'X'; over = false;
    st.textContent = vsAi ? 'Tu turno (X)' : 'Turno de X';
    render();
  }
  document.getElementById('reset').onclick = reset;
  toggleBtn.onclick = ()=>{
    vsAi = !vsAi;
    modeEl.textContent = vsAi ? 'vs IA' : '2 jugadores';
    toggleBtn.textContent = vsAi ? 'Cambiar a 2P' : 'Cambiar a IA';
    reset();
  };
  render();
})();
</script>
</body>
</html>"""

    private const val CALCULATOR_HTML = """<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>Calculadora</title>
<style>
  *{box-sizing:border-box;user-select:none;-webkit-tap-highlight-color:transparent}
  html,body{margin:0;padding:12px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,-apple-system,sans-serif;height:100%;display:flex;flex-direction:column;justify-content:flex-end;gap:10px}
  .hist{text-align:right;font-size:12px;color:#71717A;min-height:16px;padding-right:6px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
  .disp{text-align:right;font-size:38px;font-weight:500;letter-spacing:-0.03em;padding:4px 6px 8px;font-variant-numeric:tabular-nums;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
  .keys{display:grid;grid-template-columns:repeat(4,1fr);gap:8px}
  button{height:50px;border:none;border-radius:14px;font-size:19px;font-weight:500;background:#16161C;color:#F4F4F5}
  button:active{transform:scale(0.95);opacity:0.85}
  .fn{background:#23232D;color:#E4E4E7}
  .op{background:#122B22;color:#34D399}
  .eq{background:#10B981;color:#052E16;font-weight:700}
  .zero{grid-column:span 2;text-align:left;padding-left:22px}
</style>
</head>
<body>
  <div class="hist" id="h"></div>
  <div class="disp" id="d">0</div>
  <div class="keys" id="k">
    <button class="fn" data-v="C">C</button>
    <button class="fn" data-v="±">±</button>
    <button class="fn" data-v="%">%</button>
    <button class="op" data-v="/">÷</button>
    <button data-v="7">7</button><button data-v="8">8</button><button data-v="9">9</button><button class="op" data-v="*">×</button>
    <button data-v="4">4</button><button data-v="5">5</button><button data-v="6">6</button><button class="op" data-v="-">−</button>
    <button data-v="1">1</button><button data-v="2">2</button><button data-v="3">3</button><button class="op" data-v="+">+</button>
    <button class="zero" data-v="0">0</button><button data-v=".">.</button><button class="eq" data-v="=">=</button>
  </div>
<script>
(function(){
  const d = document.getElementById('d'), h = document.getElementById('h');
  let cur = '0', prev = null, op = null, fresh = false;
  function fmt(n){
    if(!Number.isFinite(n)) return 'Error';
    return String(Number(n.toPrecision(10)));
  }
  function calc(a, b, o){
    if(o==='+') return a+b;
    if(o==='-') return a-b;
    if(o==='*') return a*b;
    if(o==='/') return b===0 ? NaN : a/b;
    return b;
  }
  function upd(){ d.textContent = cur; }
  document.getElementById('k').addEventListener('click', e=>{
    const v = e.target.dataset?.v; if(!v) return;
    if(v==='C'){ cur='0'; prev=null; op=null; fresh=false; h.textContent=''; upd(); return; }
    if(v==='±'){ cur = cur.startsWith('-') ? cur.slice(1) : (cur==='0'?'0':'-'+cur); upd(); return; }
    if(v==='%'){ cur = fmt(parseFloat(cur)/100); upd(); return; }
    if(['+','-','*','/'].includes(v)){
      if(prev!==null && op && !fresh){ prev = calc(prev, parseFloat(cur), op); cur = fmt(prev); }
      else prev = parseFloat(cur);
      op = v; fresh = true;
      h.textContent = fmt(prev) + ' ' + ({'+':'+','-':'−','*':'×','/':'÷'}[v]);
      upd(); return;
    }
    if(v==='='){
      if(prev===null || !op) return;
      const b = parseFloat(cur);
      h.textContent = fmt(prev) + ' ' + ({'+':'+','-':'−','*':'×','/':'÷'}[op]) + ' ' + b + ' =';
      cur = fmt(calc(prev, b, op));
      prev = null; op = null; fresh = true; upd(); return;
    }
    if(fresh){ cur = v==='.' ? '0.' : v; fresh = false; }
    else if(v==='.'){ if(!cur.includes('.')) cur += '.'; }
    else cur = cur==='0' ? v : cur + v;
    upd();
  });
})();
</script>
</body>
</html>"""

    private const val POMODORO_HTML = """<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>Pomodoro</title>
<style>
  *{box-sizing:border-box;user-select:none;-webkit-tap-highlight-color:transparent}
  html,body{margin:0;padding:16px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,-apple-system,sans-serif;height:100%;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:18px}
  .tabs{display:flex;background:#141418;border:1px solid #262630;border-radius:999px;padding:3px;gap:4px}
  .tab{background:transparent;color:#A1A1AA;border:none;border-radius:999px;padding:6px 14px;font-size:12px;font-weight:600}
  .tab.on{background:#23232D;color:#F4F4F5}
  .time{font-size:56px;font-weight:600;letter-spacing:-0.04em;font-variant-numeric:tabular-nums}
  .sub{font-size:12px;color:#71717A}
  .row{display:flex;gap:10px}
  .pri{background:#10B981;color:#052E16;border:none;border-radius:999px;padding:11px 26px;font-size:14px;font-weight:700}
  .sec{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:999px;padding:11px 20px;font-size:14px;font-weight:600}
</style>
</head>
<body>
  <div class="tabs">
    <button class="tab on" data-m="pomo">Foco 25m</button>
    <button class="tab" data-m="break">Pausa 5m</button>
    <button class="tab" data-m="sw">Cronómetro</button>
  </div>
  <div class="time" id="t">25:00</div>
  <div class="sub" id="s">Listo para empezar</div>
  <div class="row">
    <button class="pri" id="go">Iniciar</button>
    <button class="sec" id="rst">Reiniciar</button>
  </div>
<script>
(function(){
  const t = document.getElementById('t'), s = document.getElementById('s');
  const go = document.getElementById('go'), rst = document.getElementById('rst');
  let mode = 'pomo', sec = 1500, running = false, iv = null;
  function fmt(v){
    const m = Math.floor(v/60), r = v%60;
    return String(m).padStart(2,'0') + ':' + String(r).padStart(2,'0');
  }
  function upd(){ t.textContent = fmt(sec); }
  function stop(){ running=false; if(iv){clearInterval(iv);iv=null;} go.textContent='Iniciar'; }
  function setMode(m){
    stop(); mode = m;
    sec = m==='pomo' ? 1500 : m==='break' ? 300 : 0;
    s.textContent = m==='sw' ? 'Contando hacia arriba' : 'Listo para empezar';
    document.querySelectorAll('.tab').forEach(b=>b.classList.toggle('on', b.dataset.m===m));
    upd();
  }
  go.onclick = ()=>{
    if(running){ stop(); s.textContent='En pausa'; return; }
    running = true; go.textContent='Pausar'; s.textContent='En curso...';
    iv = setInterval(()=>{
      if(mode==='sw'){ sec++; upd(); }
      else if(sec>0){ sec--; upd(); }
      else { stop(); s.textContent='¡Tiempo terminado!'; }
    }, 1000);
  };
  rst.onclick = ()=>setMode(mode);
  document.querySelectorAll('.tab').forEach(b=>b.onclick=()=>setMode(b.dataset.m));
  upd();
})();
</script>
</body>
</html>"""

    private const val CHECKLIST_HTML = """<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>Tareas</title>
<style>
  *{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
  html,body{margin:0;padding:12px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,-apple-system,sans-serif;height:100%;display:flex;flex-direction:column;gap:10px}
  .bar{display:flex;gap:8px}
  input{flex:1;background:#141418;color:#F4F4F5;border:1px solid #282832;border-radius:12px;padding:10px 12px;font-size:14px;outline:none}
  .add{background:#10B981;color:#052E16;border:none;border-radius:12px;padding:0 16px;font-size:18px;font-weight:700}
  .meta{font-size:12px;color:#71717A}
  .list{display:flex;flex-direction:column;gap:6px;overflow-y:auto;flex:1}
  .item{display:flex;align-items:center;gap:10px;background:#141418;border:1px solid #22222B;border-radius:12px;padding:10px 12px}
  .item.done span{text-decoration:line-through;color:#71717A}
  .item span{flex:1;font-size:14px}
  .chk{width:20px;height:20px;border-radius:6px;border:1.5px solid #3F3F4C;background:transparent;color:#052E16;display:flex;align-items:center;justify-content:center;font-size:12px;font-weight:800;padding:0}
  .item.done .chk{background:#10B981;border-color:#10B981}
  .del{background:transparent;border:none;color:#71717A;font-size:16px;padding:2px 6px}
</style>
</head>
<body>
  <div class="bar">
    <input id="inp" placeholder="Nueva tarea..." />
    <button class="add" id="add">+</button>
  </div>
  <div class="meta" id="meta">0 completadas</div>
  <div class="list" id="list"></div>
<script>
(function(){
  const inp = document.getElementById('inp'), list = document.getElementById('list'), meta = document.getElementById('meta');
  let items = [{t:'Probar mini-apps en HandPilot',d:true},{t:'Añadir mi primera tarea',d:false}];
  function render(){
    list.innerHTML = '';
    const done = items.filter(x=>x.d).length;
    meta.textContent = done + ' de ' + items.length + ' completadas';
    items.forEach((it,i)=>{
      const row = document.createElement('div');
      row.className = 'item' + (it.d?' done':'');
      const chk = document.createElement('button');
      chk.className = 'chk'; chk.textContent = it.d ? '✓' : '';
      chk.onclick = ()=>{ items[i].d = !items[i].d; render(); };
      const sp = document.createElement('span'); sp.textContent = it.t;
      const del = document.createElement('button'); del.className='del'; del.textContent='×';
      del.onclick = ()=>{ items.splice(i,1); render(); };
      row.append(chk,sp,del); list.appendChild(row);
    });
  }
  function add(){
    const v = inp.value.trim(); if(!v) return;
    items.unshift({t:v,d:false}); inp.value=''; render();
  }
  document.getElementById('add').onclick = add;
  inp.addEventListener('keydown', e=>{ if(e.key==='Enter') add(); });
  render();
})();
</script>
</body>
</html>"""

    private const val SCIENTIFIC_CALCULATOR_HTML = """<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>Calculadora científica</title>
<style>
  *{box-sizing:border-box;user-select:none;-webkit-tap-highlight-color:transparent}
  html,body{margin:0;padding:10px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,-apple-system,sans-serif;height:100%}
  .card{max-width:340px;margin:0 auto;display:flex;flex-direction:column;gap:8px}
  .top{display:flex;justify-content:space-between;align-items:center;font-size:11px;color:#A1A1AA}
  .mode{background:#18181E;color:#10B981;border:1px solid #2A2A34;border-radius:999px;padding:4px 10px;font-size:11px;font-weight:700}
  .screen{background:#121218;border:1px solid #262630;border-radius:14px;padding:10px 12px;text-align:right;min-height:68px;display:flex;flex-direction:column;justify-content:center}
  .expr{font-size:12px;color:#8E8E98;min-height:16px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
  .val{font-size:26px;font-weight:700;font-variant-numeric:tabular-nums;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
  .grid{display:grid;grid-template-columns:repeat(5,1fr);gap:6px}
  button{background:#16161C;color:#F4F4F5;border:1px solid #282832;border-radius:10px;padding:11px 0;font-size:13px;font-weight:600}
  button:active{transform:scale(0.95);background:#23232E}
  .fn{background:#14141A;color:#93C5FD;font-size:12px}
  .op{background:#1E1E26;color:#10B981}
  .eq{background:#10B981;color:#052E16;border-color:#10B981;font-weight:800}
  .ac{color:#F87171}
</style>
</head>
<body>
<div class="card">
  <div class="top">
    <span>Científica Offline</span>
    <button class="mode" id="degBtn">DEG</button>
  </div>
  <div class="screen">
    <div class="expr" id="ex"></div>
    <div class="val" id="vl">0</div>
  </div>
  <div class="grid" id="keys"></div>
</div>
<script>
(function(){
  let expr = '', deg = true;
  const ex = document.getElementById('ex');
  const vl = document.getElementById('vl');
  const degBtn = document.getElementById('degBtn');
  const layout = [
    ['sin','fn'],['cos','fn'],['tan','fn'],['(','fn'],[')','fn'],
    ['ln','fn'],['log','fn'],['√','fn'],['x²','fn'],['^','op'],
    ['π','fn'],['e','fn'],['AC','ac'],['⌫','ac'],['÷','op'],
    ['7',''],['8',''],['9',''],['%','fn'],['×','op'],
    ['4',''],['5',''],['6',''],['1/x','fn'],['−','op'],
    ['1',''],['2',''],['3',''],['±','fn'],['+','op'],
    ['0',''],['.',''],['00',''],['EXP','fn'],['=','eq']
  ];
  function toEval(s){
    const k = deg ? '(Math.PI/180)*' : '';
    return s
      .replace(/×/g,'*').replace(/÷/g,'/').replace(/−/g,'-')
      .replace(/π/g,'Math.PI').replace(/\be\b/g,'Math.E')
      .replace(/√\(/g,'Math.sqrt(')
      .replace(/ln\(/g,'Math.log(')
      .replace(/log\(/g,'Math.log10(')
      .replace(/sin\(/g,'Math.sin('+k)
      .replace(/cos\(/g,'Math.cos('+k)
      .replace(/tan\(/g,'Math.tan('+k)
      .replace(/\^/g,'**');
  }
  function render(out){
    ex.textContent = expr || '';
    if(out !== undefined) vl.textContent = out;
    else vl.textContent = expr || '0';
  }
  function press(t){
    if(t==='AC'){ expr=''; render('0'); return; }
    if(t==='⌫'){ expr=expr.slice(0,-1); render(); return; }
    if(t==='='){
      if(!expr) return;
      try{
        const v = Function('"use strict";return ('+toEval(expr)+')')();
        const r = Number.isFinite(v) ? String(+v.toPrecision(10)) : 'Error';
        ex.textContent = expr + ' =';
        expr = r === 'Error' ? '' : r;
        vl.textContent = r;
      }catch(e){ vl.textContent = 'Error'; }
      return;
    }
    if(['sin','cos','tan','ln','log','√'].includes(t)){ expr += t+'('; }
    else if(t==='x²'){ expr += '^2'; }
    else if(t==='1/x'){ expr = '1/('+ (expr||'1') +')'; }
    else if(t==='±'){ expr = expr.startsWith('−') ? expr.slice(1) : '−'+expr; }
    else if(t==='EXP'){ expr += '*10^'; }
    else if(t==='%'){ expr += '/100'; }
    else { expr += t; }
    render();
  }
  degBtn.onclick = ()=>{ deg = !deg; degBtn.textContent = deg ? 'DEG' : 'RAD'; };
  const keys = document.getElementById('keys');
  layout.forEach(([label,cls])=>{
    const b = document.createElement('button');
    b.textContent = label;
    if(cls) b.className = cls;
    b.onclick = ()=>press(label);
    keys.appendChild(b);
  });
})();
</script>
</body>
</html>"""

    private const val MEMORY_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Memoria</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:12px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.hud{display:flex;justify-content:space-between;align-items:center;max-width:300px;margin:0 auto 10px;font-size:13px;color:#A1A1AA}.hud b{color:#F4F4F5}.btn{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:999px;padding:5px 12px;font-size:12px}.grid{display:grid;grid-template-columns:repeat(4,1fr);gap:8px;max-width:300px;margin:0 auto}.c{height:64px;border-radius:12px;background:#16161C;border:1px solid #2A2A34;font-size:26px;display:flex;align-items:center;justify-content:center}.c.open,.c.ok{background:#1F1F28;border-color:#10B981}.msg{margin-top:10px;font-size:13px;color:#10B981;min-height:18px}</style></head>
<body><div class="hud"><span>Mov: <b id="mv">0</b></span><button class="btn" id="rst">Reiniciar</button></div><div class="grid" id="g"></div><div class="msg" id="m"></div>
<script>(function(){const sy=['🚀','🎧','⚡','🌙','🔥','🎯','🍀','💎'];let cards=[],open=[],lock=false,mv=0,matched=0;const g=document.getElementById('g'),m=document.getElementById('m'),mvEl=document.getElementById('mv');function init(){cards=[...sy,...sy].sort(()=>Math.random()-0.5).map((v,i)=>({v,i,ok:false}));open=[];lock=false;mv=0;matched=0;mvEl.textContent=0;m.textContent='';render();}function render(){g.innerHTML='';cards.forEach((c,idx)=>{const d=document.createElement('div');d.className='c'+(c.ok?' ok':open.includes(idx)?' open':'');d.textContent=(c.ok||open.includes(idx))?c.v:'?';d.onclick=()=>flip(idx);g.appendChild(d);});}function flip(i){if(lock||cards[i].ok||open.includes(i))return;open.push(i);render();if(open.length===2){mv++;mvEl.textContent=mv;const[a,b]=open;if(cards[a].v===cards[b].v){cards[a].ok=cards[b].ok=true;open=[];matched++;render();if(matched===sy.length)m.textContent='¡Ganaste en '+mv+' movimientos!';}else{lock=true;setTimeout(()=>{open=[];lock=false;render();},650);}}}document.getElementById('rst').onclick=init;init();})();</script></body></html>"""

    private const val DICE_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Dados y Ruleta</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:16px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.box{max-width:300px;margin:0 auto;background:#121218;border:1px solid #262630;border-radius:16px;padding:16px}.res{font-size:48px;font-weight:800;color:#10B981;margin:12px 0;min-height:60px}.row{display:flex;gap:8px;justify-content:center;flex-wrap:wrap;margin-top:10px}button{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:12px;padding:10px 14px;font-size:13px;font-weight:600}.pri{background:#10B981;color:#052E16;border-color:#10B981}</style></head>
<body><div class="box"><div style="font-size:12px;color:#A1A1AA">Azar 100% Offline</div><div class="res" id="r">🎲</div><div class="row"><button class="pri" id="d6">Dado (1-6)</button><button id="d20">D20</button><button id="coin">Moneda</button></div><div class="row"><button id="yesno">Sí / No</button></div></div>
<script>(function(){const r=document.getElementById('r');function roll(fn){r.textContent='...';setTimeout(()=>r.textContent=fn(),180);}document.getElementById('d6').onclick=()=>roll(()=>Math.floor(Math.random()*6)+1);document.getElementById('d20').onclick=()=>roll(()=>Math.floor(Math.random()*20)+1);document.getElementById('coin').onclick=()=>roll(()=>Math.random()<0.5?'Cara':'Cruz');document.getElementById('yesno').onclick=()=>roll(()=>Math.random()<0.5?'Sí':'No');})();</script></body></html>"""

    private const val CONVERTER_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Conversor</title>
<style>*{box-sizing:border-box}body{margin:0;padding:14px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif}.card{max-width:320px;margin:0 auto;background:#121218;border:1px solid #262630;border-radius:16px;padding:14px;display:flex;flex-direction:column;gap:10px}input,select{width:100%;background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:10px;padding:10px;font-size:14px}.out{font-size:22px;font-weight:700;color:#10B981;text-align:center;padding:8px}</style></head>
<body><div class="card"><select id="tp"><option value="km_mi">Kilómetros → Millas</option><option value="mi_km">Millas → Kilómetros</option><option value="kg_lb">Kilogramos → Libras</option><option value="lb_kg">Libras → Kilogramos</option><option value="c_f">°C → °F</option><option value="f_c">°F → °C</option></select><input id="val" type="number" inputmode="decimal" placeholder="Escribe un número..." value="10"><div class="out" id="out">6.21 mi</div></div>
<script>(function(){const tp=document.getElementById('tp'),val=document.getElementById('val'),out=document.getElementById('out');function calc(){const x=parseFloat(val.value)||0;let s='';switch(tp.value){case'km_mi':s=(x*0.621371).toFixed(2)+' mi';break;case'mi_km':s=(x*1.60934).toFixed(2)+' km';break;case'kg_lb':s=(x*2.20462).toFixed(2)+' lb';break;case'lb_kg':s=(x*0.453592).toFixed(2)+' kg';break;case'c_f':s=(x*9/5+32).toFixed(1)+' °F';break;case'f_c':s=((x-32)*5/9).toFixed(1)+' °C';break;}out.textContent=s;}tp.onchange=calc;val.oninput=calc;calc();})();</script></body></html>"""

    private const val GAME_2048_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>2048</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:10px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.hud{display:flex;justify-content:space-between;align-items:center;max-width:260px;margin:0 auto 8px;font-size:12px;color:#A1A1AA}.hud b{color:#F4F4F5}.btn{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:999px;padding:4px 10px;font-size:11px}.g{display:grid;grid-template-columns:repeat(4,1fr);gap:6px;max-width:260px;margin:0 auto;background:#14141A;padding:6px;border-radius:12px}.c{height:54px;border-radius:8px;background:#1D1D26;display:flex;align-items:center;justify-content:center;font-weight:800;font-size:16px}.pad{display:grid;grid-template-columns:repeat(3,48px);gap:6px;justify-content:center;margin-top:10px}.pad button{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:10px;padding:9px 0;font-weight:700}</style></head>
<body><div class="hud"><span>PTS <b id="sc">0</b></span><button class="btn" id="rst">Reiniciar</button></div><div class="g" id="g"></div><div class="pad"><div></div><button id="u">▲</button><div></div><button id="l">◀</button><button id="d">▼</button><button id="r">▶</button></div>
<script>(function(){let b,sc;const g=document.getElementById('g'),scEl=document.getElementById('sc');const col={0:'#1D1D26',2:'#262633',4:'#2E3440',8:'#065F46',16:'#047857',32:'#059669',64:'#10B981',128:'#0284C7',256:'#6366F1',512:'#9333EA',1024:'#DB2777',2048:'#F59E0B'};function add(){const e=[];for(let i=0;i<16;i++)if(!b[i])e.push(i);if(e.length)b[e[Math.floor(Math.random()*e.length)]]=Math.random()<0.9?2:4;}function draw(){g.innerHTML='';b.forEach(v=>{const d=document.createElement('div');d.className='c';d.style.background=col[v]||'#F59E0B';d.textContent=v||'';g.appendChild(d);});scEl.textContent=sc;}function slide(arr){let f=arr.filter(x=>x);for(let i=0;i<f.length-1;i++){if(f[i]===f[i+1]){f[i]*=2;sc+=f[i];f.splice(i+1,1);}}while(f.length<4)f.push(0);return f;}function move(dir){const old=b.join();for(let i=0;i<4;i++){let line=[];for(let j=0;j<4;j++)line.push(dir==='l'||dir==='r'?b[i*4+j]:b[j*4+i]);if(dir==='r'||dir==='d')line.reverse();line=slide(line);if(dir==='r'||dir==='d')line.reverse();for(let j=0;j<4;j++)if(dir==='l'||dir==='r')b[i*4+j]=line[j];else b[j*4+i]=line[j];}if(old!==b.join()){add();draw();}}function init(){b=Array(16).fill(0);sc=0;add();add();draw();}document.getElementById('u').onclick=()=>move('u');document.getElementById('d').onclick=()=>move('d');document.getElementById('l').onclick=()=>move('l');document.getElementById('r').onclick=()=>move('r');document.getElementById('rst').onclick=init;init();})();</script></body></html>"""

    private const val COIN_FLIP_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Lanzar moneda</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:18px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.stage{perspective:600px;height:140px;display:flex;align-items:center;justify-content:center}.coin{width:116px;height:116px;border-radius:50%;background:radial-gradient(circle at 30% 30%,#34D399,#059669 65%,#064E3B);border:4px solid #6EE7B7;display:flex;align-items:center;justify-content:center;font-size:20px;font-weight:800;color:#052E16;box-shadow:0 10px 28px rgba(16,185,129,0.28);transition:transform 0.9s cubic-bezier(.2,.8,.2,1)}.res{font-size:16px;font-weight:700;margin:8px 0;min-height:22px}.stats{font-size:12px;color:#A1A1AA;margin-bottom:12px}button{background:#10B981;color:#052E16;border:none;border-radius:999px;padding:11px 28px;font-size:14px;font-weight:800}</style></head>
<body><div class="stage"><div class="coin" id="c">CARA</div></div><div class="res" id="r">Toca para lanzar</div><div class="stats" id="st">Cara: 0 · Cruz: 0</div><button id="b">Lanzar moneda</button>
<script>(function(){let rot=0,h=0,t=0,busy=false;const c=document.getElementById('c'),r=document.getElementById('r'),st=document.getElementById('st');document.getElementById('b').onclick=c.onclick=()=>{if(busy)return;busy=true;r.textContent='Girando...';const heads=Math.random()<0.5;rot+=1080+(heads?0:180);c.style.transform='rotateY('+rot+'deg)';setTimeout(()=>{c.textContent=heads?'CARA':'CRUZ';if(heads)h++;else t++;r.textContent=heads?'¡Salió CARA!':'¡Salió CRUZ!';st.textContent='Cara: '+h+' · Cruz: '+t;busy=false;},920);};})();</script></body></html>"""

    private const val LOTTERY_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Lotería 00–99</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:16px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.ball{width:128px;height:128px;border-radius:50%;margin:8px auto 12px;background:radial-gradient(circle at 30% 28%,#FDE68A,#F59E0B 62%,#78350F);border:4px solid #FEF3C7;display:flex;align-items:center;justify-content:center;font-size:48px;font-weight:900;color:#111;font-variant-numeric:tabular-nums}.hist{display:flex;gap:6px;justify-content:center;flex-wrap:wrap;min-height:28px;margin:10px 0}.pill{background:#18181E;border:1px solid #2A2A34;border-radius:999px;padding:3px 9px;font-size:12px;color:#FDE68A;font-weight:700}button{background:#F59E0B;color:#111;border:none;border-radius:999px;padding:11px 28px;font-size:14px;font-weight:800}</style></head>
<body><div style="font-size:12px;color:#A1A1AA">Bombo animado 00 al 99</div><div class="ball" id="b">00</div><button id="go">Sacar número</button><div class="hist" id="h"></div>
<script>(function(){const b=document.getElementById('b'),h=document.getElementById('h');let hist=[],busy=false;const fmt=n=>String(n).padStart(2,'0');document.getElementById('go').onclick=()=>{if(busy)return;busy=true;let k=0;const iv=setInterval(()=>{b.textContent=fmt(Math.floor(Math.random()*100));k++;if(k>18){clearInterval(iv);const final=fmt(Math.floor(Math.random()*100));b.textContent=final;hist.unshift(final);hist=hist.slice(0,8);h.innerHTML=hist.map(x=>'<span class="pill">'+x+'</span>').join('');busy=false;}},55);};})();</script></body></html>"""

    private const val RANDOM_NUM_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Número al azar</title>
<style>*{box-sizing:border-box}body{margin:0;padding:16px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.card{max-width:300px;margin:0 auto;background:#121218;border:1px solid #262630;border-radius:16px;padding:16px}.row{display:flex;gap:8px;margin-bottom:12px}input{flex:1;background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:10px;padding:8px;font-size:14px;text-align:center}.num{font-size:54px;font-weight:900;color:#10B981;margin:8px 0;font-variant-numeric:tabular-nums}button{background:#10B981;color:#052E16;border:none;border-radius:999px;padding:11px 28px;font-size:14px;font-weight:800}</style></head>
<body><div class="card"><div class="row"><input id="mn" type="number" value="1"><input id="mx" type="number" value="100"></div><div class="num" id="n">42</div><button id="go">Elegir número</button></div>
<script>(function(){const n=document.getElementById('n'),mn=document.getElementById('mn'),mx=document.getElementById('mx');let busy=false;document.getElementById('go').onclick=()=>{if(busy)return;busy=true;const a=Math.min(+mn.value||1,+mx.value||100),b=Math.max(+mn.value||1,+mx.value||100);let k=0;const iv=setInterval(()=>{n.textContent=a+Math.floor(Math.random()*(b-a+1));if(++k>14){clearInterval(iv);n.textContent=a+Math.floor(Math.random()*(b-a+1));busy=false;}},45);};})();</script></body></html>"""

    private const val ROULETTE_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Ruleta Editable</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:10px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.tabs{display:flex;gap:6px;justify-content:center;margin-bottom:6px}.tabs button{background:#18181E;color:#A1A1AA;border:1px solid #2A2A34;border-radius:999px;padding:5px 12px;font-size:11px;font-weight:700}.tabs button.on{background:#F4F4F5;color:#0A0A0D;border-color:#F4F4F5}.cfg{max-width:290px;margin:0 auto 6px;display:flex;gap:6px;align-items:center}input{background:#14141A;color:#F4F4F5;border:1px solid #2A2A34;border-radius:8px;padding:6px 8px;font-size:12px;width:100%}.wrap{position:relative;width:190px;height:190px;margin:4px auto}.ptr{position:absolute;top:-6px;left:50%;transform:translateX(-50%);width:0;height:0;border-left:9px solid transparent;border-right:9px solid transparent;border-top:16px solid #F4F4F5;z-index:2}canvas{width:190px;height:190px;border-radius:50%;transition:transform 2.6s cubic-bezier(.15,.85,.2,1)}.res{font-size:14px;font-weight:700;color:#10B981;margin:6px 0;min-height:18px}.row{display:flex;gap:6px;justify-content:center}.pri{background:#10B981;color:#052E16;border:none;border-radius:999px;padding:9px 20px;font-size:13px;font-weight:800}.sec{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:999px;padding:8px 12px;font-size:11px;font-weight:700}</style></head>
<body>
<div class="tabs"><button id="tTxt" class="on">Nombres / Letras</button><button id="tNum">Números</button></div>
<div class="cfg" id="cTxt"><input id="inpTxt" value="Ana, Luis, Mateo, Sofía, Carlos"></div>
<div class="cfg" id="cNum" style="display:none"><input id="nMin" type="number" value="1"><input id="nMax" type="number" value="10"></div>
<div class="wrap"><div class="ptr"></div><canvas id="cv" width="240" height="240"></canvas></div>
<div class="res" id="r">Toca Girar</div>
<div class="row"><button class="pri" id="sp">Girar ruleta</button><button class="sec" id="rm" style="display:none">Quitar ganador</button></div>
<script>(function(){
const cols=['#10B981','#0EA5E9','#6366F1','#F59E0B','#EF4444','#14B8A6','#EC4899','#8B5CF6'];
let mode='txt',items=[],deg=0,busy=false,lastIdx=-1;
const cv=document.getElementById('cv'),ctx=cv.getContext('2d'),r=document.getElementById('r'),rm=document.getElementById('rm');
const inpTxt=document.getElementById('inpTxt'),nMin=document.getElementById('nMin'),nMax=document.getElementById('nMax');
function load(){
  if(mode==='txt'){ items=inpTxt.value.split(/[,\n]+/).map(s=>s.trim()).filter(Boolean); }
  else { const a=Math.min(+nMin.value||1,+nMax.value||10),b=Math.max(+nMin.value||1,+nMax.value||10); const cap=Math.min(b-a+1,40); items=Array.from({length:cap},(_,i)=>String(a+i)); }
  if(!items.length) items=['1','2'];
  draw();
}
function draw(){
  const N=items.length,ang=2*Math.PI/N; ctx.clearRect(0,0,240,240);
  items.forEach((t,i)=>{
    ctx.beginPath();ctx.moveTo(120,120);ctx.arc(120,120,115,i*ang,(i+1)*ang);
    ctx.fillStyle=cols[i%cols.length];ctx.fill();
    ctx.save();ctx.translate(120,120);ctx.rotate((i+0.5)*ang);
    ctx.fillStyle='#fff';ctx.font=N>14?'bold 9px system-ui':'bold 12px system-ui';ctx.textAlign='right';
    ctx.fillText(t.slice(0,12),105,4);ctx.restore();
  });
}
document.getElementById('tTxt').onclick=()=>{mode='txt';tTxt.className='on';tNum.className='';cTxt.style.display='flex';cNum.style.display='none';rm.style.display='none';load();};
document.getElementById('tNum').onclick=()=>{mode='num';tNum.className='on';tTxt.className='';cNum.style.display='flex';cTxt.style.display='none';rm.style.display='none';load();};
inpTxt.oninput=load; nMin.oninput=load; nMax.oninput=load;
rm.onclick=()=>{ if(lastIdx>=0&&items.length>1){ items.splice(lastIdx,1); lastIdx=-1; rm.style.display='none'; draw(); r.textContent='Quitado · '+items.length+' restantes'; } };
document.getElementById('sp').onclick=()=>{
  if(busy||!items.length)return; busy=true; rm.style.display='none'; r.textContent='Girando...';
  deg+=1440+Math.random()*360; cv.style.transform='rotate('+deg+'deg)';
  setTimeout(()=>{
    const N=items.length,norm=((360-(deg%360))+270)%360;
    lastIdx=Math.floor(norm/(360/N))%N;
    r.textContent='¡Ganó: '+items[lastIdx]+'!';
    if(N>1) rm.style.display='inline-block';
    busy=false;
  },2650);
};
load();
})();</script></body></html>"""

    private const val RPS_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Piedra Papel Tijera</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:14px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.hud{display:flex;justify-content:space-between;max-width:300px;margin:0 auto 10px;font-size:12px;color:#A1A1AA}.hud b{color:#F4F4F5}.arena{display:flex;justify-content:space-around;align-items:center;max-width:300px;margin:0 auto;background:#121218;border:1px solid #262630;border-radius:16px;padding:18px 10px}.hand{font-size:46px;transition:transform .15s}.shake{animation:sh .45s ease-in-out}@keyframes sh{0%,100%{transform:translateY(0)}25%{transform:translateY(-10px)}75%{transform:translateY(4px)}}.msg{font-size:15px;font-weight:800;min-height:22px;margin:10px 0}.win{color:#10B981}.lose{color:#F87171}.tie{color:#FBBF24}.row{display:flex;gap:10px;justify-content:center}button{background:#16161C;color:#F4F4F5;border:1px solid #2A2A34;border-radius:14px;padding:12px 18px;font-size:26px}button:active{transform:scale(.93);border-color:#10B981}.rst{background:none;border:none;color:#A1A1AA;font-size:11px;padding:0}</style></head>
<body><div class="hud"><span>Tú <b id="p">0</b> · IA <b id="c">0</b></span><span>Racha <b id="rk">0</b></span><button class="rst" id="rst">Reiniciar</button></div><div class="arena"><div><div class="hand" id="hp">✊</div><div style="font-size:10px;color:#A1A1AA">TÚ</div></div><div style="font-size:12px;color:#666">VS</div><div><div class="hand" id="hc">✊</div><div style="font-size:10px;color:#A1A1AA">IA</div></div></div><div class="msg" id="m">Elige tu jugada</div><div class="row"><button data-k="0">✊</button><button data-k="1">✋</button><button data-k="2">✌️</button></div>
<script>(function(){const e=['✊','✋','✌️'];let p=0,c=0,rk=0,busy=false;const hp=document.getElementById('hp'),hc=document.getElementById('hc'),m=document.getElementById('m'),pEl=document.getElementById('p'),cEl=document.getElementById('c'),rkEl=document.getElementById('rk');document.querySelectorAll('[data-k]').forEach(b=>b.onclick=()=>{if(busy)return;busy=true;const u=+b.dataset.k;hp.textContent=hc.textContent='✊';hp.className=hc.className='hand shake';m.className='msg';m.textContent='1, 2, 3...';setTimeout(()=>{const ai=Math.floor(Math.random()*3);hp.className=hc.className='hand';hp.textContent=e[u];hc.textContent=e[ai];if(u===ai){m.textContent='¡Empate!';m.className='msg tie';}else if((u+1)%3===ai){c++;rk=0;m.textContent='Gana la IA';m.className='msg lose';}else{p++;rk++;m.textContent='¡Ganaste!';m.className='msg win';}pEl.textContent=p;cEl.textContent=c;rkEl.textContent=rk;busy=false;},460);});document.getElementById('rst').onclick=()=>{p=c=rk=0;pEl.textContent=cEl.textContent=rkEl.textContent=0;hp.textContent=hc.textContent='✊';m.className='msg';m.textContent='Elige tu jugada';};})();</script></body></html>"""

    private const val MAGIC8_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Bola 8 Mágica</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:16px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.ball{width:170px;height:170px;border-radius:50%;margin:10px auto;background:radial-gradient(circle at 32% 28%,#2E2E38,#09090B 68%);border:2px solid #2A2A34;display:flex;align-items:center;justify-content:center;padding:16px}.win{width:96px;height:96px;border-radius:50%;background:#1E1B4B;border:2px solid #6366F1;display:flex;align-items:center;justify-content:center;font-size:12px;font-weight:700;color:#E0E7FF;padding:8px}button{background:#6366F1;color:#fff;border:none;border-radius:999px;padding:10px 24px;font-size:14px;font-weight:700;margin-top:8px}</style></head>
<body><div class="ball" id="bl"><div class="win" id="ans">8</div></div><button id="go">Preguntar a la bola</button>
<script>(function(){const a=['Sí, seguro','Todo apunta a que sí','Sin duda','Tal vez luego','Pregunta de nuevo','No cuentes con ello','Muy dudoso','Definitivamente'];const ans=document.getElementById('ans'),bl=document.getElementById('bl');document.getElementById('go').onclick=bl.onclick=()=>{ans.textContent='...';setTimeout(()=>ans.textContent=a[Math.floor(Math.random()*a.length)],350);};})();</script></body></html>"""

    private const val TEAMS_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Equipos al azar</title>
<style>*{box-sizing:border-box}body{margin:0;padding:12px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif}textarea{width:100%;height:78px;background:#14141A;color:#F4F4F5;border:1px solid #2A2A34;border-radius:10px;padding:8px;font-size:13px}button{width:100%;background:#10B981;color:#052E16;border:none;border-radius:999px;padding:10px;font-size:14px;font-weight:800;margin:8px 0}.row{display:flex;gap:8px}.box{flex:1;background:#14141A;border:1px solid #262630;border-radius:12px;padding:10px;font-size:13px;min-height:60px}</style></head>
<body><textarea id="inp">Ana, Luis, Mateo, Sofía, Carlos, Elena</textarea><button id="go">Sortear 2 equipos</button><div class="row"><div class="box" id="a"><b>Equipo A</b></div><div class="box" id="b"><b>Equipo B</b></div></div>
<script>(function(){document.getElementById('go').onclick=()=>{const names=document.getElementById('inp').value.split(/[,\n]+/).map(s=>s.trim()).filter(Boolean).sort(()=>Math.random()-0.5);const t1=names.filter((_,i)=>i%2===0),t2=names.filter((_,i)=>i%2===1);document.getElementById('a').innerHTML='<b>Equipo A</b><br>'+t1.join('<br>');document.getElementById('b').innerHTML='<b>Equipo B</b><br>'+t2.join('<br>');};})();</script></body></html>"""

    private const val PASSWORD_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Contraseña segura</title>
<style>*{box-sizing:border-box}body{margin:0;padding:16px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.pw{background:#121218;border:1px solid #262630;border-radius:12px;padding:14px;font-family:monospace;font-size:16px;color:#10B981;word-break:break-all;margin:10px 0}.row{display:flex;gap:8px;justify-content:center}button{background:#10B981;color:#052E16;border:none;border-radius:999px;padding:10px 18px;font-size:13px;font-weight:800}.sec{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34}</style></head>
<body><div style="font-size:12px;color:#A1A1AA">100% local · Criptográfica</div><div class="pw" id="pw"></div><div class="row"><button id="gen">Nueva (16)</button><button class="sec" id="cp">Copiar</button></div>
<script>(function(){const ch='ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789!@#%&*+-=?';const pw=document.getElementById('pw');function mk(){const a=new Uint32Array(16);(crypto&&crypto.getRandomValues)?crypto.getRandomValues(a):a.forEach((_,i)=>a[i]=Math.floor(Math.random()*1e9));pw.textContent=Array.from(a,v=>ch[v%ch.length]).join('');}document.getElementById('gen').onclick=mk;document.getElementById('cp').onclick=()=>{navigator.clipboard&&navigator.clipboard.writeText(pw.textContent);};mk();})();</script></body></html>"""

    private const val LAPS_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Cronómetro</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:14px;background:#0A0A0D;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.t{font-size:40px;font-weight:800;font-variant-numeric:tabular-nums;margin:8px 0}.row{display:flex;gap:8px;justify-content:center;margin-bottom:10px}button{background:#18181E;color:#F4F4F5;border:1px solid #2A2A34;border-radius:999px;padding:9px 16px;font-size:13px;font-weight:700}.pri{background:#10B981;color:#052E16;border-color:#10B981}.laps{max-height:140px;overflow:auto;font-size:12px;color:#A1A1AA;text-align:left;max-width:260px;margin:0 auto}</style></head>
<body><div class="t" id="t">00:00.0</div><div class="row"><button class="pri" id="st">Iniciar</button><button id="lp">Vuelta</button><button id="rs">Cero</button></div><div class="laps" id="laps"></div>
<script>(function(){let ms=0,run=false,iv=null,n=0;const t=document.getElementById('t'),st=document.getElementById('st'),laps=document.getElementById('laps');const fmt=x=>String(Math.floor(x/60000)).padStart(2,'0')+':'+String(Math.floor((x%60000)/1000)).padStart(2,'0')+'.'+Math.floor((x%1000)/100);st.onclick=()=>{run=!run;st.textContent=run?'Pausa':'Iniciar';if(run)iv=setInterval(()=>{ms+=100;t.textContent=fmt(ms);},100);else clearInterval(iv);};document.getElementById('lp').onclick=()=>{if(!ms)return;n++;laps.innerHTML='<div>Vuelta '+n+' · '+fmt(ms)+'</div>'+laps.innerHTML;};document.getElementById('rs').onclick=()=>{run=false;clearInterval(iv);ms=0;n=0;t.textContent='00:00.0';st.textContent='Iniciar';laps.innerHTML='';};})();</script></body></html>"""

    private const val VIEWER_3D_HTML = """<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><title>Visor 3D Offline</title>
<style>*{box-sizing:border-box;user-select:none}body{margin:0;padding:8px;background:#090A0F;color:#F4F4F5;font-family:system-ui,sans-serif;text-align:center}.top{display:flex;gap:5px;justify-content:center;flex-wrap:wrap;margin-bottom:6px}button,label{background:#161922;color:#E4E4E7;border:1px solid #2A3040;border-radius:999px;padding:5px 10px;font-size:11px;font-weight:700}button.on{background:#10B981;color:#052E16;border-color:#10B981}canvas{width:100%;max-width:340px;height:265px;border-radius:14px;background:radial-gradient(circle at 50% 35%,#171C2A,#090A0F 72%);border:1px solid #242A3A;touch-action:none}.info{font-size:10.5px;color:#8B92A3;margin-top:4px}input[type=file]{display:none}</style></head>
<body>
<div class="top">
  <button id="mHead" class="on">Cabeza 3D</button>
  <button id="mCube">Cubo</button>
  <button id="mPyr">Pirámide</button>
  <button id="mTorus">Toro</button>
  <label for="fObj">+ .OBJ</label><input id="fObj" type="file" accept=".obj,.txt">
</div>
<canvas id="cv" width="340" height="265"></canvas>
<div class="top" style="margin-top:6px">
  <button id="zOut">− Zoom</button>
  <button id="zIn">+ Zoom</button>
  <button id="spin" class="on">Auto-giro</button>
  <button id="wire">Malla</button>
</div>
<div class="info" id="inf">Arrastra para rotar 360° · 100% Offline</div>
<script>(function(){
const cv=document.getElementById('cv'),ctx=cv.getContext('2d'),inf=document.getElementById('inf');
let verts=[],faces=[],rx=0.25,ry=0.4,zoom=1.0,auto=true,wire=false,drag=false,lx=0,ly=0;
function makeCube(){verts=[[-1,-1,-1],[1,-1,-1],[1,1,-1],[-1,1,-1],[-1,-1,1],[1,-1,1],[1,1,1],[-1,1,1]];faces=[[0,1,2,3],[4,5,6,7],[0,1,5,4],[2,3,7,6],[0,3,7,4],[1,2,6,5]];}
function makePyr(){verts=[[0,-1.3,0],[-1,1,-1],[1,1,-1],[1,1,1],[-1,1,1]];faces=[[0,1,2],[0,2,3],[0,3,4],[0,4,1],[1,4,3,2]];}
function makeTorus(){verts=[];faces=[];const R=1.05,r=0.38,M=16,N=10;for(let i=0;i<M;i++){const u=i/M*Math.PI*2;for(let j=0;j<N;j++){const v=j/N*Math.PI*2;verts.push([(R+r*Math.cos(v))*Math.cos(u),r*Math.sin(v),(R+r*Math.cos(v))*Math.sin(u)]);}}for(let i=0;i<M;i++)for(let j=0;j<N;j++){const a=i*N+j,b=((i+1)%M)*N+j,c=((i+1)%M)*N+(j+1)%N,d=i*N+(j+1)%N;faces.push([a,b,c,d]);}}
function makeHead(){verts=[];faces=[];const la=12,lo=16;for(let i=0;i<=la;i++){const th=i/la*Math.PI;for(let j=0;j<lo;j++){const ph=j/lo*Math.PI*2;let x=Math.sin(th)*Math.cos(ph)*0.92,y=-Math.cos(th)*1.22,z=Math.sin(th)*Math.sin(ph)*0.96;if(z>0.4&&y>-0.15&&y<0.45&&Math.abs(x)<0.22)z+=0.18*(1-Math.abs(x)/0.22);if(y>0.35&&z>0)x*=0.85;verts.push([x,y,z]);}}for(let i=0;i<la;i++)for(let j=0;j<lo;j++){const a=i*lo+j,b=a+lo,c=i*lo+(j+1)%lo+lo,d=i*lo+(j+1)%lo;faces.push([a,b,c,d]);}}
function parseObj(txt){const v=[],f=[];txt.split(/\r?\n/).forEach(l=>{const p=l.trim().split(/\s+/);if(p[0]==='v'&&p.length>=4)v.push([+p[1],-+p[2],+p[3]]);else if(p[0]==='f'&&p.length>=4)f.push(p.slice(1).map(s=>parseInt(s.split('/')[0],10)-1));});if(!v.length)return false;let mx=0;v.forEach(p=>{mx=Math.max(mx,Math.abs(p[0]),Math.abs(p[1]),Math.abs(p[2]));});const s=mx>0?1.35/mx:1;verts=v.map(p=>[p[0]*s,p[1]*s,p[2]*s]);faces=f.filter(fc=>fc.every(i=>i>=0&&i<verts.length));return true;}
function rot(p){const cy=Math.cos(ry),sy=Math.sin(ry),cx=Math.cos(rx),sx=Math.sin(rx);let x=p[0]*cy+p[2]*sy,z=-p[0]*sy+p[2]*cy,y=p[1];let y2=y*cx-z*sx,z2=y*sx+z*cx;return[x,y2,z2];}
function draw(){if(auto&&!drag)ry+=0.012;ctx.clearRect(0,0,340,265);const tv=verts.map(rot),sc=115*zoom,cx=170,cy=134;const list=faces.map(f=>{const ps=f.map(i=>tv[i]);const z=ps.reduce((a,p)=>a+p[2],0)/ps.length;return{ps,z};}).sort((a,b)=>a.z-b.z);list.forEach(({ps})=>{const v1=[ps[1][0]-ps[0][0],ps[1][1]-ps[0][1],ps[1][2]-ps[0][2]],v2=[ps[2][0]-ps[0][0],ps[2][1]-ps[0][1],ps[2][2]-ps[0][2]];let nz=v1[0]*v2[1]-v1[1]*v2[0],nx=v1[1]*v2[2]-v1[2]*v2[1],ny=v1[2]*v2[0]-v1[0]*v2[2];const nl=Math.hypot(nx,ny,nz)||1;const lit=Math.max(0.18,Math.min(1,0.35+(nx*0.4-ny*0.5+nz*0.7)/nl*0.65));ctx.beginPath();ps.forEach((p,i)=>{const d=3.8/(3.8-p[2]);const px=cx+p[0]*sc*d,py=cy+p[1]*sc*d;if(i===0)ctx.moveTo(px,py);else ctx.lineTo(px,py);});ctx.closePath();if(!wire){const g=Math.round(90+lit*115),b=Math.round(75+lit*85),r=Math.round(18+lit*30);ctx.fillStyle='rgba('+r+','+g+','+b+',0.92)';ctx.fill();}ctx.strokeStyle=wire?'#34D399':'rgba(5,46,22,0.55)';ctx.lineWidth=wire?1:0.7;ctx.stroke();});requestAnimationFrame(draw);}
function setActive(id,fn,lbl){['mHead','mCube','mPyr','mTorus'].forEach(k=>document.getElementById(k).className=k===id?'on':'');fn();inf.textContent=lbl+' · '+verts.length+' vértices · '+faces.length+' caras';}
document.getElementById('mHead').onclick=()=>setActive('mHead',makeHead,'Cabeza 3D');
document.getElementById('mCube').onclick=()=>setActive('mCube',makeCube,'Cubo');
document.getElementById('mPyr').onclick=()=>setActive('mPyr',makePyr,'Pirámide');
document.getElementById('mTorus').onclick=()=>setActive('mTorus',makeTorus,'Toro');
document.getElementById('zIn').onclick=()=>zoom=Math.min(2.2,zoom+0.18);
document.getElementById('zOut').onclick=()=>zoom=Math.max(0.5,zoom-0.18);
document.getElementById('spin').onclick=e=>{auto=!auto;e.target.className=auto?'on':'';};
document.getElementById('wire').onclick=e=>{wire=!wire;e.target.className=wire?'on':'';};
document.getElementById('fObj').onchange=e=>{const f=e.target.files[0];if(!f)return;const r=new FileReader();r.onload=()=>{if(parseObj(String(r.result)))inf.textContent=f.name+' · '+verts.length+' vértices · '+faces.length+' caras';else inf.textContent='No se pudo leer el .OBJ';};r.readAsText(f);};
cv.addEventListener('pointerdown',e=>{drag=true;lx=e.clientX;ly=e.clientY;cv.setPointerCapture(e.pointerId);});
cv.addEventListener('pointermove',e=>{if(!drag)return;ry+=(e.clientX-lx)*0.012;rx+=(e.clientY-ly)*0.012;lx=e.clientX;ly=e.clientY;});
cv.addEventListener('pointerup',()=>drag=false);
setActive('mHead',makeHead,'Cabeza 3D');draw();
})();</script></body></html>"""
}
