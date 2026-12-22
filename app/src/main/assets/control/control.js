/*
 * Umbral TV — control remoto para el celular.
 * Lo entrega la propia tele (http://IP-de-la-tele:8642/#t=CÓDIGO, o por su nombre fijo umbral-xxxx.local)
 * y habla con ella por un WebSocket.
 * Abierto como archivo (file://) usa una tele simulada, para ver el diseño.
 */
(() => {
  'use strict';

  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));
  const esc = (s) => String(s).replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
  const DEMO = location.protocol === 'file:';
  const vibrar = () => { try { if (navigator.vibrate) navigator.vibrate(8); } catch (e) { /* sin vibración */ } };

  /* ---------- código del QR ---------- */

  const desdeQr = new URLSearchParams(location.hash.slice(1)).get('t');
  let token = desdeQr || '';
  try {
    if (desdeQr) localStorage.setItem('umbral-token', desdeQr);
    else token = localStorage.getItem('umbral-token') || '';
  } catch (e) { /* sin almacenamiento */ }
  if (!token && !DEMO) $('#sin-token').hidden = false;

  // El manifiesto lo arma la tele con el código adentro, así "Agregar a pantalla de inicio" abre el control ya conectado.
  if (token && !DEMO) {
    const l = document.createElement('link');
    l.rel = 'manifest';
    l.href = `manifest.webmanifest?t=${encodeURIComponent(token)}`;
    document.head.appendChild(l);
  }

  /* ---------- conexión ---------- */

  let ws = null;             // la conexión en uso
  let candidatas = [];       // conexiones abriéndose
  let compiteDesde = 0;
  let conocida = '';         // la última dirección que funcionó
  let pausa = 0;
  let fallas = 0;
  let caidaDesde = Date.now();
  let codigoMalo = false;
  let ultimoDato = 0;        // cuándo llegó lo último de la tele
  let dudosa = false;        // puede que la conexión ya no exista: lo que se toca espera a que conteste, o a la nueva
  let cola = [];             // lo que se tocó mientras no había conexión
  const pings = new Map();   // los que faltan por contestar: número → cuándo salió
  let nPing = 0;
  let nDuda = 0;             // el ping que tiene que contestar una conexión dudosa
  let demora = 0;            // lo que acostumbra demorar la tele en contestar (ms)
  let alMedir = null;
  let tIntento = 0;
  let tOtra = 0;
  let tLimite = 0;
  let tDuda = 0;
  let tLatido = 0;
  let tCola = 0;
  let estado = {};
  /** Algo que avisó la tele en su estado (dentro del Asistente, "estado" es otra cosa). */
  const teleTiene = (campo) => !!estado[campo];
  /** Las teclas que se tienen apretadas ahora: cómo soltar cada una. */
  const apretadas = new Set();
  let ajustes = {};
  let apps = [];
  let perfiles = [];
  let textos = [];
  let historial = [];

  const LATIDO_MS = 4000;    // con la página a la vista, la tele contesta cada tanto
  const PERDIDA_MS = 8500;   // sin nada de la tele en este rato, se conecta de nuevo
  const LIMITE_MS = 6000;    // lo que se espera a que abra una conexión
  const OTRA_MS = 350;       // si una dirección no contesta en este rato, se prueba también la otra
  const COLA_MS = 6000;      // lo que se tocó hace más que esto ya no se manda

  const viva = () => !!ws && ws.readyState === 1;

  /** Olvida una conexión sin esperar a que termine de cerrarse (con la red caída puede demorar minutos). */
  function soltar(w) {
    if (!w) return;
    w.onopen = null;
    w.onmessage = null;
    w.onclose = null;
    try { w.close(); } catch (e) { /* ya cerrada */ }
  }

  function soltarTodo() {
    [tIntento, tOtra, tLimite, tDuda, tLatido].forEach(clearTimeout);
    dudosa = false;
    candidatas.forEach(soltar);
    candidatas = [];
    soltar(ws);
    ws = null;
  }

  function conectar() {
    if (!token && !DEMO) return;
    soltarTodo();
    pintarConexion();
    if (DEMO) {
      const w = teleDeMentira();
      w.onopen = () => gano(w, '');
      return;
    }
    competir();
  }

  /** Abre la conexión por la dirección más corta y, si no contesta al tiro, también por la otra. Gana la primera. */
  function competir() {
    const lista = direccion.lista();
    const siguiente = () => {
      clearTimeout(tOtra);
      const host = lista.shift();
      if (!host) return false;
      abrir(host, () => { if (!siguiente() && !candidatas.length) fallo(); });
      if (lista.length) tOtra = setTimeout(siguiente, OTRA_MS);
      return true;
    };
    compiteDesde = Date.now();
    clearTimeout(tLimite);
    tLimite = setTimeout(fallo, LIMITE_MS);
    siguiente();
  }

  function abrir(host, alFallar) {
    let w;
    try {
      w = new WebSocket(`ws://${host}/ws?t=${encodeURIComponent(token)}`);
    } catch (e) {
      setTimeout(alFallar, 0);
      return;
    }
    candidatas.push(w);
    w.onopen = () => gano(w, host);
    w.onclose = () => {
      candidatas = candidatas.filter((x) => x !== w);
      alFallar();
    };
  }

  function gano(w, host) {
    const anterior = ws;
    [tIntento, tOtra, tLimite, tDuda, tLatido].forEach(clearTimeout);
    candidatas.forEach((x) => { if (x !== w) soltar(x); });
    candidatas = [];
    if (anterior) {
      soltar(anterior);
      asistente.sinTele();
    }
    ws = w;
    dudosa = false;
    conocida = host;
    pausa = 0;
    fallas = 0;
    caidaDesde = 0;
    codigoMalo = false;
    ultimoDato = Date.now();
    pings.clear();
    w.onmessage = llego;
    w.onclose = caida;
    mandarCola();
    ping();
    if (host) direccion.conectada(host);
  }

  function llego(e) {
    ultimoDato = Date.now();
    let m;
    try { m = JSON.parse(e.data); } catch (err) { return; }
    if (m.t !== 'pong') {
      recibir(m);
      return;
    }
    const salio = pings.get(m.n);
    if (salio !== undefined) {
      pings.delete(m.n);
      const ms = performance.now() - salio;
      demora = demora ? demora * 0.7 + ms * 0.3 : ms;
      if (alMedir) alMedir(ms);
    }
    if (dudosa && (m.n === undefined || m.n >= nDuda)) confirmada();
  }

  function ping() {
    if (!viva()) return;
    pings.set(++nPing, performance.now());
    if (pings.size > 20) pings.delete(pings.keys().next().value);
    ws.send(`{"t":"ping","n":${nPing}}`);
  }

  /**
   * Puede que la conexión ya no exista: el celular estuvo bloqueado, o la tele no contesta hace rato. Se le pregunta
   * algo y, si no contesta al tiro, se abre otra sin soltar esta: se queda la que responda primero. Mientras tanto lo
   * que se toca se guarda, para que no se pierda.
   */
  function dudar() {
    if (dudosa || !viva()) return;
    dudosa = true;
    ping();
    nDuda = nPing;
    clearTimeout(tDuda);
    // Lo que se le da depende de lo que acostumbra demorar en esta red.
    tDuda = setTimeout(() => {
      competir();
      tDuda = setTimeout(() => linea('Reconectando…', ''), 900);
    }, Math.min(1200, Math.max(250, demora * 4 + 150)));
  }

  /** La conexión de la que se dudaba contestó: se queda. */
  function confirmada() {
    [tOtra, tLimite, tDuda].forEach(clearTimeout);
    dudosa = false;
    candidatas.forEach(soltar);
    candidatas = [];
    mandarCola();
    pintarEstado();
  }

  /** Se cortó: se vuelve a conectar al tiro. */
  function caida() {
    if (!caidaDesde) caidaDesde = Date.now();
    asistente.sinTele();
    conectar();
  }

  /** Ninguna dirección contestó: se reintenta seguido, y más lento si la página no se está viendo. */
  function fallo() {
    soltarTodo();
    fallas++;
    pausa = document.hidden ? 10000 : Math.min(3000, (pausa || 250) * 2);
    tIntento = setTimeout(conectar, pausa);
    pintarConexion();
    if (fallas % 3 === 1) revisarCodigo();
  }

  /** ¿No contesta la tele, o contesta que el código cambió? El WebSocket no lo dice; un pedido normal sí. */
  function revisarCodigo() {
    fetch(`manifest.webmanifest?t=${encodeURIComponent(token)}`, { cache: 'no-store' }).then((r) => {
      if (ws) return;
      codigoMalo = r.status === 403;
      pintarConexion();
    }).catch(() => { /* la tele no contesta */ });
  }

  function pintarConexion() {
    if (ws) return;
    if (codigoMalo) linea('El código cambió. Escanea de nuevo el QR de la tele.', 'mal');
    else if (!fallas || Date.now() - caidaDesde < 5000) linea(fallas || estado.version ? 'Reconectando…' : 'Conectando…', '');
    else linea('La tele no contesta. Revisa que esté prendida y en el mismo Wi-Fi. Reintentando…', 'mal');
  }

  setInterval(() => {
    if (document.hidden || dudosa || !viva()) return;
    if (Date.now() - ultimoDato > PERDIDA_MS) { caida(); return; }
    const antes = ultimoDato;
    ping();
    clearTimeout(tLatido);
    tLatido = setTimeout(() => {
      // Con el Asistente escuchando no se cambia de conexión por una demora: se cortaría la frase.
      if (ultimoDato === antes && !document.hidden && !asistente.ocupado()) dudar();
    }, Math.max(1000, demora * 6));
  }, LATIDO_MS);

  /** Lo que solo sirve en el momento no se guarda para después. */
  const seGuarda = (o) => !/^(voz-|asistente)/.test(o.t);

  function enviar(o) {
    const guardable = seGuarda(o);
    if (guardable && Date.now() - ultimoDato > LATIDO_MS + 2500) dudar();   // hace rato que no llega nada
    if (viva() && !(dudosa && guardable)) {
      ws.send(JSON.stringify(o));
      return true;
    }
    if (!token && !DEMO) return false;
    if (!guardable || codigoMalo) {
      aviso('Sin conexión con la tele.');
      return false;
    }
    // Se guarda un momento y se manda apenas vuelva. Una tecla mantenida no se acumula.
    const texto = JSON.stringify(o);
    if (o.t === 'tecla' && cola.filter((x) => x.texto === texto).length >= 3) return true;
    if (cola.length >= 60) {
      aviso('Sin conexión con la tele.');
      return false;
    }
    cola.push({ texto, hasta: Date.now() + COLA_MS });
    if (!tCola) tCola = setTimeout(vencerCola, COLA_MS);
    if (!ws && !candidatas.length) { pausa = 0; conectar(); }
    return true;
  }

  function mandarCola() {
    clearTimeout(tCola);
    tCola = 0;
    const lista = cola;
    cola = [];
    lista.forEach((x) => { if (x.hasta > Date.now()) ws.send(x.texto); });
  }

  function vencerCola() {
    tCola = 0;
    const antes = cola.length;
    cola = cola.filter((x) => x.hasta > Date.now());
    if (cola.length < antes) aviso('Sin conexión: eso no le llegó a la tele.');
    if (cola.length) tCola = setTimeout(vencerCola, Math.max(50, cola[0].hasta - Date.now()));
  }

  /** Se volvió a la página o el celular cambió de red: no se espera el próximo intento. */
  function despertar() {
    if (document.hidden) {
      soltarTeclas();
      return;
    }
    if (viva()) dudar();
    else if (!candidatas.length || Date.now() - compiteDesde > 1500) {
      pausa = 0;
      conectar();
    }
  }

  document.addEventListener('visibilitychange', despertar);
  window.addEventListener('pageshow', (e) => { if (e.persisted) despertar(); });
  window.addEventListener('online', despertar);

  /* ---------- dirección fija de la tele ---------- */

  // La IP de la tele cambia si se cambia de Wi-Fi; su nombre (umbral-xxxx.local) no. Si el celular llega por el
  // nombre, la primera vez el control se pasa a él. Para conectar se usan las dos direcciones que conoce, primero la IP
  // (el nombre hay que preguntarlo a la red, y eso demora): gana la que conteste.
  const direccion = (() => {
    const leer = (k) => { try { return localStorage.getItem(k) || ''; } catch (e) { return ''; } };
    const guardar = (k, v) => { try { localStorage.setItem(k, v); } catch (e) { /* sin almacenamiento */ } };
    const sinNombre = () => { try { return sessionStorage.getItem('umbral-sin-local') === '1'; } catch (e) { return false; } };
    const marcarSinNombre = () => { try { sessionStorage.setItem('umbral-sin-local', '1'); } catch (e) { /* nada */ } };
    const puerto = location.port || '80';
    const porNombre = /\.local$/i.test(location.hostname);
    let probando = false;
    let revisada = false;
    let tMudanza = 0;

    if (new URLSearchParams(location.hash.slice(1)).has('sin-local')) marcarSinNombre();

    /** ¿La tele contesta en esa dirección, con este código? (una conexión de prueba que la tele cierra al tiro) */
    function probar(host, listo) {
      if (probando || DEMO || !token || !host) return;
      probando = true;
      let w = null;
      let hecho = false;
      const fin = (ok) => {
        if (hecho) return;
        hecho = true;
        probando = false;
        clearTimeout(reloj);
        try { if (w) w.close(); } catch (e) { /* ya cerrada */ }
        listo(ok);
      };
      const reloj = setTimeout(() => fin(false), 4000);
      try {
        w = new WebSocket(`ws://${host}/ws?t=${encodeURIComponent(token)}&probar=1`);
        w.onopen = () => fin(true);
        w.onerror = () => fin(false);
        w.onclose = () => fin(false);
      } catch (e) {
        fin(false);
      }
    }

    function mudarse(host, extra) {
      location.replace(`http://${host}/#t=${encodeURIComponent(token)}${extra || ''}`);
    }

    /** Con cada estado de la tele: anota sus dos direcciones y, si el celular llega por el nombre, se pasa a él. */
    function estado(m) {
      if (DEMO) return;
      const fija = m.local ? `${m.local}:${puerto}` : '';
      if (fija) guardar('umbral-fija', fija);
      if (m.ip) guardar('umbral-ip', `${m.ip}:${puerto}`);
      if (!fija || porNombre || revisada || sinNombre() || instalado() || leer('umbral-mudada')) return;
      revisada = true;
      probar(fija, (ok) => {
        if (!ok) { marcarSinNombre(); return; }
        guardar('umbral-mudada', '1');   // una vez basta: si se vuelve a abrir por la IP, no se recarga cada vez
        mudarse(fija);
      });
    }

    /** El control agregado a la pantalla de inicio no cambia de página: conecta por la otra dirección sin moverse. */
    function instalado() {
      return !!window.matchMedia && matchMedia('(display-mode: standalone)').matches;
    }

    /** Por dónde se puede llegar a la tele, de la más rápida a la más lenta. */
    function lista() {
      const aqui = location.host.toLowerCase();
      const l = porNombre ? [leer('umbral-ip'), aqui] : [aqui, leer('umbral-fija').toLowerCase()];
      if (conocida && !/\.local(:|$)/.test(conocida)) l.unshift(conocida);
      return l.filter((h, i) => h && l.indexOf(h) === i);
    }

    /**
     * Conectó por la otra dirección. Si la de esta página dejó de contestar, la página se pasa a la que sirve, para que
     * se pueda recargar; pero no mientras se escribe o se le habla al Asistente. El nombre a veces demora en contestar:
     * se le dan más oportunidades.
     */
    function conectada(host) {
      clearTimeout(tMudanza);
      if (host === location.host.toLowerCase() || instalado()) return;
      let malas = 0;
      const revisar = () => probar(location.host, (ok) => {
        if (ok) return;
        if (++malas >= (porNombre ? 4 : 2) && !ocupado() && conocida === host && ws) mudarse(host, porNombre ? '&sin-local=1' : '');
        else tMudanza = setTimeout(revisar, 4000);
      });
      tMudanza = setTimeout(revisar, 3000);
    }

    /** El nombre fijo de la tele, si se conoce ("umbral-7f3a.local"). */
    function nombre() {
      if (porNombre) return location.hostname;
      return leer('umbral-fija').replace(/:\d+$/, '');
    }

    return { estado, lista, conectada, nombre };
  })();

  /** Se está usando algo que no conviene interrumpir recargando la página. */
  function ocupado() {
    const foco = document.activeElement;
    return document.hidden || apretadas.size > 0 || !$('#asistente').hidden
      || !!foco && /^(INPUT|TEXTAREA|SELECT)$/.test(foco.tagName);
  }

  /* ---------- al día con la tele ---------- */

  // La página queda guardada en el celular para que abra al instante, aunque la red ande lenta. Cuando la tele se
  // actualiza, su versión deja de coincidir con la de la página y esta se renueva sola.
  const VERSION = document.documentElement.dataset.v || '';

  function alDia(version) {
    if (DEMO || !/^\d/.test(VERSION) || !version || version === VERSION) return;
    try {
      if (sessionStorage.getItem('umbral-renovada') === version) return;
      if (ocupado()) return;   // se intenta de nuevo con el próximo estado de la tele
      sessionStorage.setItem('umbral-renovada', version);
    } catch (e) {
      return;   // sin memoria podría recargar una y otra vez
    }
    // La página nueva se guarda al final: si la tele se apaga a medio camino, la de antes sigue completa.
    const v = encodeURIComponent(version);
    Promise.all([`control.js?v=${v}`, `control.css?v=${v}`].map((u) => fetch(u).then((res) => { if (!res.ok) throw new Error(u); })))
      .then(() => fetch(location.pathname, { cache: 'reload' }))
      .then((res) => { if (res.ok) location.reload(); })
      .catch(() => { try { sessionStorage.removeItem('umbral-renovada'); } catch (e) { /* otra vez será */ } });
  }

  function linea(texto, tipo) {
    $('#linea').textContent = texto;
    $('#punto').className = 'punto' + (tipo ? ' ' + tipo : '');
  }

  /* ---------- mensajes de la tele ---------- */

  // Al reconectar, la tele manda todo de nuevo: si es igual a lo que ya se ve, no se toca (se perdería un toque a medias).
  const firmas = {};
  function repetido(m) {
    const f = JSON.stringify(m);
    if (firmas[m.t] === f) return true;
    firmas[m.t] = f;
    return false;
  }

  function recibir(m) {
    if (/^(ajustes|apps|perfiles|textos)$/.test(m.t) && repetido(m)) return;
    switch (m.t) {
      case 'estado':
        estado = m;
        pintarEstado();
        direccion.estado(m);
        alDia(m.version);
        break;
      case 'ajustes':
        ajustes = m;
        pintarAjustes();
        break;
      case 'apps':
        apps = m.lista || [];
        try { localStorage.setItem('umbral-apps', JSON.stringify(m)); } catch (e) { /* sin almacenamiento */ }
        pintarApps();
        pintarPerfiles();
        break;
      case 'perfiles':
        perfiles = m.lista || [];
        pintarPerfiles();
        break;
      case 'textos':
        textos = m.lista || [];
        historial = m.historial || [];
        pintarSugerencias();
        pintarGuardados();
        break;
      case 'ciudades':
        pintarCiudades(m.lista || []);
        break;
      case 'aviso':
        aviso(m.v);
        break;
      case 'asistente-resultado':
        asistente.respuesta(m);
        break;
      case 'asistente-progreso':
        asistente.progreso(m);
        break;
      case 'asistente-diagnostico':
        asistente.diagnostico(m);
        break;
      case 'voz-lista':
        asistente.vozLista(m);
        break;
      case 'voz-error':
        asistente.vozError(m);
        break;
      case 'voz-fin':
        asistente.vozFin(m);
        break;
      default:
        break;
    }
  }

  function pintarEstado() {
    const partes = ['Conectado'];
    if (estado.bloqueado) partes.push('tele bloqueada');
    else if (estado.appNombre) partes.push(`en la tele: ${estado.appNombre}`);
    linea(partes.join(' · '), 'ok');
    $('#aviso-vincular').hidden = !!estado.manejaApps || estado.bloqueado;
    const fija = estado.local || direccion.nombre();
    $('#version').textContent = [estado.version ? `Umbral TV ${estado.version}` : '', fija].filter(Boolean).join(' · ');
    pintarControlApps();
  }

  /* ---------- pestañas ---------- */

  function irA(nombre) {
    if ($(`#p-${nombre}`).classList.contains('activo')) return;
    $$('.tab').forEach((t) => t.classList.toggle('activo', t.dataset.tab === nombre));
    $$('.panel').forEach((p) => p.classList.toggle('activo', p.id === `p-${nombre}`));
    window.scrollTo(0, 0);
    if (nombre === 'ajustes') medir();
  }

  // Al tocar, sin esperar a que se levante el dedo (el clic queda para el teclado y los lectores de pantalla).
  $$('.tab').forEach((t) => ['pointerdown', 'click'].forEach((ev) => t.addEventListener(ev, () => irA(t.dataset.tab))));
  $$('[data-ir]').forEach((b) => b.addEventListener('click', () => irA(b.dataset.ir)));

  /* ---------- botones del control ---------- */

  // Estas se pueden mantener: la tele las deja apretadas y las repite sola, como con el control físico. El celular
  // solo avisa que sigue apretando; si se corta, la tele las suelta.
  const SE_MANTIENEN = new Set(['arriba', 'abajo', 'izquierda', 'derecha', 'vol+', 'vol-', 'adelantar', 'retroceder', 'borrar']);
  const CONFIRMA_MS = 150;
  const MAX_APRETADA_MS = 30000;
  let nTecla = 0;

  function tecla(k) {
    enviar({ t: 'tecla', k });   // primero la tecla: vibrar puede demorar
    vibrar();
  }

  /** Aprieta una tecla y devuelve cómo soltarla. */
  function apretar(k) {
    if (!SE_MANTIENEN.has(k) || !viva() || dudosa) {
      tecla(k);
      return () => { /* fue un toque */ };
    }
    const n = ++nTecla;
    enviar({ t: 'baja', k, n });
    vibrar();
    const avisar = (t) => { if (viva()) ws.send(`{"t":"${t}","n":${n}}`); };
    const sigue = setInterval(() => avisar('sigue'), CONFIRMA_MS);
    const sueltala = () => {
      if (!apretadas.delete(sueltala)) return;
      clearInterval(sigue);
      clearTimeout(tope);
      avisar('sube');
    };
    const tope = setTimeout(sueltala, MAX_APRETADA_MS);   // por si el navegador nunca avisa que se levantó el dedo
    apretadas.add(sueltala);
    return sueltala;
  }

  function soltarTeclas() {
    Array.from(apretadas).forEach((f) => f());
  }

  /** Un botón que aprieta apenas se toca y suelta al levantar el dedo. al(): aprieta y devuelve cómo soltar. */
  function boton(b, al) {
    let sueltala = null;
    let ultimo = 0;
    const fin = () => {
      if (!sueltala) return;
      ultimo = Date.now();
      sueltala();
      sueltala = null;
      b.classList.remove('apretado');
    };
    b.addEventListener('pointerdown', (e) => {
      if (e.button) return;
      e.preventDefault();
      fin();
      ultimo = Date.now();
      b.classList.add('apretado');
      sueltala = al() || (() => { /* nada que soltar */ });
    });
    ['pointerup', 'pointercancel', 'pointerleave'].forEach((ev) => b.addEventListener(ev, fin));
    // Un clic sin dedo ni mouse (teclado, lector de pantalla) también cuenta, como un toque.
    b.addEventListener('click', () => { if (Date.now() - ultimo > 700) (al() || (() => {}))(); });
    b.addEventListener('contextmenu', (e) => e.preventDefault());
  }

  $$('[data-k]').forEach((b) => boton(b, () => apretar(b.dataset.k)));

  /* ---------- touchpad: deslizar mueve, tocar elige ---------- */

  function modo(pad) {
    $('#cruz').hidden = pad;
    $('#pad').hidden = !pad;
    $('#modo-cruz').classList.toggle('activo', !pad);
    $('#modo-pad').classList.toggle('activo', pad);
    try { localStorage.setItem('umbral-modo', pad ? 'pad' : 'cruz'); } catch (e) { /* nada */ }
  }

  $('#modo-cruz').addEventListener('click', () => modo(false));
  $('#modo-pad').addEventListener('click', () => modo(true));
  try { if (localStorage.getItem('umbral-modo') === 'pad') modo(true); } catch (e) { /* nada */ }

  (() => {
    const pad = $('#pad');
    const PRIMERO = 18;          // el primer paso sale al tiro
    const QUIETO_MS = 380;       // después de deslizar, dejar el dedo quieto sigue en esa dirección
    let paso = 38;
    let x0 = 0;
    let y0 = 0;
    let inicio = 0;
    let movio = false;
    let activo = false;
    let quieto = 0;
    let sueltala = null;

    const soltarla = () => {
      clearTimeout(quieto);
      if (sueltala) sueltala();
      sueltala = null;
    };

    pad.addEventListener('pointerdown', (e) => {
      if (activo) return;        // un segundo dedo no cuenta
      e.preventDefault();
      try { pad.setPointerCapture(e.pointerId); } catch (err) { /* sin captura */ }
      activo = true;
      movio = false;
      x0 = e.clientX;
      y0 = e.clientY;
      inicio = Date.now();
      paso = Math.max(30, Math.min(56, pad.clientWidth / 9));   // según el ancho: en una tablet, pasos más largos
      pad.classList.add('toque');
    });
    pad.addEventListener('pointermove', (e) => {
      if (!activo) return;
      let hacia = '';
      // Un deslizamiento rápido llega en pocos avisos: se dan todos los pasos que caben en lo recorrido.
      for (;;) {
        const dx = e.clientX - x0;
        const dy = e.clientY - y0;
        const largo = movio ? paso : PRIMERO;
        if (Math.max(Math.abs(dx), Math.abs(dy)) < largo) break;
        if (Math.abs(dx) > Math.abs(dy)) {
          hacia = dx > 0 ? 'derecha' : 'izquierda';
          x0 += Math.sign(dx) * largo;
          y0 = e.clientY;
        } else {
          hacia = dy > 0 ? 'abajo' : 'arriba';
          y0 += Math.sign(dy) * largo;
          x0 = e.clientX;
        }
        movio = true;
        soltarla();
        tecla(hacia);
      }
      if (hacia) quieto = setTimeout(() => { sueltala = apretar(hacia); }, QUIETO_MS);
    });
    const fin = (toque) => {
      if (!activo) return;
      activo = false;
      soltarla();
      pad.classList.remove('toque');
      if (toque && !movio && Date.now() - inicio < 350) tecla('ok');
    };
    pad.addEventListener('pointerup', () => fin(true));
    pad.addEventListener('pointercancel', () => fin(false));
  })();

  /* ---------- números ---------- */

  (() => {
    const caja = $('#teclas-num');
    ['1', '2', '3', '4', '5', '6', '7', '8', '9', 'borrar', '0', 'ok'].forEach((k) => {
      const b = document.createElement('button');
      b.className = 'b';
      b.textContent = k === 'borrar' ? '⌫' : k === 'ok' ? 'OK' : k;
      boton(b, () => apretar(k));
      caja.appendChild(b);
    });
    $('#ver-numeros').addEventListener('click', () => { $('#numeros').hidden = false; });
    $('#cerrar-numeros').addEventListener('click', () => { $('#numeros').hidden = true; });
    $('#numeros').addEventListener('click', (e) => { if (e.target.id === 'numeros') $('#numeros').hidden = true; });
  })();

  /* ---------- Asistente de Google de la tele ---------- */

  const asistente = (() => {
    const capa = $('#asistente');
    const campo = $('#asistente-q');
    const boton = $('#asistente-hablar');
    const estado = $('#asistente-estado');
    const ayuda = $('#asistente-ayuda');
    const resultado = $('#asistente-resultado');
    const ua = navigator.userAgent;
    const Reconocedor = window.SpeechRecognition || window.webkitSpeechRecognition;
    // El navegador solo presta el micrófono a páginas seguras (HTTPS): esta es local, así que en Chrome
    // hay que permitirlo una vez en chrome://flags. Si no, se dicta con el micrófono del teclado.
    const puedeHablar = !!Reconocedor && window.isSecureContext;
    const chromeAndroid = /Android/.test(ua) && /Chrome\/\d/.test(ua) && !/SamsungBrowser|EdgA|OPR|Firefox/.test(ua);
    // Con el control de Google vinculado, la voz del celular va directo al Asistente de la tele (como la app Google TV).
    const puedeGrabar = window.isSecureContext && !!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia)
      && !!(window.AudioContext || window.webkitAudioContext);
    const directa = () => puedeGrabar && teleTiene('voz');
    const estadoInicial = () => (directa() ? 'Toca y habla: te escucha la tele'
      : puedeHablar ? 'Toca y habla, o mantén apretado' : 'Toca para ver cómo hablarle al celular');
    let rec = null;
    let escuchando = false;
    let apretadoEn = 0;
    let dicho = '';
    let fallo = '';
    let pendiente = '';
    let espera = 0;
    let diagnosticoId = '';
    // La tele puede tardar: prueba de varias formas antes de contestar (y avisa cómo va).
    const ESPERA_MS = 45000;

    $('#asistente-voz').hidden = !Reconocedor && !puedeGrabar;
    if (Reconocedor) $('#asistente-texto').textContent = 'La respuesta aparece en la tele. También puedes escribirlo o dictarlo con el teclado:';
    $('#ayuda-chrome').hidden = !chromeAndroid;
    $('#ayuda-otro').hidden = chromeAndroid;
    $('#asistente-origen').value = location.origin;
    // Con la dirección fija (umbral-….local) la casilla no hay que cambiarla aunque la tele cambie de Wi-Fi.
    if (/\.local$/i.test(location.hostname)) $('#asistente-nota-origen').textContent = 'Esta dirección no cambia aunque la tele se cambie de Wi-Fi.';

    const vv = window.visualViewport;
    // Con el teclado del celular abierto, la hoja queda justo encima de él (y no tapada).
    const alTeclado = () => {
      if (!vv || capa.hidden) return;
      capa.style.top = `${vv.offsetTop}px`;
      capa.style.height = `${vv.height}px`;
      capa.style.bottom = 'auto';
    };
    if (vv) {
      vv.addEventListener('resize', alTeclado);
      vv.addEventListener('scroll', alTeclado);
    }

    function mostrarResultado(texto, mal, detalle, accion) {
      resultado.hidden = !texto;
      resultado.classList.toggle('mal', !!mal);
      $('#asistente-resultado-texto').textContent = texto || '';
      $('#asistente-vincular').hidden = accion !== 'vincular';
      $('#asistente-ver-detalle').hidden = !detalle;
      $('#asistente-detalle').hidden = true;
      $('#asistente-detalle-texto').value = detalle || '';
    }

    function cerrar() {
      callar(true);
      if (vivo.activa()) vivo.parar('cerrar');
      capa.hidden = true;
      campo.blur();
      capa.style.top = '';
      capa.style.height = '';
      capa.style.bottom = '';
    }

    /** Le manda el pedido a la tele y espera a que cuente si el Asistente apareció. */
    function pedir(q) {
      const texto = q.trim();
      if (pendiente) return true;
      const id = `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
      if (!enviar({ t: 'asistente', q: texto, id })) return false;
      vibrar();
      pendiente = id;
      mostrarResultado(texto ? `Preguntándole al Asistente: «${texto}»…` : 'Abriendo el Asistente en la tele…');
      esperar(id);
      return true;
    }

    function esperar(id) {
      clearTimeout(espera);
      espera = setTimeout(() => {
        if (pendiente !== id) return;
        pendiente = '';
        mostrarResultado('La tele no respondió. Revisa que esté prendida y con Umbral TV 0.8.2 o más nuevo.', true);
      }, ESPERA_MS);
    }

    /** La tele sigue probando: cuenta en qué va. */
    function progreso(m) {
      if (!m.id || m.id !== pendiente) return;
      mostrarResultado(m.v);
      esperar(m.id);
    }

    /** Pide a la tele lo que sabe del Asistente, para copiarlo. */
    function pedirDiagnostico() {
      const id = `d${Date.now().toString(36)}`;
      if (!enviar({ t: 'asistente-diagnostico', id })) return;
      diagnosticoId = id;
      mostrarResultado('Pidiéndole el diagnóstico a la tele…');
    }

    function diagnostico(m) {
      if (!m.id || m.id !== diagnosticoId) return;
      diagnosticoId = '';
      if (capa.hidden) capa.hidden = false;
      mostrarResultado('Diagnóstico de la tele:', false, m.detalle);
      $('#asistente-detalle').hidden = false;
      $('#asistente-ver-detalle').textContent = 'Ocultar detalles';
    }

    /** Lo que contestó la tele. */
    function respuesta(m) {
      if (!m.id || m.id !== pendiente) return;
      pendiente = '';
      clearTimeout(espera);
      if (m.ok) {
        campo.value = '';
        mostrarResultado('');
        cerrar();
        aviso(m.v);
      } else {
        if (capa.hidden) capa.hidden = false;
        mostrarResultado(m.v, true, m.detalle, m.accion);
      }
    }

    function marcar(si) {
      escuchando = si;
      boton.classList.toggle('escuchando', si);
      boton.setAttribute('aria-pressed', si ? 'true' : 'false');
    }

    /* ---------- voz en vivo: el micrófono del celular le habla al Asistente de la tele ---------- */

    const vivo = (() => {
      const BLOQUE = 2048;           // 256 ms a 8 kHz por mensaje
      const MAX_MS = 12000;
      const SIN_VOZ_MS = 7000;
      const SILENCIO_MS = 1400;
      let id = '';
      let lista = false;
      let cola = [];
      let ctx = null;
      let stream = null;
      let fuente = null;
      let nodo = null;
      let juntas = new Int16Array(0);
      let empezo = 0;
      let hablo = false;
      let calladoDesde = 0;
      let reloj = 0;
      let porCerrar = false;   // ya terminó de grabar, pero la tele todavía no abría el Asistente

      /** Remuestrea a 8 kHz con un filtro pasa bajos (sinc con ventana), guardando lo que queda entre trozos. */
      function remuestreador(de) {
        const paso = de / 8000;
        const corte = 3600 / de;
        const N = 40;
        const taps = new Float32Array(2 * N + 1);
        let suma = 0;
        for (let k = -N; k <= N; k++) {
          const s = k === 0 ? 2 * corte : Math.sin(2 * Math.PI * corte * k) / (Math.PI * k);
          const w = 0.5 + 0.5 * Math.cos(Math.PI * k / (N + 1));
          taps[k + N] = s * w;
          suma += s * w;
        }
        for (let i = 0; i < taps.length; i++) taps[i] /= suma;
        let hist = new Float32Array(0);
        let t = N;
        const filtrar = (buf, i) => {
          let s = 0;
          for (let k = 0; k < taps.length; k++) s += taps[k] * buf[i - N + k];
          return s;
        };
        return (entrada) => {
          const buf = new Float32Array(hist.length + entrada.length);
          buf.set(hist);
          buf.set(entrada, hist.length);
          const salida = [];
          while (t + N + 1 < buf.length) {
            const i0 = Math.floor(t);
            const fr = t - i0;
            salida.push(filtrar(buf, i0) * (1 - fr) + filtrar(buf, i0 + 1) * fr);
            t += paso;
          }
          const desde = Math.max(0, Math.floor(t) - N - 1);
          hist = buf.slice(desde);
          t -= desde;
          return salida;
        };
      }

      function base64(int16) {
        const bytes = new Uint8Array(int16.buffer, int16.byteOffset, int16.byteLength);
        let s = '';
        for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
        return btoa(s);
      }

      function mandar(int16) {
        const m = { t: 'voz-audio', id, a: base64(int16) };
        if (lista) enviar(m);
        else cola.push(m);
      }

      function alAudio(muestras) {
        if (!id) return;
        let energia = 0;
        const nuevas = new Int16Array(muestras.length);
        for (let i = 0; i < muestras.length; i++) {
          const v = Math.max(-1, Math.min(1, muestras[i]));
          nuevas[i] = Math.round(v * 32767);
          energia += v * v;
        }
        const rms = muestras.length ? Math.sqrt(energia / muestras.length) : 0;
        const todas = new Int16Array(juntas.length + nuevas.length);
        todas.set(juntas);
        todas.set(nuevas, juntas.length);
        let i = 0;
        for (; i + BLOQUE <= todas.length; i += BLOQUE) mandar(todas.slice(i, i + BLOQUE));
        juntas = todas.slice(i);
        // Se deja de grabar cuando terminas de hablar (o si no dices nada).
        const ahora = Date.now();
        if (rms > 0.03) {
          hablo = true;
          calladoDesde = 0;
        } else if (hablo && rms < 0.015) {
          if (!calladoDesde) calladoDesde = ahora;
          else if (ahora - calladoDesde > SILENCIO_MS) parar('listo');
        }
        if (!hablo && ahora - empezo > SIN_VOZ_MS) parar('sin-voz');
      }

      function soltarMicrofono() {
        try { if (nodo) nodo.disconnect(); } catch (e) { /* ya estaba */ }
        try { if (fuente) fuente.disconnect(); } catch (e) { /* ya estaba */ }
        try { if (stream) stream.getTracks().forEach((t) => t.stop()); } catch (e) { /* ya estaba */ }
        try { if (ctx) ctx.close(); } catch (e) { /* ya estaba */ }
        nodo = null;
        fuente = null;
        stream = null;
        ctx = null;
      }

      function empezar() {
        if (id && porCerrar) olvidar();
        if (id) return;
        id = `v${Date.now().toString(36)}${Math.random().toString(36).slice(2, 5)}`;
        const mio = id;
        lista = false;
        cola = [];
        juntas = new Int16Array(0);
        hablo = false;
        calladoDesde = 0;
        empezo = Date.now();
        mostrarResultado('');
        if (!enviar({ t: 'voz-inicio', id })) {
          id = '';
          return;
        }
        marcar(true);
        vibrar();
        estado.textContent = 'Abriendo el Asistente en la tele…';
        // El audio se prepara dentro del toque (si no, el navegador lo deja en pausa).
        const AC = window.AudioContext || window.webkitAudioContext;
        ctx = new AC();
        if (ctx.state === 'suspended') ctx.resume().catch(() => { /* se reintenta al conectar */ });
        clearTimeout(reloj);
        reloj = setTimeout(() => parar('tiempo'), MAX_MS);
        navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true, autoGainControl: true } })
          .then((s) => {
            if (id !== mio || !ctx) {
              s.getTracks().forEach((t) => t.stop());
              return;
            }
            stream = s;
            fuente = ctx.createMediaStreamSource(s);
            nodo = ctx.createScriptProcessor(4096, 1, 1);
            const remuestrear = remuestreador(ctx.sampleRate);
            nodo.onaudioprocess = (ev) => alAudio(remuestrear(ev.inputBuffer.getChannelData(0)));
            fuente.connect(nodo);
            nodo.connect(ctx.destination);   // sin esto Chrome no entrega el audio (la salida queda en silencio)
            if (ctx.state === 'suspended') ctx.resume().catch(() => { /* nada */ });
          })
          .catch(() => {
            if (id !== mio) return;
            parar('permiso');
          });
      }

      function olvidar() {
        porCerrar = false;
        id = '';
        cola = [];
        lista = false;
      }

      function parar(motivo) {
        if (!id || porCerrar) return;
        const mio = id;
        clearTimeout(reloj);
        soltarMicrofono();
        if (juntas.length && motivo !== 'permiso') mandar(juntas);
        juntas = new Int16Array(0);
        if (!lista && hablo && cola.length && ['listo', 'tiempo', 'cerrar'].includes(motivo)) {
          // La tele todavía no abre el Asistente: lo grabado se manda apenas lo abra (o se descarta si no abre).
          porCerrar = true;
          setTimeout(() => {
            if (!porCerrar || id !== mio) return;
            enviar({ t: 'voz-fin', id: mio });
            olvidar();
          }, 6000);
        } else {
          if (motivo !== 'error') enviar({ t: 'voz-fin', id: mio });
          olvidar();
        }
        marcar(false);
        if (motivo === 'permiso') {
          estado.textContent = 'Chrome no tiene permiso para el micrófono: tócalo en la barra de direcciones › Permisos.';
        } else if (motivo === 'sin-voz') {
          estado.textContent = 'No te escuché. Toca y habla de nuevo.';
        } else if (motivo === 'error') {
          estado.textContent = estadoInicial();
        } else {
          estado.textContent = estadoInicial();
          if (hablo || motivo === 'tele') {
            campo.value = '';
            cerrar();
            aviso('Listo: la respuesta aparece en la tele.');
          }
        }
      }

      /** La tele abrió el Asistente: lo grabado mientras tanto se manda de una. */
      function abierta(m) {
        if (!id || m.id !== id) return;
        lista = true;
        cola.forEach((x) => enviar(x));
        cola = [];
        if (porCerrar) {
          enviar({ t: 'voz-fin', id });
          olvidar();
          return;
        }
        estado.textContent = 'Te escucha la tele: habla ahora';
      }

      function error(m) {
        if (!id || m.id !== id) return;
        if (porCerrar) {
          olvidar();
        } else {
          lista = false;
          parar('error');
        }
        if (capa.hidden) capa.hidden = false;
        mostrarResultado(m.v, true, '', m.accion);
      }

      /** La tele cerró la sesión (el Asistente dejó de escuchar, o pasó mucho rato). */
      function terminada(m) {
        if (!id || m.id !== id) return;
        if (porCerrar) {
          olvidar();
          return;
        }
        lista = false;
        parar('tele');
      }

      /** Se cortó la conexión: esa sesión de voz ya no existe. Dice si había una. */
      function cortada() {
        if (!id) return false;
        if (porCerrar) olvidar();
        else parar('error');
        return true;
      }

      return { empezar, parar, abierta, error, terminada, cortada, activa: () => !!id && !porCerrar };
    })();

    function hablar() {
      if (escuchando) return;
      dicho = '';
      fallo = '';
      campo.value = '';
      const r = new Reconocedor();
      rec = r;
      r.lang = 'es-CL';
      r.interimResults = true;
      r.continuous = false;
      r.maxAlternatives = 1;
      r.onresult = (e) => {
        let parcial = '';
        for (let i = e.resultIndex; i < e.results.length; i++) {
          if (e.results[i].isFinal) dicho += e.results[i][0].transcript;
          else parcial += e.results[i][0].transcript;
        }
        campo.value = `${dicho}${parcial}`.trim();
      };
      r.onerror = (e) => {
        if (e.error === 'not-allowed' || e.error === 'service-not-allowed') {
          fallo = 'Chrome no tiene permiso para el micrófono: tócalo en la barra de direcciones › Permisos.';
        } else if (e.error === 'no-speech') {
          fallo = 'No te escuché. Toca y habla de nuevo.';
        } else if (e.error === 'network') {
          fallo = 'El celular necesita internet para entender la voz.';
        } else if (e.error !== 'aborted') {
          fallo = 'No se pudo escuchar. Intenta de nuevo.';
        }
      };
      r.onend = () => {
        if (rec !== r) return;   // se canceló (o ya empezó otra): no se pregunta nada
        rec = null;
        marcar(false);
        const q = (dicho || campo.value).trim();
        if (q && pedir(q)) {
          estado.textContent = estadoInicial();
          return;
        }
        estado.textContent = fallo || 'No te escuché. Toca y habla de nuevo.';
      };
      try {
        r.start();
        marcar(true);
        vibrar();
        estado.textContent = 'Escuchando… habla ahora';
      } catch (err) {
        rec = null;
        estado.textContent = 'No se pudo usar el micrófono.';
      }
    }

    /** Deja de escuchar: con lo dicho se pregunta; cancelando, se descarta. */
    function callar(cancelar) {
      if (!rec) return;
      const r = rec;
      if (cancelar) {
        rec = null;
        marcar(false);
        try { r.abort(); } catch (err) { /* ya había terminado */ }
      } else {
        try { r.stop(); } catch (err) { /* ya había terminado */ }
      }
    }

    // Tocar: escucha hasta que dejas de hablar. Mantener apretado: escucha mientras lo apretas.
    boton.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      if (vivo.activa()) { vivo.parar('listo'); return; }
      if (directa()) {
        apretadoEn = Date.now();
        vivo.empezar();
        return;
      }
      if (!puedeHablar) {
        ayuda.hidden = !ayuda.hidden;
        estado.textContent = ayuda.hidden ? ESTADO : 'Mientras tanto, escribe o dicta con el teclado';
        return;
      }
      if (escuchando) { callar(false); return; }
      apretadoEn = Date.now();
      hablar();
    });
    ['pointerup', 'pointercancel'].forEach((ev) => boton.addEventListener(ev, () => {
      if (escuchando && Date.now() - apretadoEn > 700) callar(false);
      if (vivo.activa() && Date.now() - apretadoEn > 700) vivo.parar('listo');   // lo mantuvo apretado y soltó
    }));
    boton.addEventListener('contextmenu', (e) => e.preventDefault());

    $('#ver-asistente').addEventListener('click', () => {
      vibrar();
      capa.hidden = false;
      if (!pendiente) {
        campo.value = '';
        mostrarResultado('');
      }
      estado.textContent = estadoInicial();
      ayuda.hidden = true;
      // Sin micrófono en esta página, se abre el teclado: así queda a mano su micrófono para dictar.
      if (!Reconocedor) {
        campo.focus();
        alTeclado();
      }
    });
    $('#cerrar-asistente').addEventListener('click', cerrar);
    capa.addEventListener('click', (e) => { if (e.target === capa) cerrar(); });
    $('#f-asistente').addEventListener('submit', (e) => {
      e.preventDefault();
      callar(true);
      if (!campo.value.trim() || !pedir(campo.value)) campo.focus();
      else campo.blur();
    });
    $('#asistente-tele').addEventListener('click', () => {
      callar(true);
      pedir('');
    });
    // La tele pide vincular el control de Google para dictarle al Asistente: se pide el código y se va a escribirlo.
    $('#asistente-vincular').addEventListener('click', () => {
      vibrar();
      if (!enviar({ t: 'vincular' })) return;
      cerrar();
      irA('ajustes');
      setTimeout(() => $('#metodo-google').scrollIntoView({ block: 'center', behavior: 'smooth' }), 150);
    });
    $('#asistente-diagnostico').addEventListener('click', () => {
      vibrar();
      pedirDiagnostico();
    });
    $('#asistente-ver-detalle').addEventListener('click', () => {
      const d = $('#asistente-detalle');
      d.hidden = !d.hidden;
      $('#asistente-ver-detalle').textContent = d.hidden ? 'Ver detalles' : 'Ocultar detalles';
    });
    $$('#asistente [data-copiar]').forEach((b) => b.addEventListener('click', () => {
      const c = document.getElementById(b.dataset.copiar);
      c.focus();
      c.select();
      c.setSelectionRange(0, c.value.length);
      let ok = false;
      try { ok = document.execCommand('copy'); } catch (err) { ok = false; }
      c.blur();
      const sel = window.getSelection && window.getSelection();
      if (sel) sel.removeAllRanges();
      aviso(ok ? 'Copiado.' : 'Mantén apretado el texto para copiarlo.');
    }));

    /** La tele se desconectó: lo que estaba por contestar ya no va a llegar. */
    function sinTele() {
      const hablaba = vivo.cortada();
      if (!hablaba && !pendiente) return;
      pendiente = '';
      clearTimeout(espera);
      if (capa.hidden) aviso('Se cortó la conexión con la tele. Pídeselo de nuevo al Asistente.');
      else mostrarResultado('Se cortó la conexión con la tele. Pídeselo de nuevo.', true);
    }

    const ocupado = () => vivo.activa() || !!pendiente;

    return { respuesta, progreso, diagnostico, sinTele, ocupado, vozLista: vivo.abierta, vozError: vivo.error, vozFin: vivo.terminada };
  })();

  /* ---------- teclado: lo que se escribe aparece al tiro en la tele ---------- */

  const caja = $('#texto');
  let enTele = [];   // lo que creemos que dice el campo de la tele, letra por letra

  // Una "letra" es lo que borra una tecla ⌫ en la tele: un emoji compuesto o una bandera cuentan como una.
  const segmentador = typeof Intl !== 'undefined' && Intl.Segmenter ? new Intl.Segmenter('es', { granularity: 'grapheme' }) : null;
  const letras = (s) => (segmentador ? Array.from(segmentador.segment(s), (x) => x.segment) : Array.from(s));

  /** Lleva el campo de la tele de lo que tiene a "nuevo": borra desde donde difieren y escribe el resto. */
  function sincronizar(nuevo) {
    const n = letras(nuevo);
    let i = 0;
    while (i < enTele.length && i < n.length && enTele[i] === n[i]) i++;
    const borrar = enTele.length - i;
    if (borrar > 0) enviar({ t: 'borrar', n: borrar });
    const agregar = n.slice(i).join('');
    if (agregar) enviar({ t: 'texto', v: agregar });
    enTele = n;
  }

  caja.addEventListener('input', () => {
    sincronizar(caja.value);
    pintarSugerencias();
  });

  caja.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') {
      e.preventDefault();
      listo();
    }
  });

  function listo() {
    vibrar();
    enviar({ t: 'listo', v: caja.value });
  }

  $('#t-enter').addEventListener('click', listo);

  // ⌫: borra lo último que escribiste; si no escribiste nada, borra lo que ya tenía el campo de la tele.
  boton($('#t-borrar'), () => {
    if (!enTele.length) return apretar('borrar');
    const uno = () => {
      const l = letras(caja.value);
      l.pop();
      caja.value = l.join('');
      sincronizar(caja.value);
      vibrar();
      pintarSugerencias();
    };
    uno();
    let repite = 0;
    const espera = setTimeout(() => { repite = setInterval(() => { if (enTele.length) uno(); }, 80); }, 400);
    return () => {
      clearTimeout(espera);
      clearInterval(repite);
    };
  });
  $('#t-limpiar').addEventListener('click', () => {
    caja.value = '';
    sincronizar('');
    pintarSugerencias();
    caja.focus();
  });
  $('#t-guardar').addEventListener('click', () => {
    if (!caja.value.trim()) { aviso('Escribe algo para guardarlo.'); return; }
    enviar({ t: 'texto-guardar', v: caja.value });
  });
  $('#t-olvidar').addEventListener('click', () => {
    if (confirm('¿Borrar el historial de lo escrito?')) enviar({ t: 'historial-borrar' });
  });

  function usar(texto) {
    vibrar();
    caja.value = texto;
    sincronizar(texto);
    pintarSugerencias();
  }

  function pintarSugerencias() {
    const q = caja.value.trim().toLowerCase();
    const vistos = new Set();
    const lista = [];
    textos.forEach((t) => { if (!vistos.has(t.v)) { vistos.add(t.v); lista.push({ v: t.v, guardado: true }); } });
    historial.forEach((h) => { if (!vistos.has(h)) { vistos.add(h); lista.push({ v: h, guardado: false }); } });
    const filtrada = lista.filter((x) => !q || (x.v.toLowerCase().includes(q) && x.v.toLowerCase() !== q)).slice(0, 12);
    const el = $('#sugerencias');
    el.innerHTML = '';
    filtrada.forEach((x) => {
      const b = document.createElement('button');
      b.className = 'chip' + (x.guardado ? ' guardado' : '');
      b.textContent = x.v;
      b.addEventListener('click', () => usar(x.v));
      el.appendChild(b);
    });
  }

  function pintarGuardados() {
    const ul = $('#guardados');
    ul.innerHTML = '';
    textos.forEach((t) => {
      const li = document.createElement('li');
      li.innerHTML = `<span>${esc(t.v)}</span><button class="mini primario">Escribir</button><button class="mini">Borrar</button>`;
      const [escribir, borrar] = li.querySelectorAll('button');
      escribir.addEventListener('click', () => usar(t.v));
      borrar.addEventListener('click', () => enviar({ t: 'texto-borrar', id: t.id }));
      ul.appendChild(li);
    });
  }

  /* ---------- apps y enlaces ---------- */

  function nombreApp(pkg) {
    const a = apps.find((x) => x.pkg === pkg);
    return a ? a.label : pkg;
  }

  function pintarApps() {
    const el = $('#apps');
    el.innerHTML = '';
    apps.forEach((a) => {
      const b = document.createElement('button');
      b.className = 'app';
      const letra = document.createElement('span');
      letra.className = 'letra';
      letra.textContent = (a.label || '?').charAt(0).toUpperCase();
      if (!DEMO) {
        const img = new Image();
        img.alt = '';
        img.loading = 'lazy';   // recién cuando se van a ver: la red queda libre para las teclas
        img.decoding = 'async';
        img.onload = () => letra.replaceWith(img);
        letra.appendChild(img);
        img.src = `/icono/${encodeURIComponent(a.pkg)}?t=${encodeURIComponent(token)}`;
      }
      const nombre = document.createElement('span');
      nombre.textContent = a.label;
      b.appendChild(letra);
      b.appendChild(nombre);
      b.addEventListener('click', () => { vibrar(); enviar({ t: 'app', pkg: a.pkg }); });
      el.appendChild(b);
    });
    const sel = $('#pf-app');
    const antes = sel.value;
    sel.innerHTML = '<option value="">App (opcional)</option>' +
      apps.map((a) => `<option value="${esc(a.pkg)}">${esc(a.label)}</option>`).join('');
    sel.value = antes || (apps.find((a) => a.pkg === 'com.netflix.ninja') ? 'com.netflix.ninja' : '');
  }

  // Las apps de la última vez, mientras llega la lista de la tele.
  try {
    const m = JSON.parse(localStorage.getItem('umbral-apps') || 'null');
    if (m && Array.isArray(m.lista) && !DEMO) recibir(m);
  } catch (e) { /* se espera la lista */ }

  $('#f-enlace').addEventListener('submit', (e) => {
    e.preventDefault();
    const url = $('#enlace').value.trim();
    if (!url) return;
    enviar({ t: 'enlace', url });
  });

  /* ---------- perfiles con código ---------- */

  function pintarPerfiles() {
    const ul = $('#perfiles');
    ul.innerHTML = '';
    perfiles.forEach((p) => {
      const li = document.createElement('li');
      li.innerHTML = `<span>${esc(p.nombre)}<small>${esc(p.app ? nombreApp(p.app) : 'Cualquier app')} · ${'•'.repeat(p.largo || 4)}</small></span>` +
        '<button class="mini primario">Escribir código</button><button class="mini">Borrar</button>';
      const [usarB, borrar] = li.querySelectorAll('button');
      usarB.addEventListener('click', () => { vibrar(); enviar({ t: 'perfil-usar', id: p.id }); });
      borrar.addEventListener('click', () => {
        if (confirm(`¿Borrar el perfil “${p.nombre}”?`)) enviar({ t: 'perfil-borrar', id: p.id });
      });
      ul.appendChild(li);
    });
  }

  $('#f-perfil').addEventListener('submit', (e) => {
    e.preventDefault();
    const nombre = $('#pf-nombre').value.trim();
    const pin = $('#pf-pin').value.trim();
    if (!nombre) { aviso('Ponle un nombre al perfil.'); return; }
    if (!/^\d{4,8}$/.test(pin)) { aviso('El código son de 4 a 8 números.'); return; }
    if (enviar({ t: 'perfil-guardar', nombre, app: $('#pf-app').value, pin })) {
      $('#pf-nombre').value = '';
      $('#pf-pin').value = '';
    }
  });

  /* ---------- ajustes ---------- */

  /* Control de apps: por depuración (ADB de la propia tele) o vinculando el control remoto de Google. */

  const ADB = {
    apagado: ['gris', 'Apagado', 'Usa la depuración por red de la tele, la misma que usa instalar.bat. La tele pregunta una sola vez.'],
    conectando: ['', 'Conectando…', 'Umbral TV se está conectando con la depuración de la tele.'],
    permiso: ['', 'Falta aceptar en la tele', ''],
    conectado: ['ok', 'Activo', 'Las flechas, los números y el teclado funcionan en todas las apps.'],
    rapido: ['ok', 'Activo · modo rápido', 'Cada tecla llega al instante a cualquier app.'],
    'sin-depuracion': ['mal', 'La depuración por red está apagada', 'Umbral TV intenta prenderla sola. Si no puede, actívala en la tele:'],
    error: ['mal', 'No se aceptó en la tele', 'La tele no recibió el permiso. Toca Reintentar y acepta el aviso con el control de la tele.'],
    olvido: ['mal', 'La tele olvidó el permiso', 'Toca Reintentar y acepta el aviso en la tele. Marca «Permitir siempre» para que no vuelva a preguntar.'],
  };

  const GOOGLE = {
    vinculado: ['ok', 'Vinculado', 'Las flechas, los números y el teclado funcionan en todas las apps.'],
    'sin-vincular': ['gris', 'Sin vincular', 'La tele muestra un código de 6 caracteres y lo escribes aquí.'],
    esperando: ['', 'Escribe el código', 'En la tele apareció un código de 6 caracteres. Escríbelo aquí.'],
    conectando: ['', 'Conectando…', 'Si se queda así, toca Vincular.'],
    'no-disponible': ['mal', 'No disponible', 'Esta tele no parece tener el control remoto de Google. Usa la opción por depuración.'],
  };

  function pintarControlApps() {
    pintarAdb();
    pintarGoogle();
    const d = [
      `Tele: ${location.host || 'simulada'} · Umbral TV ${estado.version || ''}`,
      `Depuración: ${estado.adb || '-'}${estado.adbRapido ? ' · modo rápido' : ''}${estado.adbDetalle ? ` (${estado.adbDetalle})` : ''}`,
      `Google: ${estado.avanzado || '-'}${estado.avanzadoDetalle ? ` (${estado.avanzadoDetalle})` : ''}`,
      `Celulares conectados: ${estado.conectados || 0}`,
      `Conexión: ${conocida || 'simulada'} · ida y vuelta ${Math.round(demora)} ms`,
      `Tiempos en la tele: ${estado.tiempos || '-'}`,
    ].join('\n');
    $('#detalle').textContent = d;
  }

  function pintarAdb() {
    const el = $('#metodo-adb');
    const firma = `${estado.adb}|${estado.adbRapido}|${estado.avanzado}`;
    $('#animaciones').classList.toggle('apagado', estado.adb !== 'conectado');
    if (el.dataset.firma === firma) return;
    el.dataset.firma = firma;
    const clave = estado.adb === 'conectado' && estado.adbRapido ? 'rapido' : estado.adb;
    const [clase, titulo, texto] = ADB[clave] || ADB.apagado;
    // Con el control de Google vinculado, las apps y el Asistente funcionan sin la depuración: queda como opcional.
    const opcional = estado.avanzado === 'vinculado';
    let html = `<h4>Por depuración <small>${opcional ? 'OPCIONAL' : 'RECOMENDADO'}</small></h4>` +
      `<div class="estado-v ${opcional && clase === 'mal' ? 'gris' : clase}">${titulo}</div>`;
    if (texto) html += `<div class="texto-v">${texto}</div>`;
    if (opcional && estado.adb !== 'conectado') {
      html += '<div class="texto-v">Con el control de Google vinculado no hace falta: solo sirve para que las actualizaciones se instalen sin preguntar y para algunos ajustes.</div>';
    }
    if (estado.adb === 'permiso') {
      html += '<div class="pide">La tele está preguntando <b>«¿Permitir la depuración?»</b>. Marca <b>«Permitir siempre»</b> y elige <b>«Permitir»</b>. Ojo: al bajar puede quedar en «Cancelar».</div>';
    }
    if (estado.adb === 'sin-depuracion') {
      html += '<ol class="pasos"><li>En la tele: <b>Configuración › Preferencias del dispositivo › Información</b>, presiona OK 7 veces sobre <b>Compilación</b>.</li>' +
        '<li>En <b>Opciones para desarrolladores</b> activa <b>Depuración por USB</b> y, si aparece, <b>Depuración de red</b>.</li>' +
        '<li>Toca <b>Reintentar</b>.</li></ol>';
    }
    if (estado.adb === 'apagado' || !estado.adb) {
      html += '<button class="b primario" data-adb="activar">Activar</button>';
    } else if (estado.adb === 'sin-depuracion' || estado.adb === 'error' || estado.adb === 'olvido') {
      html += '<div class="dos"><button class="b primario" data-adb="activar">Reintentar</button><button class="b" data-adb="desactivar">Desactivar</button></div>';
    } else {
      html += '<button class="b" data-adb="desactivar">Desactivar</button>';
    }
    el.innerHTML = html;
    $$('[data-adb]', el).forEach((b) => b.addEventListener('click', () => {
      vibrar();
      enviar({ t: `adb-${b.dataset.adb}` });
    }));
  }

  function pintarGoogle() {
    const el = $('#metodo-google');
    const firma = `${estado.avanzado}`;
    if (el.dataset.firma === firma) return;
    el.dataset.firma = firma;
    const [clase, titulo, texto] = GOOGLE[estado.avanzado] || GOOGLE.conectando;
    let html = `<h4>Vinculando la tele</h4><div class="estado-v ${clase}">${titulo}</div>`;
    if (texto) html += `<div class="texto-v">${texto}</div>`;
    if (estado.avanzado === 'esperando') {
      html += '<input id="codigo" maxlength="7" autocomplete="off" autocapitalize="characters" spellcheck="false" placeholder="A1B2C3">' +
        '<button class="b primario" id="confirmar">Confirmar</button><button class="b" id="vincular">Pedir otro código</button>';
    } else if (estado.avanzado !== 'vinculado') {
      html += '<button class="b" id="vincular">Vincular</button>';
    }
    el.innerHTML = html;
    const v = $('#vincular');
    if (v) v.addEventListener('click', () => { vibrar(); enviar({ t: 'vincular' }); });
    const c = $('#confirmar');
    if (c) {
      const mandar = () => enviar({ t: 'codigo', v: $('#codigo').value });
      c.addEventListener('click', mandar);
      $('#codigo').addEventListener('keydown', (e) => { if (e.key === 'Enter') mandar(); });
      setTimeout(() => $('#codigo').focus(), 50);
    }
  }

  /** Pregunta y respuesta a la tele, varias veces seguidas: la del medio dice cuánto demora en reaccionar. */
  function medir() {
    const el = $('#respuesta');
    if (!viva() || alMedir) return;
    const m = [];
    const listo = () => {
      if (!alMedir) return;
      alMedir = null;
      if (!m.length) return;
      m.sort((a, b) => a - b);
      const ms = Math.max(1, Math.round(m[m.length >> 1]));
      const [nota, consejo] = ms < 40 ? ['excelente', ''] : ms < 100 ? ['buena', '']
        : ms < 200 ? ['regular', 'Si notas demora, acércate al router o usa la red de 5 GHz.']
          : ['lenta', 'El Wi-Fi está demorando las teclas: acércate al router o usa la red de 5 GHz en la tele y el celular.'];
      el.innerHTML = `La tele te contesta en <b>${ms} ms</b>: ${nota}. ${consejo}`;
      el.hidden = false;
      pintarControlApps();
    };
    alMedir = (ms) => { if (m.push(ms) >= 8) listo(); };
    for (let i = 0; i < 8; i++) setTimeout(ping, i * 60);
    setTimeout(listo, 3000);
  }

  $$('[data-anim]').forEach((b) => b.addEventListener('click', () => {
    if (estado.adb !== 'conectado') {
      aviso('Primero activa el control de apps por depuración (más arriba).');
      return;
    }
    vibrar();
    enviar({ t: 'animaciones', v: b.dataset.anim });
  }));

  $('#ver-detalle').addEventListener('click', () => {
    const d = $('#detalle');
    d.hidden = !d.hidden;
    $('#ver-detalle').textContent = d.hidden ? 'Ver detalles técnicos' : 'Ocultar detalles';
  });

  function pintarAjustes() {
    const c = ajustes.ciudad ? `${ajustes.ciudad}${ajustes.ciudadAuto ? ' (según la zona horaria de la tele)' : ''}` : 'sin elegir';
    $('#ciudad-actual').textContent = `Ciudad: ${c}`;
    const min = String(ajustes.afk != null ? ajustes.afk : 5);
    const sel = $('#afk');
    if (!Array.from(sel.options).some((o) => o.value === min)) {
      const o = document.createElement('option');
      o.value = min;
      o.textContent = `${min} minutos`;
      sel.appendChild(o);
    }
    sel.value = min;
  }

  function pintarCiudades(lista) {
    const ul = $('#ciudades');
    ul.innerHTML = '';
    if (!lista.length) { aviso('No encontré esa ciudad.'); return; }
    lista.forEach((c) => {
      const li = document.createElement('li');
      li.innerHTML = `<span>${esc(c.nombre)}<small>${esc(c.detalle || '')}</small></span><button class="mini primario">Elegir</button>`;
      li.querySelector('button').addEventListener('click', () => {
        enviar({ t: 'ciudad', nombre: c.nombre, lat: c.lat, lon: c.lon });
        ul.innerHTML = '';
        $('#ciudad').value = '';
        aviso(`Clima de ${c.nombre}: listo en unos segundos.`);
      });
      ul.appendChild(li);
    });
  }

  $('#f-ciudad').addEventListener('submit', (e) => {
    e.preventDefault();
    const q = $('#ciudad').value.trim();
    if (q.length >= 2) enviar({ t: 'ciudad-buscar', q });
  });
  $('#afk').addEventListener('change', () => enviar({ t: 'afk', min: Number($('#afk').value) }));
  $('#afk-ahora').addEventListener('click', () => { vibrar(); enviar({ t: 'afk-ahora' }); });
  $('#abrir-umbral').addEventListener('click', () => { vibrar(); enviar({ t: 'umbral' }); });
  $('#ajustes-tele').addEventListener('click', () => {
    vibrar();
    enviar({ t: 'configuracion' });
    aviso('Mira la tele: se abrió la configuración. Muévete con las flechas.');
  });
  $('#bloquear').addEventListener('click', () => {
    if (confirm('¿Bloquear la tele? Para volver a usarla hay que escribir el PIN.')) enviar({ t: 'bloquear' });
  });

  /* ---------- avisos ---------- */

  let tAviso = 0;
  function aviso(texto) {
    const t = $('#toast');
    t.textContent = texto;
    t.hidden = false;
    clearTimeout(tAviso);
    tAviso = setTimeout(() => { t.hidden = true; }, 3600);
  }

  /* ---------- tele simulada (solo al abrir el archivo en un navegador) ---------- */

  function teleDeMentira() {
    const q = new URLSearchParams(location.search);
    const s = {
      readyState: 0,
      close() { this.readyState = 3; },
      send(texto) {
        const m = JSON.parse(texto);
        (window.__teclas = window.__teclas || []).push(m);
        if (m.t === 'ping') setTimeout(() => this.emitir({ t: 'pong', n: m.n }), 12);
        if (m.t === 'vincular') setTimeout(() => this.emitir({ t: 'estado', ...est, avanzado: 'esperando' }), 400);
        if (m.t === 'adb-activar') {
          setTimeout(() => this.emitir({ t: 'estado', ...est, adb: 'permiso' }), 300);
          setTimeout(() => this.emitir({ t: 'estado', ...est, adb: 'conectado', adbRapido: true, manejaApps: true }), 1500);
        }
        if (m.t === 'adb-desactivar') this.emitir({ t: 'estado', ...est, adb: 'apagado' });
        if (m.t === 'voz-inicio') {
          window.__vozDemo = { inicio: m.id, audio: [], fin: null };
          setTimeout(() => this.emitir(q.has('voz-vincular')
            ? { t: 'voz-error', id: m.id, accion: 'vincular', v: 'Para que el Asistente de la tele te escuche por el celular, vincula una vez el control de Google.' }
            : { t: 'voz-lista', id: m.id }), q.has('voz-lenta') ? 2500 : 300);
        }
        if (m.t === 'voz-audio' && window.__vozDemo) window.__vozDemo.audio.push(m.a);
        if (m.t === 'voz-fin' && window.__vozDemo) window.__vozDemo.fin = m.id;
        if (m.t === 'asistente-diagnostico') {
          setTimeout(() => this.emitir({
            t: 'asistente-diagnostico', id: m.id,
            detalle: 'Umbral TV 0.8.4 · Android 11 (30) · Caixun C55\nInicios de Google: com.google.android.tvlauncher (desactivado)\n'
              + 'Control por depuración: activo\nVentanas:\n  17:01:12.785 com.netflix.ninja/com.netflix.ninja.MainActivity\n'
              + 'Teclas del control:\n  17:02:01 KEYCODE_SEARCH (control 5, código 217)',
          }), 400);
        }
        if (m.t === 'asistente') {
          if (/vincular/i.test(m.q)) {
            setTimeout(() => this.emitir({
              t: 'asistente-resultado', id: m.id, ok: false, accion: 'vincular',
              v: 'En esta tele el Asistente solo escucha al micrófono del control. Para dictarle desde el celular, vincula una vez el control de Google: toca el botón y escribe el código que aparezca en la tele.',
              detalle: 'Umbral TV 0.8.6 · Android 11 (30) · Caixun C55\nVoz por el control de Google: el control de Google no está vinculado (sin-vincular)',
            }), 500);
            return;
          }
          const falla = q.has('asistente-falla') || /falla/i.test(m.q);
          if (falla) setTimeout(() => this.emitir({ t: 'asistente-progreso', id: m.id, v: 'Dictándole al Asistente…' }), 250);
          setTimeout(() => this.emitir(falla ? {
            t: 'asistente-resultado', id: m.id, ok: false,
            v: 'La tele no mostró el Asistente. En «Ver detalles» está lo que pasó.',
            detalle: 'Umbral TV 0.8.2 · Android 11 (30) · Caixun C55\nBúsqueda global: com.google.android.katniss/.search.SearchActivity\n'
              + 'GLOBAL_SEARCH: com.google.android.katniss/.search.SearchActivity\nIntentos:\nGLOBAL_SEARCH → … → no cambió (com.codezxmax.umbral/.MainActivity)',
          } : {
            t: 'asistente-resultado', id: m.id, ok: true,
            v: m.q ? `La tele le preguntó al Asistente: «${m.q}»` : 'El Asistente quedó escuchando en la tele: háblale al control de la tele.',
          }), falla ? 1200 : 600);
        }
        if (m.t === 'codigo') setTimeout(() => this.emitir({ t: 'aviso', v: '¡Listo! El control avanzado quedó vinculado.' }), 300);
        if (m.t === 'ciudad-buscar') {
          setTimeout(() => this.emitir({ t: 'ciudades', lista: [
            { nombre: 'Santiago', detalle: 'Región Metropolitana, Chile', lat: -33.45, lon: -70.65 },
            { nombre: 'Santiago de Compostela', detalle: 'Galicia, España', lat: 42.88, lon: -8.54 },
          ] }), 300);
        }
      },
      emitir(m) { if (this.onmessage) this.onmessage({ data: JSON.stringify(m) }); },
    };
    const est = {
      nombre: 'Usuario', bloqueado: false, avanzado: q.get('avanzado') || 'sin-vincular', adb: q.get('adb') || 'apagado',
      app: 'com.netflix.ninja', appNombre: 'Netflix', version: '0.8.7', conectados: 1, local: 'umbral-7f3a.local', ip: '192.168.1.34',
      voz: !q.has('sin-voz'),
    };
    est.manejaApps = est.adb === 'conectado' || est.avanzado === 'vinculado';
    setTimeout(() => {
      s.readyState = 1;
      s.onopen();
      s.emitir({ t: 'estado', ...est });
      s.emitir({ t: 'ajustes', afk: 5, ciudad: 'Santiago', ciudadAuto: true });
      s.emitir({ t: 'apps', lista: [
        { pkg: 'com.netflix.ninja', label: 'Netflix' }, { pkg: 'com.google.android.youtube.tv', label: 'YouTube' },
        { pkg: 'com.crunchyroll.crunchyroid', label: 'Crunchyroll' }, { pkg: 'com.wbd.stream', label: 'Max' },
        { pkg: 'com.mediatek.wwtv.tvcenter', label: 'TV' }, { pkg: 'com.android.vending', label: 'Google Play Store' },
      ] });
      s.emitir({ t: 'perfiles', lista: [{ id: '1', nombre: 'Netflix · Papá', app: 'com.netflix.ninja', largo: 4 }] });
      s.emitir({ t: 'textos', lista: [{ id: 'a', v: 'correo@ejemplo.cl' }], historial: ['lofi para estudiar', 'the bear', 'resumen de la fecha'] });
      const tab = q.get('tab');
      if (tab) irA(tab);
    }, 150);
    return s;
  }

  conectar();
})();
