/*
 * Umbral TV — lógica de la interfaz.
 * En el TV corre dentro del WebView de la app y habla con Android por window.Umbral.
 * Abierto en un navegador normal usa datos simulados (para ver y ajustar el diseño):
 *   ?menu           parte en el menú (sesión iniciada)
 *   ?remoto         abre la ventana del control desde el celular
 *   ?afk            modo protector de pantalla (lo que muestra el protector de Android)
 *   ?clima=61       código del clima simulado (61 = lluvia); ?sin-clima para no tener clima
 *   ?sin-servicio, ?sin-inicio, ?actualizacion   avisos del menú
 *   ?sin-continuar, ?continuar=app               tarjeta "Continuar viendo"
 *   ?ajustes, ?ajustes=wifi                      configuración (wifi, bt, pantalla, apps, umbral, celular, sistema)
 *   ?panel, ?panel=wifi                          la configuración encima de lo que se está viendo
 *   ?sin-adb, ?sin-permiso                       configuración sin control por depuración o sin permisos
 */
(() => {
  'use strict';

  const real = typeof window.Umbral !== 'undefined';
  const B = real ? window.Umbral : mockBridge();
  const Q = new URLSearchParams(location.search);
  const MODO_PROTECTOR = Q.has('afk');
  const PANEL = Q.has('panel');   // la configuración sola, encima de lo que se está viendo
  const AFK = window.UmbralAfk;

  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));
  const parse = (t, d) => { try { return JSON.parse(t); } catch (e) { return d; } };
  const yes = (v) => v === true || v === 'true';
  const esc = (s) => String(s).replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
  const tiene = (m) => typeof B[m] === 'function';
  const poner = (e, texto) => { if (e.textContent !== texto) e.textContent = texto; };   // si no cambió, no se redibuja

  const ICON = {
    del: '<path d="M9 6h11v12H9l-6-6z"/><path d="M12.5 9.5l5 5M17.5 9.5l-5 5"/>',
    ok: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    ajustes: '<circle cx="12" cy="12" r="3"/><path d="M19.4 13.5a7.6 7.6 0 0 0 0-3l2-1.6-2-3.4-2.4.9a7.6 7.6 0 0 0-2.6-1.5L14 2.5h-4l-.4 2.4A7.6 7.6 0 0 0 7 6.4l-2.4-.9-2 3.4 2 1.6a7.6 7.6 0 0 0 0 3l-2 1.6 2 3.4 2.4-.9a7.6 7.6 0 0 0 2.6 1.5l.4 2.4h4l.4-2.4a7.6 7.6 0 0 0 2.6-1.5l2.4.9 2-3.4z"/>',
    key: '<circle cx="8" cy="15" r="4"/><path d="M11 12l8-8M16 7l2 2M14 9l2 2"/>',
    user: '<circle cx="12" cy="8" r="4"/><path d="M4.5 20c1.4-3.6 4.3-5.5 7.5-5.5s6.1 1.9 7.5 5.5"/>',
    lock: '<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>',
    input: '<path d="M3.5 8.5h17v4l-2.5 3h-12l-2.5-3z"/><path d="M8 11.5h8"/>',
    hdmi: '<path d="M3 8h18v5l-2.5 3h-13L3 13z"/><path d="M7 11h10"/>',
    tv: '<rect x="3" y="4.5" width="18" height="12.5" rx="2"/><path d="M8.5 20.5h7M12 17v3.5"/>',
    pc: '<rect x="4.5" y="5" width="15" height="10" rx="1.5"/><path d="M2.5 19h19"/>',
    av: '<circle cx="7" cy="12" r="3"/><circle cx="17" cy="12" r="3"/><path d="M7 12h.01M17 12h.01"/>',
    update: '<path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3"/><path d="M19.5 4.5v4h-4"/>',
    celular: '<rect x="7" y="2.5" width="10" height="19" rx="2.4"/><path d="M10.5 18.5h3"/>',
    afk: '<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M3.6 16.4l5-5 4 4 2.4-2.4 5.4 5.4"/><circle cx="16" cy="9.2" r="1.5"/>',
    wifi: '<path d="M2.5 9a14 14 0 0 1 19 0"/><path d="M5.8 12.5a9.3 9.3 0 0 1 12.4 0"/><path d="M9.1 16a4.6 4.6 0 0 1 5.8 0"/><path d="M12 19.5h.01"/>',
    buscar: '<circle cx="11" cy="11" r="6.5"/><path d="M20.5 20.5l-4.9-4.9"/>',
    aviso: '<path d="M12 3.5l9.5 16.5h-19z"/><path d="M12 10v4.5M12 17.3h.01"/>',
    flecha: '<path d="M12 19V5M6 11l6-6 6 6"/>',
  };
  const svg = (name) => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true">${ICON[name]}</svg>`;
  const PLAY = '<svg class="lleno" viewBox="0 0 24 24" aria-hidden="true"><path d="M7 4.8v14.4c0 .8.9 1.3 1.6.8l11-7.2c.6-.4.6-1.2 0-1.6l-11-7.2C7.9 3.5 7 4 7 4.8z"/></svg>';

  /* Avatar ilustrado (propio de Umbral TV) */
  const AVATAR = '<svg viewBox="0 0 120 120" aria-hidden="true"><defs>' +
    '<linearGradient id="av-f" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#d9ecff"/><stop offset="1" stop-color="#93bdf2"/></linearGradient>' +
    '<clipPath id="av-c"><circle cx="60" cy="60" r="60"/></clipPath></defs>' +
    '<g clip-path="url(#av-c)"><rect width="120" height="120" fill="url(#av-f)"/>' +
    '<path d="M14 126c2-26 21-40 46-40s44 14 46 40z" fill="#ffb53f"/>' +
    '<path d="M44 88c4 7 9 10 16 10s12-3 16-10" fill="none" stroke="#f08f1c" stroke-width="3"/>' +
    '<path d="M51 70h18v16c0 5-4 8-9 8s-9-3-9-8z" fill="#eaa785"/>' +
    '<ellipse cx="41.5" cy="57" rx="4.6" ry="6.4" fill="#f0b38f"/><ellipse cx="78.5" cy="57" rx="4.6" ry="6.4" fill="#f0b38f"/>' +
    '<ellipse cx="60" cy="54" rx="19" ry="22.5" fill="#f7c7a5"/>' +
    '<path d="M39.5 52c-3-17 8-30 23-30 13 0 22 8 21.5 21-.1 3.4-.8 6.4-2 9.3-2.2-7.6-7.8-13-16-14.6-6.3 5.4-15.6 9-26.5 14.3z" fill="#3b3f9e"/>' +
    '<path d="M57 25c7-4 18-3 23 4" fill="none" stroke="#5a61c9" stroke-width="3" stroke-linecap="round"/>' +
    '<circle cx="52.5" cy="57" r="2.3" fill="#2c2a3a"/><circle cx="67.5" cy="57" r="2.3" fill="#2c2a3a"/>' +
    '<path d="M53.5 66c3.8 3.6 9.2 3.6 13 0" fill="none" stroke="#c4614e" stroke-width="2.6" stroke-linecap="round"/>' +
    '<circle cx="48" cy="63" r="3.2" fill="#f4a08a" opacity=".55"/><circle cx="72" cy="63" r="3.2" fill="#f4a08a" opacity=".55"/>' +
    '</g></svg>';

  /* Íconos del clima a color */
  const NUBE_C = 'M7 19h10.5a4 4 0 0 0 .6-7.95 6 6 0 0 0-11.5-1.4A4.7 4.7 0 0 0 7 19z';
  const SOL_C = (cx, cy, r) => `<circle cx="${cx}" cy="${cy}" r="${r}" fill="url(#cl-sol)"/>` +
    [0, 45, 90, 135, 180, 225, 270, 315].map((a) => {
      const rad = (a * Math.PI) / 180;
      const x1 = cx + Math.cos(rad) * (r + 1.6);
      const y1 = cy + Math.sin(rad) * (r + 1.6);
      const x2 = cx + Math.cos(rad) * (r + 3.4);
      const y2 = cy + Math.sin(rad) * (r + 3.4);
      return `<path d="M${x1.toFixed(2)} ${y1.toFixed(2)}L${x2.toFixed(2)} ${y2.toFixed(2)}" stroke="#ffb22e" stroke-width="1.7" stroke-linecap="round"/>`;
    }).join('');
  const DEFS_C = '<defs><radialGradient id="cl-sol" cx="40%" cy="35%"><stop offset="0" stop-color="#ffe680"/><stop offset="1" stop-color="#ffb21f"/></radialGradient>' +
    '<linearGradient id="cl-nube" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffffff"/><stop offset="1" stop-color="#cdd8ea"/></linearGradient>' +
    '<linearGradient id="cl-gris" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#b8c3d6"/><stop offset="1" stop-color="#7d8aa3"/></linearGradient></defs>';
  const NUBE_EN = (y, gris) => `<path d="${NUBE_C}" transform="translate(0 ${y})" fill="url(#${gris ? 'cl-gris' : 'cl-nube'})"/>`;
  const GOTAS = '<path d="M8.5 20.8l-.9 2.2M12.5 20.8l-.9 2.2M16.5 20.8l-.9 2.2" stroke="#5db2ff" stroke-width="1.8" stroke-linecap="round"/>';
  const DIBUJOS_C = {
    sol: SOL_C(12, 12, 5),
    luna: '<path d="M18.8 15.4A8 8 0 0 1 8.6 5.2a8 8 0 1 0 10.2 10.2z" fill="#ffe08a"/>',
    'parcial-dia': SOL_C(9, 8.5, 3.8) + NUBE_EN(1.5),
    'parcial-noche': '<path d="M14.6 10.6A5.6 5.6 0 0 1 7.5 3.5a5.6 5.6 0 1 0 7.1 7.1z" fill="#ffe08a"/>' + NUBE_EN(1.5),
    nublado: NUBE_EN(0),
    niebla: NUBE_EN(-2.5) + '<path d="M5 19.5h14M7 22.5h10" stroke="#b8c3d6" stroke-width="1.8" stroke-linecap="round"/>',
    llovizna: NUBE_EN(-2.5) + '<path d="M9 21h.01M13 21h.01M17 21h.01M11 23.4h.01M15 23.4h.01" stroke="#5db2ff" stroke-width="2.2" stroke-linecap="round"/>',
    lluvia: NUBE_EN(-2.5, true) + GOTAS,
    tormenta: NUBE_EN(-2.5, true) + '<path d="M12.8 17.6l-2.3 3.4h3l-2.2 3.4" fill="none" stroke="#ffc83d" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"/>',
    nieve: NUBE_EN(-2.5) + '<path d="M9 21.2h.01M13 21.2h.01M17 21.2h.01M11 23.6h.01M15 23.6h.01" stroke="#ffffff" stroke-width="2.4" stroke-linecap="round"/>',
  };
  let idSvg = 0;   // cada dibujo usa sus propios id: un degradado dentro de algo oculto no se pinta en otro lado

  function climaIcono(codigo, dia) {
    const t = AFK.tipo(codigo);
    let d = t;
    if (t === 'despejado') d = dia ? 'sol' : 'luna';
    else if (t === 'parcial') d = dia ? 'parcial-dia' : 'parcial-noche';
    const n = ++idSvg;
    return `<svg class="c" viewBox="0 0 24 26" aria-hidden="true">${DEFS_C}${DIBUJOS_C[d] || DIBUJOS_C.nublado}</svg>`
      .replace(/cl-(sol|nube|gris)/g, `cl-$1-${n}`);
  }

  let st = readState();
  let current = null;        // 'lock' | 'home'
  let entry = '';            // PIN que se está escribiendo
  let appsLoaded = false;
  let inputsLoaded = false;
  let modal = null;          // { step: 'cur'|'new'|'rep', buf, cur, next }
  let remoto = 0;            // intervalo que refresca la ventana del control remoto
  let toastTimer = 0;
  let ultimaTecla = Date.now();
  let AJ = null;             // panel de configuración (ajustes.js)

  function readState() {
    return Object.assign(
      { name: '', locked: true, pinLength: 4, pinDefault: false, service: true, home: true, version: '', update: null, afk: 5 },
      parse(B.state(), {})
    );
  }

  /* ---------- reloj, nombre y clima ---------- */

  const fmtTime = new Intl.DateTimeFormat('es-CL', { hour: '2-digit', minute: '2-digit', hour12: false });
  const fmtDate = new Intl.DateTimeFormat('es-CL', { weekday: 'long', day: 'numeric', month: 'long' });

  function tick() {
    const d = new Date();
    const time = fmtTime.format(d);
    const day = fmtDate.format(d);
    const date = day.charAt(0).toUpperCase() + day.slice(1);
    $$('[data-clock]').forEach((e) => poner(e, time));
    $$('[data-date]').forEach((e) => poner(e, date));
  }

  function applyName() {
    const name = (st.name || '').trim();
    $$('[data-name]').forEach((e) => poner(e, name));
    $$('[data-initial]').forEach((e) => poner(e, (name.charAt(0) || '·').toUpperCase()));
    $$('[data-version]').forEach((e) => poner(e, st.version ? `Umbral TV ${st.version}` : ''));
    $$('[data-avatar]').forEach((e) => { if (!e.firstChild) e.innerHTML = AVATAR.replace(/av-([fc])/g, `av-$1-${++idSvg}`); });
    poner($('#lock-hint'), `Ingresa los ${st.pinLength} dígitos para desbloquear`);
  }

  function renderClima() {
    const c = tiene('clima') ? parse(B.clima(), null) : null;
    const chip = $('[data-clima-chip]');
    const sep = $('[data-clima-sep]');
    const linea = $('[data-clima-linea]');
    if (!c || !c.actual) {
      chip.hidden = true;
      sep.hidden = true;
      linea.hidden = true;
      return;
    }
    const icono = () => climaIcono(c.actual.codigo, c.actual.dia);   // uno distinto para cada lugar
    const temp = `${Math.round(Number(c.actual.temp))}°C`;
    const desc = AFK.texto(c.actual.codigo);
    const firma = `${temp}|${c.actual.codigo}|${c.actual.dia}|${c.ciudad}`;
    if (chip.dataset.firma !== firma) {
      chip.dataset.firma = firma;
      chip.innerHTML = `${icono()}<span>${temp} · ${esc(desc)}</span>`;
      linea.innerHTML = `${icono()}<span>${temp}${c.ciudad ? ` · ${esc(c.ciudad)}` : ` · ${esc(desc)}`}</span>`;
    }
    chip.hidden = false;
    sep.hidden = false;
    linea.hidden = false;
  }

  /* ---------- teclado numérico ---------- */

  function buildKeypad(el, onKey) {
    el.innerHTML = '';
    ['1', '2', '3', '4', '5', '6', '7', '8', '9', 'del', '0', 'ok'].forEach((k) => {
      const b = document.createElement('button');
      b.className = 'key f';
      b.tabIndex = -1;
      b.dataset.key = k;
      if (k === 'del') { b.innerHTML = svg('del'); b.setAttribute('aria-label', 'Borrar'); }
      else if (k === 'ok') { b.innerHTML = svg('ok'); b.setAttribute('aria-label', 'Entrar'); }
      else b.textContent = k;
      b.addEventListener('click', () => onKey(k));
      el.appendChild(b);
    });
  }

  function renderDots(el, filled, total) {
    let html = '';
    for (let i = 0; i < total; i++) html += `<span class="dot${i < filled ? ' on' : ''}"></span>`;
    el.innerHTML = html;
  }

  function fail(dots, msg, text) {
    msg.className = 'msg err';
    msg.textContent = text;
    dots.classList.remove('shake');
    void dots.offsetWidth;
    dots.classList.add('shake', 'err');
    setTimeout(() => dots.classList.remove('err'), 700);
  }

  /* ---------- inicio de sesión ---------- */

  function lockKey(k) {
    if (k === 'del') {
      entry = entry.slice(0, -1);
    } else if (k === 'ok') {
      submitPin();
      return;
    } else if (entry.length < st.pinLength) {
      entry += k;
      if (entry.length === st.pinLength) {
        renderLockDots();
        setTimeout(submitPin, 120);
        return;
      }
    }
    renderLockDots();
  }

  function renderLockDots() {
    renderDots($('#lock-dots'), entry.length, st.pinLength);
  }

  function submitPin() {
    if (!entry) return;
    if (entry.length < st.pinLength) {
      fail($('#lock-dots'), $('#lock-msg'), 'Faltan números');
      return;
    }
    const r = Number(B.tryPin(entry));
    entry = '';
    if (r === 0) {
      st = readState();
      show('home');
      return;
    }
    renderLockDots();
    fail($('#lock-dots'), $('#lock-msg'), r > 0 ? `Demasiados intentos. Espera ${r} s.` : 'PIN incorrecto');
  }

  function lockMessage() {
    const m = $('#lock-msg');
    if (st.pinDefault) {
      m.className = 'msg pin-inicial';
      m.innerHTML = `${svg('key')}PIN inicial: 1234`;
    } else {
      m.className = 'msg';
      m.textContent = '';
    }
  }

  /* ---------- menú: botones redondos de arriba ---------- */

  function renderRedondos() {
    const box = $('#redondos');
    if (box.childElementCount) return;
    [
      ['celular', 'Control desde el celular', abrirRemoto],
      ['wifi', 'Wi-Fi', () => AJ.abrir('wifi')],
      ['buscar', 'Buscar', () => { if (!(B.openSearch && yes(B.openSearch()))) toast('Esta tele no tiene búsqueda'); }],
      ['ajustes', 'Configuración', () => AJ.abrir('')],
    ].forEach(([icono, nombre, fn]) => {
      const b = document.createElement('button');
      b.className = 'redondo f';
      b.tabIndex = -1;
      b.innerHTML = svg(icono);
      b.setAttribute('aria-label', nombre);
      b.addEventListener('click', fn);
      box.appendChild(b);
    });
  }

  /* ---------- menú: apps ---------- */

  const SWATCH = [
    'linear-gradient(135deg, #2b3a6b, #4a2f70)', 'linear-gradient(135deg, #12506e, #2b3a6b)',
    'linear-gradient(135deg, #5a2a55, #2e2f6b)', 'linear-gradient(135deg, #1f5a52, #213a6b)',
    'linear-gradient(135deg, #6b3a16, #6b1f3a)', 'linear-gradient(135deg, #3d2f7a, #1d4f7a)',
    'linear-gradient(135deg, #1b4d6b, #4b2b80)', 'linear-gradient(135deg, #2f3b4f, #1f2a3d)',
  ];

  function placeholder(a) {
    const d = document.createElement('span');
    d.className = 'ph';
    let h = 0;
    for (const c of a.pkg) h = (h * 31 + c.charCodeAt(0)) >>> 0;
    d.style.background = SWATCH[h % SWATCH.length];
    d.textContent = a.label;
    return d;
  }

  function appCard(a) {
    const b = document.createElement('button');
    b.className = 'card f';
    b.tabIndex = -1;
    b.dataset.pkg = a.pkg;

    const art = document.createElement('span');
    art.className = 'art';
    if (real) {
      const img = new Image();
      img.alt = '';
      const asIcon = () => {
        art.className = 'art icon';
        img.onerror = () => { img.remove(); art.className = 'art'; art.appendChild(placeholder(a)); };
        img.src = '/icon/' + encodeURIComponent(a.pkg);
      };
      if (a.banner) {
        img.onerror = asIcon;
        img.src = '/banner/' + encodeURIComponent(a.pkg);
      } else {
        asIcon();
      }
      art.appendChild(img);
    } else {
      art.appendChild(placeholder(a));
    }

    const label = document.createElement('span');
    label.className = 'label';
    label.textContent = a.label;

    b.appendChild(art);
    b.appendChild(label);
    b.addEventListener('click', () => {
      if (!yes(B.launch(a.pkg))) toast(`No se pudo abrir ${a.label}`);
    });
    return b;
  }

  function loadApps() {
    const list = parse(B.apps(), []);
    const grid = $('#apps');
    const active = document.activeElement;
    const keep = active && active.dataset ? active.dataset.pkg : null;
    grid.innerHTML = '';
    if (!list.length) grid.innerHTML = '<p class="empty">No hay apps para mostrar.</p>';
    list.forEach((a) => grid.appendChild(appCard(a)));
    $('#apps-cuenta').textContent = list.length ? (list.length === 1 ? '1 app' : `${list.length} apps`) : '';
    appsLoaded = true;
    if (keep) {
      const again = grid.querySelector(`[data-pkg="${CSS.escape(keep)}"]`);
      if (again) focus(again);
    }
    ensureFocus();
  }

  function pildora(icon, text, onClick) {
    const b = document.createElement('button');
    b.className = 'pildora f';
    b.tabIndex = -1;
    b.innerHTML = `${svg(icon)}<span></span>`;
    b.querySelector('span').textContent = text;
    b.addEventListener('click', onClick);
    return b;
  }

  function iconoEntrada(label) {
    const l = String(label).toLowerCase();
    if (/hdmi/.test(l)) return 'hdmi';
    if (/pc|vga|computador/.test(l)) return 'pc';
    if (/\bav\b|video|compuesto|componente/.test(l)) return 'av';
    if (/tv|antena|cable|sintoniza|tdt|isdb|atsc|dvb/.test(l)) return 'tv';
    return 'input';
  }

  function loadInputs() {
    const list = parse(B.inputs(), []);
    const grid = $('#inputs');
    grid.innerHTML = '';
    list.forEach((i) => grid.appendChild(pildora(iconoEntrada(i.label), i.label, () => {
      if (!yes(B.openInput(i.id))) toast(`No se pudo abrir ${i.label}`);
    })));
    $('#row-inputs').hidden = !list.length;
    inputsLoaded = true;
  }

  function renderSystem() {
    const grid = $('#system');
    if (grid.childElementCount) return;
    grid.appendChild(pildora('ajustes', 'Configuración', () => AJ.abrir('')));
    grid.appendChild(pildora('celular', 'Control remoto', abrirRemoto));
    grid.appendChild(pildora('afk', 'Modo AFK', () => AFK.iniciar(B)));
    grid.appendChild(pildora('key', 'Cambiar PIN', openPinChange));   // tu nombre: en Configuración › Umbral TV
    grid.appendChild(pildora('lock', 'Bloquear', () => { B.lock(); sync(); }));
    grid.appendChild(pildora('update', 'Actualizar', () => {
      if (st.update) { startUpdate(); return; }
      toast('Buscando una versión nueva…');
      B.checkUpdate();
    }));
  }

  /* ---------- menú: continuar viendo ---------- */

  function renderHero() {
    const c = tiene('continuar') ? parse(B.continuar(), null) : null;
    const hero = $('#hero');
    if (!c || !c.pkg) {
      const tenia = !hero.hidden;
      hero.hidden = true;
      hero.dataset.firma = '';
      if (tenia) ensureFocus();
      return;
    }
    const firma = `${c.pkg}|${c.titulo}|${c.subtitulo}|${c.arte || ''}|${c.fuente}`;
    hero.hidden = false;
    if (hero.dataset.firma === firma) return;
    hero.dataset.firma = firma;
    const deVideo = c.fuente === 'sesion';
    $('#hero-kicker').textContent = deVideo ? `Continuar viendo en ${c.app}` : `Continuar en ${c.app}`;
    $('#hero-titulo').textContent = deVideo && c.subtitulo ? `${c.titulo} • ${c.subtitulo}` : c.titulo;
    const boton = $('#hero-boton');
    boton.innerHTML = `${PLAY}<span>${deVideo ? 'Reproducir' : `Abrir ${esc(c.app)}`}</span>`;
    boton.onclick = () => {
      if (!yes(B.reanudar(c.pkg))) toast(`No se pudo abrir ${c.app}`);
    };
    const arte = $('#hero-arte');
    arte.className = 'hero-arte';
    arte.innerHTML = '';
    const img = new Image();
    img.alt = '';
    if (c.arte) {
      img.src = c.arte;
    } else if (real) {
      arte.classList.add('banner');
      img.onerror = () => { img.src = '/icon/' + encodeURIComponent(c.pkg); img.onerror = () => img.remove(); };
      img.src = '/banner/' + encodeURIComponent(c.pkg);
    } else {
      return;
    }
    arte.appendChild(img);
  }

  /* ---------- actualizaciones ---------- */

  function startUpdate() {
    const r = String(B.installUpdate());
    if (r === 'ok') toast('Descargando la actualización…');
    else if (r === 'permiso') toast('Autoriza a Umbral TV para instalar apps y vuelve a intentarlo');
    else if (r === 'ocupado') toast('La actualización ya se está descargando');
    else toast('Ya tienes la versión más nueva');
  }

  function updateChecked() {
    sync();
    if (st.update) toast(`Hay una versión nueva: ${st.update.name}`);
    else toast(st.version ? `Ya tienes la versión más nueva (${st.version})` : 'Ya tienes la versión más nueva');
  }

  /* ---------- avisos ---------- */

  function aviso(icono, html, accion, fn) {
    const d = document.createElement('div');
    d.className = icono === 'lock' ? 'aviso fijo' : 'aviso';
    d.innerHTML = `<span class="ico${icono === 'lock' ? ' gris' : ''}">${svg(icono)}</span><span class="txt">${html}</span>`;
    const b = document.createElement('button');
    b.className = 'btn f';
    b.tabIndex = -1;
    b.textContent = accion;
    b.addEventListener('click', fn);
    d.appendChild(b);
    return d;
  }

  function renderNotices() {
    const box = $('#notices');
    const sig = `${st.pinDefault}|${st.service}|${st.home}|${st.update ? st.update.name : ''}`;
    if (box.dataset.sig === sig) return;
    box.dataset.sig = sig;
    box.innerHTML = '';
    const lista = [];
    if (st.update) {
      lista.push(aviso('flecha', `<b>Versión nueva ${esc(st.update.name)}:</b> lista para instalar.`, 'Actualizar', startUpdate));
    }
    if (!st.service) {
      lista.push(aviso('aviso', '<b>Umbral TV está desactivado:</b> actívalo en Accesibilidad para que aparezca al prender la tele.',
        'Activar', () => B.openAccessibility()));
    }
    if (st.home === false) {
      lista.push(aviso('aviso', '<b>Configuración de inicio pendiente:</b> evita que aparezca el inicio antiguo al salir.',
        'Arreglar', () => B.fixHome()));
    }
    if (st.pinDefault) {
      lista.push(aviso('lock', '<b>PIN de seguridad: 1234</b>', 'Cambiar PIN', openPinChange));
    }
    for (let i = 0; i < lista.length; i += 2) {
      const barra = document.createElement('div');
      barra.className = 'avisos';
      lista.slice(i, i + 2).forEach((a) => barra.appendChild(a));
      box.appendChild(barra);
    }
    ensureFocus();
  }

  /* ---------- control desde el celular ---------- */

  const ADB_TXT = {
    conectado: ['ok', 'Control de apps por depuración: activo. El celular maneja todas las apps.'],
    permiso: ['aviso', 'Acepta en la tele «Permitir la depuración» (marca «Permitir siempre»).'],
    conectando: ['', 'Control de apps por depuración: conectando…'],
    'sin-depuracion': ['mal', 'Control de apps por depuración: la depuración por red está apagada en la tele.'],
    error: ['mal', 'Control de apps por depuración: no se aceptó el permiso en la tele.'],
  };
  const GOOGLE_TXT = {
    vinculado: ['ok', 'Control de Google vinculado: el celular maneja todas las apps.'],
    esperando: ['aviso', 'Escribe en el celular el código que aparece en la tele.'],
  };

  function abrirRemoto() {
    const info = tiene('remoto') ? parse(B.remoto(), null) : null;
    if (!info || !info.url) {
      toast(info && info.error ? info.error : 'El control desde el celular se activa junto con el servicio de Umbral TV (Accesibilidad).', 6000);
      return;
    }
    $('#remoto').hidden = false;
    pintarRemoto(info);
    clearInterval(remoto);
    remoto = setInterval(() => pintarRemoto(parse(B.remoto(), null)), 2000);
    focus($('#remoto-cerrar'));
  }

  function pintarRemoto(info) {
    if (!info || !info.url) return;
    const caja = $('#qr');
    if (caja.dataset.url !== info.url) {
      const q = qrcode(0, 'M');
      q.addData(info.url);
      q.make();
      caja.innerHTML = q.createSvgTag({ cellSize: 4, margin: 0, scalable: true }).replace('fill="black"', 'fill="#111827"');
      caja.dataset.url = info.url;
    }
    $('#remoto-url').textContent = info.url.split('#')[0];
    $('#remoto-fija').hidden = !info.fija;
    $('#remoto-fija').innerHTML = info.fija
      ? `Dirección fija: <b>${esc(info.fija.replace('http://', ''))}</b> · sigue sirviendo aunque la tele cambie de Wi-Fi`
      : '';
    const otras = info.otras || [];
    $('#remoto-otras').hidden = !otras.length;
    $('#remoto-otras').textContent = otras.length ? `Si no abre, prueba: ${otras.join(' · ')}` : '';
    const n = Number(info.conectados) || 0;
    const items = [n > 0 ? ['ok', n === 1 ? '1 celular conectado.' : `${n} celulares conectados.`] : ['', 'Ningún celular conectado todavía.']];
    if (info.adb && ADB_TXT[info.adb]) items.push(ADB_TXT[info.adb]);
    if (GOOGLE_TXT[info.avanzado]) items.push(GOOGLE_TXT[info.avanzado]);
    if (info.adb !== 'conectado' && info.avanzado !== 'vinculado') {
      items.push(['aviso', 'Para manejar Netflix, YouTube y las demás apps: en el celular, Ajustes › Control de apps.']);
    }
    $('#remoto-estado').innerHTML = items.map(([c, t]) => `<li class="${c}">${esc(t)}</li>`).join('');
  }

  function cerrarRemoto() {
    if ($('#remoto').hidden) return;
    clearInterval(remoto);
    remoto = 0;
    $('#remoto').hidden = true;
    ensureFocus();
  }

  $('#remoto-cerrar').addEventListener('click', cerrarRemoto);
  $('#remoto-nuevo').addEventListener('click', () => {
    B.nuevoToken();
    pintarRemoto(parse(B.remoto(), null));
    toast('Código nuevo: los celulares conectados tienen que escanearlo otra vez.', 4000);
  });

  /* ---------- cambiar PIN ---------- */

  const STEPS = {
    cur: ['Cambiar PIN', 'Escribe tu PIN actual'],
    new: ['PIN nuevo', 'De 4 a 6 números. Termina con ✓'],
    rep: ['Repite el PIN nuevo', 'Para confirmar'],
  };

  function openPinChange() {
    modal = { step: 'cur', buf: '', cur: '', next: '' };
    $('#modal').hidden = false;
    renderModal();
    focus($('#modal-keypad [data-key="5"]'));
  }

  function closeModal() {
    if (!modal) return;
    modal = null;
    $('#modal').hidden = true;
    ensureFocus();
  }

  function modalTotal() {
    if (modal.step === 'cur') return st.pinLength;
    if (modal.step === 'new') return Math.min(6, Math.max(4, modal.buf.length));
    return modal.next.length;
  }

  function renderModal() {
    $('#modal-title').textContent = STEPS[modal.step][0];
    $('#modal-text').textContent = STEPS[modal.step][1];
    renderDots($('#modal-dots'), modal.buf.length, modalTotal());
    const m = $('#modal-msg');
    m.className = 'msg';
    m.textContent = '';
  }

  function modalKey(k) {
    const m = modal;
    if (!m) return;
    if (k === 'del') { m.buf = m.buf.slice(0, -1); renderModal(); return; }
    if (k === 'ok') { modalNext(); return; }
    const max = m.step === 'new' ? 6 : modalTotal();
    if (m.buf.length >= max) return;
    m.buf += k;
    renderModal();
    if (m.step !== 'new' && m.buf.length === modalTotal()) setTimeout(modalNext, 120);
  }

  function modalNext() {
    const m = modal;
    if (!m) return;
    const dots = $('#modal-dots');
    const msg = $('#modal-msg');
    if (m.step === 'cur') {
      if (m.buf.length !== st.pinLength) return;
      if (yes(B.checkPin(m.buf))) {
        m.cur = m.buf; m.buf = ''; m.step = 'new';
        renderModal();
      } else {
        m.buf = '';
        renderModal();
        fail(dots, msg, 'PIN incorrecto');
      }
    } else if (m.step === 'new') {
      if (m.buf.length < 4) { fail(dots, msg, 'Usa al menos 4 números'); return; }
      m.next = m.buf; m.buf = ''; m.step = 'rep';
      renderModal();
    } else {
      if (m.buf.length !== m.next.length) return;
      if (m.buf === m.next && yes(B.changePin(m.cur, m.next))) {
        closeModal();
        st = readState();
        applyName();
        renderNotices();
        if (AJ) AJ.refrescar();
        toast('PIN actualizado');
      } else {
        m.buf = ''; m.next = ''; m.step = 'new';
        renderModal();
        fail(dots, msg, 'No coincide. Escríbelo de nuevo');
      }
    }
  }

  /* ---------- pantallas ---------- */

  function show(name) {
    current = name;
    closeModal();
    cerrarRemoto();
    if (AJ) AJ.cerrar();
    document.body.classList.toggle('en-lock', name === 'lock');
    $('#lock').hidden = name !== 'lock';
    $('#home').hidden = name !== 'home';
    if (name === 'lock') {
      entry = '';
      renderLockDots();
      lockMessage();
      focus($('#lock-keypad [data-key="5"]'));
    } else {
      renderRedondos();
      renderNotices();
      renderHero();
      renderSystem();
      if (!appsLoaded) loadApps();
      if (!inputsLoaded) loadInputs();
      goTop();
    }
  }

  function sync() {
    st = readState();
    applyName();
    tick();
    if (PANEL) {
      // Encima de otra app solo está la configuración: si la tele se bloqueó, se cierra.
      if (st.locked) { if (tiene('cerrarPanel')) B.cerrarPanel(); return; }
      if (AJ) AJ.refrescar();
      return;
    }
    renderClima();
    if (st.locked) {
      if (current !== 'lock') show('lock');
      else lockMessage();
    } else if (current !== 'home') {
      show('home');
    } else {
      renderNotices();
      renderHero();
      if (AJ) AJ.refrescar();
    }
  }

  function goTop() {
    $('#home-scroll').scrollTop = 0;
    const c = $('#apps-carrusel');
    if (c) c.scrollLeft = 0;
    focus($('#apps .f') || focusables()[0]);
  }

  /* ---------- navegación con el control ---------- */

  function scope() {
    if (modal) return $('#modal');
    if (!$('#remoto').hidden) return $('#remoto');
    if (AJ && AJ.abierto()) return AJ.elemento();
    return current === 'lock' ? $('#lock') : $('#home');
  }

  function focusables() {
    return $$('.f', scope()).filter((el) => el.offsetParent !== null);
  }

  function defaultFocus() {
    if (modal) return $('#modal-keypad [data-key="5"]');
    if (!$('#remoto').hidden) return $('#remoto-cerrar');
    if (AJ && AJ.abierto()) return AJ.focoInicial();
    if (current === 'lock') return $('#lock-keypad [data-key="5"]');
    return $('#apps .f') || focusables()[0];
  }

  function ensureFocus() {
    const a = document.activeElement;
    if (a && a.classList && a.classList.contains('f') && scope().contains(a) && a.offsetParent !== null) return;
    focus(defaultFocus());
  }

  /** Enfoca y deja a la vista. Primero mide y después cambia, para que la tele calcule la página una sola vez. */
  function focus(el) {
    if (!el) return;
    const enPanel = !!AJ && AJ.contiene(el);
    const carrusel = enPanel ? null : el.closest('.carrusel');
    const x = carrusel ? destinoX(carrusel, el) : null;
    const y = enPanel ? AJ.destino(el) : destinoY(el);
    el.focus({ preventScroll: true });
    if (x !== null) carrusel.scrollLeft = x;
    if (y !== null) (enPanel ? AJ.caja() : $('#home-scroll')).scrollTop = y;
  }

  /** En el carrusel de apps, hasta dónde correr la fila para que la app enfocada quede a la vista. null: ya se ve. */
  function destinoX(c, el) {
    const cr = c.getBoundingClientRect();
    const r = el.getBoundingClientRect();
    const margen = cr.width * 0.08;
    let x = null;
    if (r.left < cr.left + margen) x = c.scrollLeft - (cr.left + margen - r.left) - cr.width * 0.04;
    else if (r.right > cr.right - margen) x = c.scrollLeft + (r.right - (cr.right - margen)) + cr.width * 0.04;
    if (!el.previousElementSibling) x = 0;
    return x === null ? null : Math.max(0, x);
  }

  /** Lo mismo hacia arriba y abajo, en el menú. */
  function destinoY(el) {
    const sc = $('#home-scroll');
    if (!sc.contains(el)) return null;
    const s = sc.getBoundingClientRect();
    const r = el.getBoundingClientRect();
    const row = el.closest('.row, .hero, .bar, #notices');
    let top = r.top;
    if (row) {
      const rr = row.getBoundingClientRect();
      if (r.top - rr.top < r.height * 1.6) top = rr.top;   // que se vea el título de la fila
    }
    const pad = s.height * 0.1;
    let y = null;
    if (el.closest('.bar, #notices') || (row && row.id === 'hero')) y = 0;
    else if (top < s.top + pad) y = sc.scrollTop + (top - s.top - pad);
    else if (r.bottom > s.bottom - pad) y = sc.scrollTop + (r.bottom - s.bottom + pad);
    return y === null ? null : Math.max(0, y);
  }

  function move(dir) {
    const items = focusables();
    const cur = document.activeElement;
    if (!items.includes(cur)) { focus(defaultFocus()); return; }
    const a = cur.getBoundingClientRect();
    const horizontal = dir === 'left' || dir === 'right';
    let cands = [];
    for (const el of items) {
      if (el === cur) continue;
      const b = el.getBoundingClientRect();
      let gap, overlap, offset;
      if (horizontal) {
        gap = dir === 'right' ? b.left - a.right : a.left - b.right;
        overlap = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
        offset = Math.abs((b.top + b.bottom) - (a.top + a.bottom)) / 2;
      } else {
        gap = dir === 'down' ? b.top - a.bottom : a.top - b.bottom;
        overlap = Math.min(a.right, b.right) - Math.max(a.left, b.left);
        // Entre filas solo cuentan los que se ven (el carrusel puede tener apps fuera de la pantalla)
        if (b.right < 0 || b.left > window.innerWidth) continue;
        offset = Math.abs((b.left + b.right) - (a.left + a.right)) / 2;
      }
      if (gap < -2) continue;
      if (horizontal && overlap <= 0) continue;   // izquierda/derecha solo dentro de la misma fila
      cands.push({ el, gap, offset });
    }
    if (!cands.length) return;
    const nearest = Math.min.apply(null, cands.map((c) => c.gap));
    cands = cands.filter((c) => c.gap <= nearest + 8);
    cands.sort((x, y) => x.offset - y.offset);
    focus(cands[0].el);
  }

  function typeDigit(d) {
    if (modal) modalKey(d);
    else if (AJ && AJ.escribiendo()) AJ.texto(d);
    else if (current === 'lock') lockKey(d);
  }

  /** Sale del modo AFK si estaba activo. Devuelve true si lo cerró. */
  function despertar() {
    ultimaTecla = Date.now();
    if (!AFK.activo()) return false;
    AFK.detener();
    renderClima();
    ensureFocus();
    return true;
  }

  function back() {
    if (despertar()) return;
    if (modal) {
      if (modal.buf) modalKey('del');
      else closeModal();
      return;
    }
    if (!$('#remoto').hidden) { cerrarRemoto(); return; }
    if (AJ && AJ.abierto()) { AJ.atras(); return; }
    if (current === 'lock') { lockKey('del'); return; }
    if (document.activeElement !== $('#apps .f')) goTop();
  }

  function home() {
    despertar();
    if (current !== 'home') return;
    closeModal();
    cerrarRemoto();
    if (AJ) AJ.cerrar();
    renderHero();
    goTop();
  }

  /* ---------- a la velocidad de cada tele ---------- */

  // Mide cuánto demora esta tele en dibujar cada movimiento. Si le cuesta, el menú pasa solo al modo liviano (sin
  // animaciones ni brillos difusos) para que el foco llegue al tiro. Lo recuerda hasta la próxima versión.
  const RITMO = (() => {
    const CLAVE = 'umbral-liviano';
    const LENTO_MS = 55;
    const CUANTAS = 12;
    let medidas = [];
    let liviano = false;
    let pintando = false;
    let corriendo = false;

    function aplicar(si) {
      liviano = si;
      document.documentElement.classList.toggle('liviano', si);
    }

    try { if (st.version && localStorage.getItem(CLAVE) === st.version) aplicar(true); } catch (e) { /* sin memoria */ }

    function anotar(ms) {
      medidas.push(ms);
      if (medidas.length < CUANTAS) return;
      medidas.sort((a, b) => a - b);
      const medio = Math.round(medidas[CUANTAS >> 1]);
      medidas = [];
      if (!liviano && medio > LENTO_MS) {
        aplicar(true);
        try { localStorage.setItem(CLAVE, st.version); } catch (e) { /* sin memoria */ }
      }
      if (tiene('ritmo')) B.ritmo(medio, liviano);
    }

    /** Con una flecha mantenida no hay animaciones: cada paso reemplaza al anterior. */
    function correr(si) {
      corriendo = si;
      document.documentElement.classList.toggle('corriendo', si);
    }

    return {
      solto: () => { if (corriendo) correr(false); },
      /** Con una flecha mantenida: false si el movimiento anterior todavía no se dibuja. Así nunca queda atrasada. */
      libre: () => !pintando,
      /** Un movimiento que empezó con la tecla e; repite: la tecla seguía apretada. */
      mide(e, repite) {
        const ahora = performance.now();
        const desde = e.timeStamp > 0 && e.timeStamp <= ahora && ahora - e.timeStamp < 3000 ? e.timeStamp : ahora;
        if (repite !== corriendo) correr(repite);
        pintando = true;
        requestAnimationFrame(() => {
          setTimeout(() => { pintando = false; }, 0);
          if (!repite) requestAnimationFrame(() => anotar(performance.now() - desde));
        });
      },
    };
  })();

  // No todos los WebView marcan las repeticiones (e.repeat): también lo es la misma tecla otra vez sin haberse soltado.
  let apretada = 0;
  let apretadaHora = 0;

  function sigueApretada(e) {
    const hora = performance.now();
    const sigue = e.repeat || (apretada === e.keyCode && hora - apretadaHora < 700);
    apretada = e.keyCode;
    apretadaHora = hora;
    return sigue;
  }

  const ARROWS = { ArrowLeft: 'left', ArrowUp: 'up', ArrowRight: 'right', ArrowDown: 'down' };
  const ARROW_CODES = { 37: 'left', 38: 'up', 39: 'right', 40: 'down' };

  document.addEventListener('keydown', (e) => {
    if (MODO_PROTECTOR) return;
    if (despertar()) { e.preventDefault(); return; }

    const dir = ARROWS[e.key] || ARROW_CODES[e.keyCode];
    if (dir) {
      e.preventDefault();
      const repite = sigueApretada(e);
      if (repite && !RITMO.libre()) return;
      RITMO.mide(e, repite);
      move(dir);
      return;
    }

    // Contraseña del Wi-Fi con un teclado de verdad (USB o Bluetooth)
    if (AJ && AJ.escribiendo() && !modal && $('#remoto').hidden) {
      if (e.key === 'Backspace' || e.keyCode === 8) { e.preventDefault(); AJ.borrar(1); return; }
      if (e.key && e.key.length === 1 && !e.ctrlKey && !e.metaKey && !e.altKey) { e.preventDefault(); AJ.texto(e.key); return; }
    }

    if (e.key === 'Enter' || e.key === ' ' || e.keyCode === 13 || e.keyCode === 23) {
      e.preventDefault();
      if (e.repeat) return;
      const el = document.activeElement;
      if (el && el.classList.contains('f')) el.click();
      return;
    }

    let digit = null;
    if (/^[0-9]$/.test(e.key)) digit = e.key;
    else if (e.keyCode >= 48 && e.keyCode <= 57) digit = String(e.keyCode - 48);
    else if (e.keyCode >= 96 && e.keyCode <= 105) digit = String(e.keyCode - 96);
    if (digit !== null) { e.preventDefault(); typeDigit(digit); return; }

    if (e.key === 'Backspace' || e.key === 'Escape' || e.keyCode === 8 || e.keyCode === 27) {
      e.preventDefault();
      back();
    }
  });

  document.addEventListener('keyup', () => {
    apretada = 0;
    RITMO.solto();
  });

  /** Tras unos minutos sin tocar el control en Umbral TV, entra el modo AFK. */
  function revisarAfk() {
    const minutos = Number(st.afk) || 0;
    if (!minutos || AFK.activo() || modal || !$('#remoto').hidden || (AJ && AJ.abierto())) return;
    if (document.hidden) return;
    if (Date.now() - ultimaTecla >= minutos * 60000) AFK.iniciar(B);
  }

  /* ---------- aviso breve ---------- */

  function toast(text, ms = 2600) {
    const t = $('#toast');
    t.textContent = text;
    t.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { t.hidden = true; }, ms);
  }

  /* ---------- arranque ---------- */

  AJ = window.UmbralAjustes.crear({
    B,
    real,
    PANEL,
    $,
    esc,
    parse,
    yes,
    toast,
    focus,
    alcance: () => scope(),
    estado: () => st,
    leerEstado: () => { st = readState(); applyName(); },
    clima: () => (tiene('clima') ? parse(B.clima(), null) : null),
    cambiarPin: () => openPinChange(),
    abrirRemoto: () => abrirRemoto(),
    actualizar: () => startUpdate(),
    bloquear: () => {
      B.lock();   // encima de otra app, Android muestra el PIN de Umbral
      if (!PANEL) sync();
    },
    afkAhora: () => AFK.iniciar(B),
    alCerrar: () => ensureFocus(),
  });

  window.umbral = {
    sync,
    back,
    home,
    updateChecked,
    updateFailed(message) { toast(`No se pudo actualizar: ${message}`); },
    actualizandoSola() { toast('Hay una versión nueva de Umbral TV: instalándola…', 5000); },
    homeHelp() {
      toast('Esta tele no deja elegirlo aquí. Abre instalar.bat de nuevo en el PC y acepta desactivar el inicio antiguo.', 7000);
    },
    reloadApps() {
      appsLoaded = false;
      inputsLoaded = false;
      if (current === 'home') { loadApps(); loadInputs(); }
    },
    /** El control del celular tocó algo: cuenta como actividad. */
    actividad() { despertar(); },
    afk() { if (!AFK.activo()) AFK.iniciar(B); },
    climaCambio() { renderClima(); },
    continuarCambio() { if (current === 'home') renderHero(); },
    /** Configuración pedida desde el celular (o al volver a abrir el panel). */
    ajustes(pantalla) {
      despertar();
      st = readState();
      if (st.locked || (!PANEL && current !== 'home')) return;
      closeModal();
      cerrarRemoto();
      AJ.abrir(pantalla || '');
    },
    /** Lo que se escribe en el celular mientras está la contraseña del Wi-Fi en pantalla. */
    texto(v) { AJ.texto(v); },
    borrar(n) { AJ.borrar(n); },
    textoListo() { if (AJ.escribiendo()) AJ.conectar(); },
    ajustesAviso(texto) { AJ.aviso(texto); },
    ajustesRefrescar() { AJ.refrescar(); },
  };

  if (MODO_PROTECTOR) {
    $('#fondo').hidden = true;
    tick();
    setInterval(tick, 5000);
    AFK.iniciar(B, Q.get('escena'));
  } else if (PANEL) {
    document.documentElement.classList.add('modo-panel');
    $('#fondo').hidden = true;
    if (!real) document.body.style.background = `#000 url(${arteDeEjemplo()}) center / cover`;
    buildKeypad($('#modal-keypad'), modalKey);
    applyName();
    tick();
    setInterval(tick, 5000);
    if (st.locked) {
      if (tiene('cerrarPanel')) B.cerrarPanel();
    } else {
      AJ.abrir(tiene('panel') ? String(B.panel()) : '');
    }
  } else {
    buildKeypad($('#lock-keypad'), lockKey);
    buildKeypad($('#modal-keypad'), modalKey);
    setInterval(tick, 5000);
    setInterval(renderClima, 60000);
    setInterval(revisarAfk, 10000);
    sync();
    if (!real && Q.has('remoto')) abrirRemoto();
    if (!real && Q.has('ajustes')) AJ.abrir(Q.get('ajustes') || '');
  }

  /* ---------- datos simulados (solo fuera del TV) ---------- */

  function mockBridge() {
    const q = new URLSearchParams(location.search);
    const s = {
      name: 'Usuario', locked: !['menu', 'remoto', 'ajustes', 'panel'].some((k) => q.has(k)), pinLength: 4, pinDefault: true,
      service: !q.has('sin-servicio'), home: !q.has('sin-inicio'), afk: 5,
      version: '0.8.2', update: q.has('actualizacion') ? { name: '0.8.3', notes: '' } : null,
    };
    let pin = '1234';
    let token = 'k3J9xQ2mV8pL5tR1';
    const apps = [
      ['com.crunchyroll.crunchyroid', 'Crunchyroll'],
      ['com.google.android.videos', 'Google Play Películas'],
      ['com.android.vending', 'Google Play Store'],
      ['com.wbd.stream', 'Max'],
      ['com.mediatek.wwtv.mediaplayer', 'MMP'],
      ['com.netflix.ninja', 'Netflix'],
      ['com.mediatek.wwtv.tvcenter', 'TV'],
      ['com.google.android.youtube.tv', 'YouTube'],
      ['com.spotify.tv.android', 'Spotify'],
      ['com.disney.disneyplus', 'Disney+'],
    ].map(([pkg, label]) => ({ pkg, label, banner: true, tv: true }));
    const inputs = [
      { id: 'tv', label: 'TV' }, { id: 'hdmi1', label: 'HDMI 1' }, { id: 'hdmi2', label: 'HDMI 2' }, { id: 'pc', label: 'PC' },
    ];
    const hoy = new Date();
    const fecha = (n) => {
      const d = new Date(hoy.getFullYear(), hoy.getMonth(), hoy.getDate() + n);
      return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    };
    const codigo = Number(q.get('clima') || 0);
    const hora = hoy.getHours();
    const lluvioso = [51, 53, 55, 61, 63, 65, 80, 81, 82, 95].includes(codigo);
    const clima = {
      ciudad: 'Santiago',
      lluvia: lluvioso ? 'Lluvia hasta las 18:00 aprox.' : 'Sin lluvia en las próximas 12 horas',
      actual: { temp: 24.2, codigo, dia: q.has('noche') ? false : (q.has('dia') || (hora >= 7 && hora < 21)) },
      dias: [[codigo, 29, 13], [0, 31, 14], [2, 27, 12], [61, 19, 10], [3, 22, 11]]
        .map(([c, max, min], i) => ({ fecha: fecha(i), codigo: c, max, min })),
    };
    const fotos = [];

    // Configuración simulada: Wi-Fi, Bluetooth, volumen
    const red = { on: true, conectada: true, ssid: 'Casa_5G', nivel: 4, banda: '5 GHz' };
    const redes = [
      ['Casa_5G', 4, '5 GHz', 'wpa'], ['Depto 3B', 4, '5 GHz', 'wpa'], ['Casa_2.4G', 4, '2,4 GHz', 'wpa'],
      ['Fibra_4F21C9', 3, '2,4 GHz', 'wpa3'], ['Familia Rojas', 2, '5 GHz', 'wpa'], ['Invitados', 2, '2,4 GHz', 'abierta'],
      ['Oficina_ext', 1, '2,4 GHz', 'wpa'],
    ].map(([ssid, nivel, banda, seguridad]) => ({ ssid, nivel, banda, seguridad }));
    const bt = {
      on: true, buscando: false,
      emparejados: [
        { nombre: 'Control de voz', mac: '4C:21:D0:11:22:33', tipo: 'control', conectado: true },
        { nombre: 'Audífonos JBL Tune', mac: '00:1A:7D:44:55:66', tipo: 'audio', conectado: false },
        { nombre: 'Parlante living', mac: 'F4:4E:FD:77:88:99', tipo: 'audio', conectado: false },
      ],
      cerca: [],
    };
    const vol = { nivel: 32, max: 100, silencio: false, fijo: false };
    let anim = '0.5';
    const avisar = (ms) => setTimeout(() => window.umbral.ajustesRefrescar(), ms);
    const conAdb = !q.has('sin-adb');

    return {
      state: () => JSON.stringify(s),
      tryPin: (p) => { if (p === pin) { s.locked = false; return 0; } return -1; },
      checkPin: (p) => p === pin,
      changePin: (c, n) => {
        if (c !== pin || !/^\d{4,6}$/.test(n)) return false;
        pin = n; s.pinLength = n.length; s.pinDefault = false;
        return true;
      },
      lock: () => { s.locked = true; },
      apps: () => JSON.stringify(apps),
      inputs: () => JSON.stringify(inputs),
      launch: (pkg) => { toast('Abriendo ' + (apps.find((a) => a.pkg === pkg) || {}).label); return true; },
      openInput: () => true,
      openSettings: () => toast('Abriría los ajustes del TV'),
      openNetwork: () => toast('Abriría los ajustes de red'),
      openSearch: () => { toast('Abriría la búsqueda'); return true; },
      openAccessibility: () => toast('Abriría Accesibilidad'),
      fixHome: () => window.umbral.homeHelp(),
      checkUpdate: () => { setTimeout(() => window.umbral.updateChecked(), 600); },
      installUpdate: () => (s.update ? 'ok' : 'nada'),
      editName: () => {
        const n = prompt('Tu nombre', s.name);
        if (n && n.trim()) { s.name = n.trim().slice(0, 24); sync(); }
      },
      clima: () => (q.has('sin-clima') ? 'null' : JSON.stringify(clima)),
      fondos: () => JSON.stringify(fotos),
      continuar: () => {
        if (q.has('sin-continuar')) return 'null';
        if (q.get('continuar') === 'app') return JSON.stringify({ fuente: 'app', pkg: 'com.netflix.ninja', app: 'Netflix', titulo: 'Netflix', subtitulo: '' });
        return JSON.stringify({
          fuente: 'sesion', pkg: 'com.crunchyroll.crunchyroid', app: 'Crunchyroll',
          titulo: 'Serie de ejemplo', subtitulo: 'T2: Ep. 12', arte: arteDeEjemplo(),
        });
      },
      reanudar: () => { toast('Volvería a lo que estabas viendo'); return true; },
      remoto: () => JSON.stringify({
        url: `http://192.168.1.45:8642/#t=${token}`,
        fija: q.has('sin-fija') ? undefined : 'http://umbral-7f3a.local:8642',
        otras: q.has('otras') ? ['http://192.168.49.1:8642'] : [],
        conectados: q.has('conectado') ? 1 : 0,
        avanzado: q.get('avanzado') || 'sin-vincular',
        adb: q.get('adb') || 'apagado',
      }),
      nuevoToken: () => { token = Math.random().toString(36).slice(2, 18); },
      ajustes: () => JSON.stringify({
        wifi: {
          disponible: true, permiso: !q.has('sin-permiso'), ubicacion: true, red: red.on && red.conectada ? 'wifi' : '',
          ip: red.on && red.conectada ? '192.168.1.34' : '', on: red.on, conectada: red.on && red.conectada,
          ssid: red.ssid, nivel: red.nivel, banda: red.banda,
        },
        bt: {
          disponible: true, permiso: true, permisoBuscar: true, on: bt.on, buscando: bt.buscando,
          emparejados: bt.on ? bt.emparejados : [], conectados: bt.on ? bt.emparejados.filter((d) => d.conectado).length : 0,
          cerca: bt.on ? bt.cerca : [],
        },
        volumen: vol,
        almacenamiento: { libre: 5.8e9, total: 16e9 },
        animaciones: anim,
        depuracion: conAdb,
        conectar: conAdb ? 'depuracion' : 'android',
        android: '11', sdk: 30, modelo: 'Caixun C55', afk: s.afk,
      }),
      wifiRedes: () => JSON.stringify(red.on && !q.has('sin-permiso')
        ? redes.map((r) => Object.assign({}, r, { conectada: red.conectada && r.ssid === red.ssid })) : []),
      wifiBuscar: () => (red.on ? 'ok' : 'apagado'),
      wifiConectar: (ssid, seguridad, clave) => {
        if (!conAdb) return 'android';
        red.conectada = false;
        setTimeout(() => {
          if (clave === 'malamala') {
            window.umbral.ajustesAviso(`La tele no pudo conectarse a ${ssid}. Revisa la contraseña.`);
            red.ssid = 'Casa_5G';
          } else {
            const r = redes.find((x) => x.ssid === ssid) || {};
            Object.assign(red, { ssid, nivel: r.nivel || 3, banda: r.banda || '' });
          }
          red.conectada = true;
          window.umbral.ajustesRefrescar();
        }, 2200);
        return 'esperando';
      },
      wifiEncender: (on) => { red.on = on; avisar(400); return conAdb ? 'esperando' : 'android'; },
      btBuscar: (on) => {
        bt.buscando = on;
        if (on) {
          bt.cerca = [];
          setTimeout(() => { bt.cerca.push({ nombre: 'Galaxy A54', mac: '9C:5C:F9:01:02:03', tipo: 'celular' }); window.umbral.ajustesRefrescar(); }, 900);
          setTimeout(() => { bt.cerca.push({ nombre: 'Teclado K380', mac: 'C8:3F:26:04:05:06', tipo: 'teclado' }); window.umbral.ajustesRefrescar(); }, 1800);
          setTimeout(() => { bt.buscando = false; window.umbral.ajustesRefrescar(); }, 5000);
        }
        return 'ok';
      },
      btVincular: (mac) => {
        const d = bt.cerca.find((x) => x.mac === mac);
        if (!d) return false;
        setTimeout(() => {
          bt.cerca = bt.cerca.filter((x) => x.mac !== mac);
          bt.emparejados.push(Object.assign({}, d, { conectado: true }));
          window.umbral.ajustesRefrescar();
        }, 2500);
        return true;
      },
      btOlvidar: (mac) => { bt.emparejados = bt.emparejados.filter((x) => x.mac !== mac); return 'ok'; },
      btEncender: (on) => { bt.on = on; avisar(400); return conAdb ? 'esperando' : 'dialogo'; },
      volumen: (cambio) => {
        if (cambio === 1) vol.nivel = Math.min(vol.max, vol.nivel + 2);
        else if (cambio === -1) vol.nivel = Math.max(0, vol.nivel - 2);
        else if (cambio === 2) vol.silencio = !vol.silencio;
        if (cambio === 1 || cambio === -1) vol.silencio = false;
        return JSON.stringify(vol);
      },
      animaciones: (v) => { if (!conAdb) return false; anim = v; return true; },
      setAfk: (m) => { s.afk = m; },
      ajusteAndroid: (cual) => { toast(`Abriría los ajustes de Android (${cual})`); return true; },
      desinstalar: () => { toast('Android preguntaría si desinstalar la app'); return true; },
      reiniciar: () => conAdb,
      pedirPermisos: () => 'dialogo',
      activarUbicacion: () => 'depuracion',
      cerrarPanel: () => { toast('Volvería a lo que estabas viendo'); },
      panel: () => q.get('panel') || '',
      tecladoActivo: () => {},
    };
  }

  /** Imagen de ejemplo dibujada aquí mismo (para ver la tarjeta "Continuar viendo" sin la tele). */
  function arteDeEjemplo() {
    const c = document.createElement('canvas');
    c.width = 960;
    c.height = 540;
    const g = c.getContext('2d');
    const f = g.createLinearGradient(0, 0, 960, 540);
    f.addColorStop(0, '#3b2a5e');
    f.addColorStop(0.5, '#a1466b');
    f.addColorStop(1, '#f39a4c');
    g.fillStyle = f;
    g.fillRect(0, 0, 960, 540);
    g.fillStyle = 'rgba(255, 236, 200, .9)';
    g.beginPath();
    g.arc(640, 210, 90, 0, Math.PI * 2);
    g.fill();
    const capas = [['#5b2d5f', 330, 0.004], ['#3e2149', 380, 0.006], ['#241533', 440, 0.009]];
    capas.forEach(([color, base, fr]) => {
      g.fillStyle = color;
      g.beginPath();
      g.moveTo(0, 540);
      for (let x = 0; x <= 960; x += 8) g.lineTo(x, base + Math.sin(x * fr + base) * 40 + Math.sin(x * fr * 2.7) * 18);
      g.lineTo(960, 540);
      g.fill();
    });
    return c.toDataURL('image/jpeg', 0.9);
  }
})();
