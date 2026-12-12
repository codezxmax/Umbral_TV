/*
 * Umbral — lógica de la interfaz.
 * En el TV corre dentro del WebView de la app y habla con Android por window.Umbral.
 * Abierto en un navegador normal usa datos simulados (para ver y ajustar el diseño).
 *   ?menu          parte en el menú (sesión iniciada)
 *   ?sin-servicio  simula que falta activar el servicio
 */
(() => {
  'use strict';

  const real = typeof window.Umbral !== 'undefined';
  const B = real ? window.Umbral : mockBridge();

  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));
  const parse = (t, d) => { try { return JSON.parse(t); } catch (e) { return d; } };
  const yes = (v) => v === true || v === 'true';
  const esc = (s) => String(s).replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

  const ICON = {
    del: '<path d="M9 6h11v12H9l-6-6z"/><path d="M12.5 9.5l5 5M17.5 9.5l-5 5"/>',
    ok: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    settings: '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>',
    key: '<circle cx="8" cy="15" r="4"/><path d="M11 12l8-8M16 7l2 2M14 9l2 2"/>',
    user: '<circle cx="12" cy="8" r="4"/><path d="M4.5 20c1.4-3.6 4.3-5.5 7.5-5.5s6.1 1.9 7.5 5.5"/>',
    lock: '<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>',
    input: '<path d="M3.5 8.5h17v4l-2.5 3h-12l-2.5-3z"/><path d="M8 11.5h8"/>',
    update: '<path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3"/><path d="M19.5 4.5v4h-4"/>',
  };
  const svg = (name) => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true">${ICON[name]}</svg>`;

  let st = readState();
  let current = null;        // 'lock' | 'home'
  let entry = '';            // PIN que se está escribiendo
  let appsLoaded = false;
  let inputsLoaded = false;
  let modal = null;          // { step: 'cur'|'new'|'rep', buf, cur, next }
  let toastTimer = 0;

  function readState() {
    return Object.assign(
      { name: '', locked: true, pinLength: 4, pinDefault: false, service: true, version: '', update: null },
      parse(B.state(), {})
    );
  }

  /* ---------- reloj y nombre ---------- */

  const fmtTime = new Intl.DateTimeFormat('es-CL', { hour: '2-digit', minute: '2-digit', hour12: false });
  const fmtDate = new Intl.DateTimeFormat('es-CL', { weekday: 'long', day: 'numeric', month: 'long' });

  function tick() {
    const d = new Date();
    const time = fmtTime.format(d);
    const day = fmtDate.format(d);
    const date = day.charAt(0).toUpperCase() + day.slice(1);
    $$('[data-clock]').forEach((e) => { if (e.textContent !== time) e.textContent = time; });
    $$('[data-date]').forEach((e) => { if (e.textContent !== date) e.textContent = date; });
  }

  function applyName() {
    const name = (st.name || '').trim();
    $$('[data-name]').forEach((e) => { e.textContent = name; });
    $$('[data-initial]').forEach((e) => { e.textContent = (name.charAt(0) || '·').toUpperCase(); });
    $$('[data-version]').forEach((e) => { e.textContent = st.version ? `Umbral ${st.version}` : ''; });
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
    msg.textContent = text;
    msg.classList.add('err');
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
    m.classList.remove('err');
    m.textContent = st.pinDefault ? 'PIN inicial: 1234' : '';
  }

  /* ---------- menú ---------- */

  const SWATCH = ['#34465a', '#4a3a52', '#3b5046', '#57442f', '#33505b', '#533a3a', '#42465a', '#4a4e35'];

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
    appsLoaded = true;
    if (keep) {
      const again = grid.querySelector(`[data-pkg="${CSS.escape(keep)}"]`);
      if (again) focus(again);
    }
    ensureFocus();
  }

  function tile(icon, text, onClick) {
    const b = document.createElement('button');
    b.className = 'tile f';
    b.tabIndex = -1;
    b.innerHTML = svg(icon) + '<span></span>';
    b.querySelector('span').textContent = text;
    b.addEventListener('click', onClick);
    return b;
  }

  function loadInputs() {
    const list = parse(B.inputs(), []);
    const grid = $('#inputs');
    grid.innerHTML = '';
    list.forEach((i) => grid.appendChild(tile('input', i.label, () => {
      if (!yes(B.openInput(i.id))) toast(`No se pudo abrir ${i.label}`);
    })));
    $('#row-inputs').hidden = !list.length;
    inputsLoaded = true;
  }

  function renderSystem() {
    const grid = $('#system');
    if (grid.childElementCount) return;
    grid.appendChild(tile('settings', 'Ajustes del TV', () => B.openSettings()));
    grid.appendChild(tile('key', 'Cambiar PIN', openPinChange));
    grid.appendChild(tile('user', 'Tu nombre', () => B.editName()));
    grid.appendChild(tile('lock', 'Bloquear', () => { B.lock(); sync(); }));
    grid.appendChild(tile('update', 'Actualizar', () => {
      if (st.update) { startUpdate(); return; }
      toast('Buscando una versión nueva…');
      B.checkUpdate();
    }));
  }

  /* ---------- actualizaciones ---------- */

  function startUpdate() {
    const r = String(B.installUpdate());
    if (r === 'ok') toast('Descargando la actualización…');
    else if (r === 'permiso') toast('Autoriza a Umbral para instalar apps y vuelve a intentarlo');
    else if (r === 'ocupado') toast('La actualización ya se está descargando');
    else toast('Ya tienes la versión más nueva');
  }

  function updateChecked() {
    sync();
    if (st.update) toast(`Hay una versión nueva: ${st.update.name}`);
    else toast(st.version ? `Ya tienes la versión más nueva (${st.version})` : 'Ya tienes la versión más nueva');
  }

  function notice(html, action, fn) {
    const d = document.createElement('div');
    d.className = 'notice';
    const s = document.createElement('span');
    s.innerHTML = html;
    const b = document.createElement('button');
    b.className = 'btn f';
    b.tabIndex = -1;
    b.textContent = action;
    b.addEventListener('click', fn);
    d.appendChild(s);
    d.appendChild(b);
    return d;
  }

  function renderNotices() {
    const box = $('#notices');
    const sig = `${st.pinDefault}|${st.service}|${st.home}|${st.update ? st.update.name : ''}`;
    if (box.dataset.sig === sig) return;
    box.dataset.sig = sig;
    box.innerHTML = '';
    if (st.update) {
      box.appendChild(notice(`Hay una versión nueva de Umbral: <b>${esc(st.update.name)}</b>.`,
        'Actualizar', startUpdate));
    }
    if (!st.service) {
      box.appendChild(notice('Para que Umbral aparezca al prender el TV, actívalo en <b>Accesibilidad</b>.',
        'Activar', () => B.openAccessibility()));
    }
    if (st.home === false) {
      box.appendChild(notice('Umbral no es el <b>inicio predeterminado</b>: al salir de una app puede aparecer el inicio antiguo.',
        'Arreglar', () => B.fixHome()));
    }
    if (st.pinDefault) {
      box.appendChild(notice('Tu PIN todavía es <b>1234</b>.', 'Cambiar PIN', openPinChange));
    }
    ensureFocus();
  }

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
    m.textContent = '';
    m.classList.remove('err');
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
        renderNotices();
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
    $('#lock').hidden = name !== 'lock';
    $('#home').hidden = name !== 'home';
    if (name === 'lock') {
      entry = '';
      renderLockDots();
      lockMessage();
      focus($('#lock-keypad [data-key="5"]'));
    } else {
      renderNotices();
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
    if (st.locked) {
      if (current !== 'lock') show('lock');
    } else if (current !== 'home') {
      show('home');
    } else {
      renderNotices();
    }
  }

  function goTop() {
    $('#home-scroll').scrollTop = 0;
    focus($('#apps .f') || focusables()[0]);
  }

  /* ---------- navegación con el control ---------- */

  function scope() {
    if (modal) return $('#modal');
    return current === 'lock' ? $('#lock') : $('#home');
  }

  function focusables() {
    return $$('.f', scope()).filter((el) => el.offsetParent !== null);
  }

  function defaultFocus() {
    if (modal) return $('#modal-keypad [data-key="5"]');
    if (current === 'lock') return $('#lock-keypad [data-key="5"]');
    return $('#apps .f') || focusables()[0];
  }

  function ensureFocus() {
    const a = document.activeElement;
    if (a && a.classList && a.classList.contains('f') && scope().contains(a) && a.offsetParent !== null) return;
    focus(defaultFocus());
  }

  function focus(el) {
    if (!el) return;
    el.focus({ preventScroll: true });
    reveal(el);
  }

  function reveal(el) {
    const sc = $('#home-scroll');
    if (!sc.contains(el)) return;
    const s = sc.getBoundingClientRect();
    const r = el.getBoundingClientRect();
    const row = el.closest('.row');
    let top = r.top;
    if (row) {
      const rr = row.getBoundingClientRect();
      if (r.top - rr.top < r.height * 1.6) top = rr.top;   // primera fila: que se vea el título
    }
    const pad = s.height * 0.12;
    let y = null;
    if (row && row === sc.querySelector('.row') && top === row.getBoundingClientRect().top) y = 0;
    else if (top < s.top + pad) y = sc.scrollTop + (top - s.top - pad);
    else if (r.bottom > s.bottom - pad) y = sc.scrollTop + (r.bottom - s.bottom + pad);
    if (y !== null) sc.scrollTo({ top: Math.max(0, y), behavior: 'smooth' });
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
    else if (current === 'lock') lockKey(d);
  }

  function back() {
    if (modal) {
      if (modal.buf) modalKey('del');
      else closeModal();
      return;
    }
    if (current === 'lock') { lockKey('del'); return; }
    if (document.activeElement !== $('#apps .f')) goTop();
  }

  function home() {
    if (current !== 'home') return;
    closeModal();
    goTop();
  }

  const ARROWS = { ArrowLeft: 'left', ArrowUp: 'up', ArrowRight: 'right', ArrowDown: 'down' };
  const ARROW_CODES = { 37: 'left', 38: 'up', 39: 'right', 40: 'down' };

  document.addEventListener('keydown', (e) => {
    const dir = ARROWS[e.key] || ARROW_CODES[e.keyCode];
    if (dir) { e.preventDefault(); move(dir); return; }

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

  /* ---------- aviso breve ---------- */

  function toast(text, ms = 2600) {
    const t = $('#toast');
    t.textContent = text;
    t.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { t.hidden = true; }, ms);
  }

  /* ---------- arranque ---------- */

  window.umbral = {
    sync,
    back,
    home,
    updateChecked,
    updateFailed(message) { toast(`No se pudo actualizar: ${message}`); },
    homeHelp() {
      toast('Esta tele no deja elegirlo aquí. Abre instalar.bat de nuevo en el PC y acepta desactivar el inicio antiguo.', 7000);
    },
    reloadApps() {
      appsLoaded = false;
      inputsLoaded = false;
      if (current === 'home') { loadApps(); loadInputs(); }
    },
  };

  buildKeypad($('#lock-keypad'), lockKey);
  buildKeypad($('#modal-keypad'), modalKey);
  setInterval(tick, 5000);
  sync();

  /* ---------- datos simulados (solo fuera del TV) ---------- */

  function mockBridge() {
    const q = new URLSearchParams(location.search);
    const s = {
      name: 'Usuario', locked: !q.has('menu'), pinLength: 4, pinDefault: true, service: !q.has('sin-servicio'),
      home: !q.has('sin-inicio'),
      version: '0.2.1', update: q.has('actualizacion') ? { name: '0.3.0', notes: '' } : null,
    };
    let pin = '1234';
    const apps = [
      ['com.mediatek.wwtv.tvcenter', 'TV'],
      ['com.mediatek.wwtv.mediaplayer', 'MMP'],
      ['com.google.android.youtube.tv', 'YouTube'],
      ['com.google.android.videos', 'Google Play Películas'],
      ['com.crunchyroll.crunchyroid', 'Crunchyroll'],
      ['com.wbd.stream', 'Max'],
      ['com.netflix.ninja', 'Netflix'],
      ['com.android.vending', 'Google Play Store'],
    ].map(([pkg, label]) => ({ pkg, label, banner: true, tv: true }))
      .sort((a, b) => a.label.localeCompare(b.label, 'es'));
    const inputs = [
      { id: 'hdmi1', label: 'HDMI 1' }, { id: 'hdmi2', label: 'HDMI 2' },
      { id: 'hdmi3', label: 'HDMI 3' }, { id: 'av', label: 'AV' },
    ];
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
      openAccessibility: () => toast('Abriría Accesibilidad'),
      fixHome: () => window.umbral.homeHelp(),
      checkUpdate: () => { setTimeout(() => window.umbral.updateChecked(), 600); },
      installUpdate: () => (s.update ? 'ok' : 'nada'),
      editName: () => {
        const n = prompt('Tu nombre', s.name);
        if (n && n.trim()) { s.name = n.trim().slice(0, 24); sync(); }
      },
    };
  }
})();
