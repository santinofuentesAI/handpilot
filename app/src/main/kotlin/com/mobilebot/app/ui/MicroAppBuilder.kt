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
        pattern = """\b(haz|hazme|haceme|hacer|crea|creame|crear|arma|armame|armar|construye|construyeme|construir|programa|programame|programar|genera|generame|generar|diseña|diseñame|dame|pon|ponme|quiero|jugar|juguemos|puedes|make|build|create|play|write)\b.{0,60}\b(juego|videojuego|minijuego|game|snake|serpiente|culebrita|pong|tetris|gato|tic[\s-]?tac[\s-]?toe|tres\s+en\s+raya|calculadora|calculator|cron[oó]metro|temporizador|timer|pomodoro|tracker|checklist|todo\s*list|lista\s+de\s+tareas|notas|mini[\s-]?app|micro[\s-]?app|app\s+interactiva|html|conversor|simulador|flashcards|dado|dados|ruleta)\b""",
        options = setOf(RegexOption.IGNORE_CASE),
    )

    private val directGameRegex = Regex(
        pattern = """^\s*(?:juego\s+(?:de\s+)?|mini[\s-]?app\s+(?:de\s+)?)?(snake|serpiente|culebrita|gato|tic[\s-]?tac[\s-]?toe|tres\s+en\s+raya|pomodoro|cron[oó]metro|temporizador|calculadora|checklist|todo\s*list)\s*[\?!\.]*\s*$""",
        options = setOf(RegexOption.IGNORE_CASE),
    )

    fun isMicroAppRequest(prompt: String): Boolean {
        val clean = prompt.trim()
        if (clean.isEmpty()) return false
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
            Regex("""\b(calculadora|calculator)\b""").containsMatchIn(p) -> BuiltMicroApp(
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
        val trimmed = raw.trim()
        val lower = trimmed.lowercase()
        if ("<html" in lower && "<body" in lower) return trimmed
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
$trimmed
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
}
