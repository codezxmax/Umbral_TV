/*
 * Umbral TV — modo AFK.
 * Escenas que se turnan: paisajes (fotos de Wikimedia Commons guardadas en la tele o, si no hay,
 * paisajes dibujados aquí según la hora y el clima), el clima con su pronóstico y frases.
 * Lo usan el menú (tras un rato sin tocar el control) y el protector de pantalla de Android.
 */
window.UmbralAfk = (() => {
  'use strict';

  const $ = (s) => document.querySelector(s);
  const parse = (t, d) => { try { return JSON.parse(t); } catch (e) { return d; } };
  const esc = (s) => String(s).replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

  /* ---------- clima: textos e íconos (códigos WMO que entrega Open-Meteo) ---------- */

  function tipo(codigo) {
    const c = Number(codigo);
    if (c === 0) return 'despejado';
    if (c === 1 || c === 2) return 'parcial';
    if (c === 3) return 'nublado';
    if (c === 45 || c === 48) return 'niebla';
    if (c >= 51 && c <= 57) return 'llovizna';
    if ((c >= 61 && c <= 67) || (c >= 80 && c <= 82)) return 'lluvia';
    if ((c >= 71 && c <= 77) || c === 85 || c === 86) return 'nieve';
    if (c >= 95) return 'tormenta';
    return 'nublado';
  }

  const TEXTOS = {
    0: 'Despejado', 1: 'Casi despejado', 2: 'Parcialmente nublado', 3: 'Nublado',
    45: 'Niebla', 48: 'Niebla',
    51: 'Llovizna débil', 53: 'Llovizna', 55: 'Llovizna intensa', 56: 'Llovizna helada', 57: 'Llovizna helada',
    61: 'Lluvia débil', 63: 'Lluvia', 65: 'Lluvia intensa', 66: 'Lluvia helada', 67: 'Lluvia helada',
    71: 'Nieve débil', 73: 'Nieve', 75: 'Nieve intensa', 77: 'Granizo fino',
    80: 'Chubascos', 81: 'Chubascos', 82: 'Chubascos fuertes', 85: 'Chubascos de nieve', 86: 'Chubascos de nieve',
    95: 'Tormenta', 96: 'Tormenta con granizo', 99: 'Tormenta con granizo',
  };
  const texto = (c) => TEXTOS[Number(c)] || 'Nublado';

  const NUBE = 'M6.5 17h11a3.5 3.5 0 0 0 .5-6.96 5.5 5.5 0 0 0-10.6-1.1A4 4 0 0 0 6.5 17z';
  const NUBE_ALTA = '<path d="M6.5 14h11a3.5 3.5 0 0 0 .5-6.96 5.5 5.5 0 0 0-10.6-1.1A4 4 0 0 0 6.5 14z"/>';
  const NUBE_CHICA = '<path d="M9.8 19.5h7.7a3.1 3.1 0 0 0 .4-6.17 4.6 4.6 0 0 0-8.8-.95 3.6 3.6 0 0 0 .7 7.12z"/>';
  const DIBUJOS = {
    sol: '<circle cx="12" cy="12" r="4.2"/><path d="M12 2.6v2.1M12 19.3v2.1M2.6 12h2.1M19.3 12h2.1M5.4 5.4l1.5 1.5M17.1 17.1l1.5 1.5M5.4 18.6l1.5-1.5M17.1 6.9l1.5-1.5"/>',
    luna: '<path d="M19.6 14.6A8.2 8.2 0 0 1 9.4 4.4a8.2 8.2 0 1 0 10.2 10.2z"/>',
    nube: `<path d="${NUBE}"/>`,
    'parcial-dia': '<circle cx="8.3" cy="8.3" r="2.9"/><path d="M8.3 2.6v1.3M2.6 8.3h1.3M4.3 4.3l.9.9M12.3 4.3l-.9.9M4.3 12.3l.9-.9"/>' + NUBE_CHICA,
    'parcial-noche': '<path d="M12.4 9.8A5.4 5.4 0 0 1 6.2 3.6a5.4 5.4 0 1 0 6.2 6.2z"/>' + NUBE_CHICA,
    lluvia: NUBE_ALTA + '<path d="M8.6 17l-1.3 3.4M12.6 17l-1.3 3.4M16.6 17l-1.3 3.4"/>',
    llovizna: NUBE_ALTA + '<path d="M8.5 17.6v.4M12.5 17.6v.4M16.5 17.6v.4M10.5 20.4v.4M14.5 20.4v.4"/>',
    tormenta: NUBE_ALTA + '<path d="M12.8 15.2l-2.4 3.6h3.2l-2.4 3.6"/>',
    nieve: NUBE_ALTA + '<path d="M8.5 17.8h.01M12 17.8h.01M15.5 17.8h.01M10.2 20.6h.01M13.8 20.6h.01"/>',
    niebla: '<path d="M4 8.5h12M7.5 12h12.5M4 15.5h11M8 19h10"/>',
    paraguas: '<path d="M3 12a9 9 0 0 1 18 0z"/><path d="M12 12v6.5a2 2 0 0 1-4 0"/><path d="M12 3v.5"/>',
    seco: '<circle cx="12" cy="12" r="4.2"/><path d="M12 2.6v2.1M12 19.3v2.1M2.6 12h2.1M19.3 12h2.1"/>',
  };
  const dibujo = (d) => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true">${DIBUJOS[d]}</svg>`;

  function icono(codigo, dia = true) {
    const t = tipo(codigo);
    let d = t;
    if (t === 'despejado') d = dia ? 'sol' : 'luna';
    else if (t === 'parcial') d = dia ? 'parcial-dia' : 'parcial-noche';
    else if (t === 'nublado') d = 'nube';
    return `<svg class="i" viewBox="0 0 24 24" aria-hidden="true">${DIBUJOS[d]}</svg>`;
  }

  const grados = (v) => `${Math.round(Number(v))}°`;

  /* ---------- frases ---------- */

  const FRASES = [
    'Un paso pequeño sigue siendo un paso hacia adelante.',
    'Hoy también cuenta, aunque avances poco.',
    'Descansar también es parte del camino.',
    'No tienes que poder con todo hoy. Solo con lo siguiente.',
    'La constancia le gana al apuro.',
    'Lo difícil de hoy es la costumbre de mañana.',
    'Haz una cosa a la vez y hazla bien.',
    'Tu ritmo es válido. No es una carrera contra nadie.',
    'Cada error enseña algo que el acierto no.',
    'Respira. Ordena. Sigue.',
    'Las buenas ideas aparecen cuando te das un respiro.',
    'Mejor hecho que perfecto.',
    'La calma también es una forma de avanzar.',
    'Celebra lo que lograste antes de pensar en lo que falta.',
    'Una mañana nueva es una página en blanco.',
    'El cansancio pasa; lo aprendido se queda.',
    'Ser amable no cuesta nada y cambia mucho.',
    'Cuida tu energía: es lo más valioso que tienes.',
    'Si no sale hoy, mañana lo intentas distinto.',
    'Nadie llega lejos sin detenerse a tomar aire.',
    'Lo simple bien hecho rara vez falla.',
    'Pregúntate qué es lo más importante ahora y empieza por ahí.',
    'Hay días para correr y días para caminar. Los dos sirven.',
    'Tu mejor versión se construye de a poco.',
    'Agradecer lo de hoy hace más liviano lo de mañana.',
    'Las metas grandes se cumplen en pasos chicos.',
    'Duda menos, prueba más.',
    'Un buen día empieza con una buena decisión.',
    'Lo que siembras con paciencia florece a su tiempo.',
    'Estar presente también es un logro.',
    'Aprende algo nuevo cada semana, aunque sea pequeño.',
    'Que el miedo te acompañe, pero que no maneje.',
    'Termina el día con algo que te haga sonreír.',
    'Hoy es buen día para ser un poco mejor que ayer.',
    'Un café, una pausa y de vuelta a lo tuyo.',
    'Ordenar un cajón también ordena la cabeza.',
    'Lo que aprendes nadie te lo puede quitar.',
    'Las cosas buenas también se toman su tiempo.',
  ];

  /* ---------- paisajes dibujados (para cuando no hay fotos) ---------- */

  function azar(semilla) {
    let s = (semilla >>> 0) || 1;
    return () => {
      s ^= s << 13; s >>>= 0;
      s ^= s >>> 17;
      s ^= s << 5; s >>>= 0;
      return s / 4294967296;
    };
  }

  function mezcla(a, b, t) {
    const x = parseInt(a.slice(1), 16);
    const y = parseInt(b.slice(1), 16);
    const c = (sh) => Math.round(((x >> sh) & 255) * (1 - t) + ((y >> sh) & 255) * t);
    return '#' + ((1 << 24) | (c(16) << 16) | (c(8) << 8) | c(0)).toString(16).slice(1);
  }

  const PALETAS = {
    amanecer: { cielo: ['#25357f', '#b9679c', '#ffb48c'], lejos: '#7a6aa6', cerca: '#1b1638', astro: '#ffe0b8' },
    dia: { cielo: ['#1b5bc0', '#5fa6ea', '#c4e6ff'], lejos: '#86aacb', cerca: '#1b3350', astro: '#fff6cf' },
    atardecer: { cielo: ['#231f63', '#ae4d7b', '#ffa060'], lejos: '#7d5285', cerca: '#1a1130', astro: '#ffd08c' },
    noche: { cielo: ['#040822', '#0d184a', '#283977'], lejos: '#27336e', cerca: '#060a1d', astro: '#eef1ff' },
  };

  function periodo(dia) {
    const h = new Date().getHours();
    if (dia === false) return 'noche';
    if (h >= 5 && h < 8) return 'amanecer';
    if (h >= 18 && h < 21) return 'atardecer';
    if (h >= 21 || h < 5) return dia === true ? 'atardecer' : 'noche';
    return 'dia';
  }

  function paleta(per, t) {
    const p = PALETAS[per];
    const gris = per === 'noche' ? '#161c2c' : '#6d7a8e';
    let f = 0;
    if (t === 'nublado' || t === 'niebla') f = .55;
    else if (t === 'llovizna' || t === 'nieve') f = .5;
    else if (t === 'lluvia') f = .62;
    else if (t === 'tormenta') f = .72;
    else if (t === 'parcial') f = .12;
    const m = (c) => mezcla(c, gris, f);
    return {
      cielo: p.cielo.map(m),
      lejos: t === 'nieve' ? mezcla(m(p.lejos), '#e8eef7', .45) : m(p.lejos),
      cerca: m(p.cerca),
      astro: p.astro,
      soleado: f < .3,
    };
  }

  /**
   * Devuelve el SVG de un paisaje de montañas. "apartado" mueve el sol o la luna para no tapar el texto:
   * 'lado' a una esquina de arriba, 'arriba' al centro de arriba.
   */
  function paisaje(semilla, per, t, apartado) {
    const r = azar(semilla);
    const W = 1920;
    const H = 1080;
    const p = paleta(per, t);
    let s = `<svg class="kb" viewBox="0 0 ${W} ${H}" preserveAspectRatio="xMidYMid slice" xmlns="http://www.w3.org/2000/svg"><defs>`;
    s += `<linearGradient id="cielo${semilla}" x1="0" y1="0" x2="0" y2="1">` +
      `<stop offset="0" stop-color="${p.cielo[0]}"/><stop offset=".55" stop-color="${p.cielo[1]}"/>` +
      `<stop offset="1" stop-color="${p.cielo[2]}"/></linearGradient>`;
    s += `<radialGradient id="halo${semilla}"><stop offset="0" stop-color="${p.astro}" stop-opacity=".55"/>` +
      `<stop offset="1" stop-color="${p.astro}" stop-opacity="0"/></radialGradient>`;
    const capas = 5;
    for (let i = 0; i < capas; i++) {
      const c = mezcla(p.lejos, p.cerca, i / (capas - 1));
      s += `<linearGradient id="m${semilla}-${i}" x1="0" y1="0" x2="0" y2="1">` +
        `<stop offset="0" stop-color="${c}"/><stop offset="1" stop-color="${mezcla(c, '#000000', .25)}"/></linearGradient>`;
    }
    s += '</defs>';
    s += `<rect width="${W}" height="${H}" fill="url(#cielo${semilla})"/>`;

    if (per === 'noche' && p.soleado) {
      for (let i = 0; i < 160; i++) {
        const o = (.25 + r() * .7).toFixed(2);
        s += `<circle cx="${(r() * W).toFixed(0)}" cy="${(r() * H * .55).toFixed(0)}" r="${(.6 + r() * 1.5).toFixed(1)}" fill="#fff" opacity="${o}"/>`;
      }
    }
    if (p.soleado || t === 'parcial') {
      const lado = r();
      const alto = r();
      let ax = W * (.22 + lado * .56);
      let ay = H * (per === 'dia' ? .2 + alto * .1 : .3 + alto * .08);
      if (apartado === 'lado') {
        ax = W * (lado < .5 ? .07 + lado * .14 : .79 + (lado - .5) * .14);
        ay = H * (.13 + alto * .06);
      } else if (apartado === 'arriba') {
        ax = W * (.45 + lado * .1);
        ay = H * .085;
      }
      const ar = per === 'noche' ? 46 : 64;
      s += `<circle cx="${ax}" cy="${ay}" r="${ar * 5}" fill="url(#halo${semilla})"/>`;
      s += `<circle cx="${ax}" cy="${ay}" r="${ar}" fill="${p.astro}" opacity="${per === 'noche' ? .95 : .9}"/>`;
    }

    for (let i = 0; i < capas; i++) {
      const base = H * (.5 + i * .085);
      const alto = H * (.17 - i * .022);
      const ondas = [0, 1, 2].map(() => ({ f: .0015 + r() * .006, a: .4 + r() * .6, d: r() * Math.PI * 2 }));
      const total = ondas.reduce((x, o) => x + o.a, 0);
      let d = `M0 ${H}`;
      for (let x = 0; x <= W; x += 24) {
        let v = 0;
        for (const o of ondas) v += o.a * Math.sin(x * o.f + o.d);
        v = v / total;
        const y = base - alto * (.5 + .5 * v) - r() * 6;
        d += ` L${x} ${y.toFixed(1)}`;
      }
      d += ` L${W} ${H} Z`;
      s += `<path d="${d}" fill="url(#m${semilla}-${i})"/>`;
      if (t === 'niebla' || i === 0) {
        s += `<rect y="${(base - alto * .4).toFixed(0)}" width="${W}" height="${(H - base + alto).toFixed(0)}" ` +
          `fill="${p.cielo[2]}" opacity="${t === 'niebla' ? .22 : .08}"/>`;
      }
    }
    return s + '</svg>';
  }

  /** Nubes suaves en su propia capa, para moverlas sin redibujar el paisaje. */
  function nubes(semilla, t, per) {
    const r = azar(semilla * 7 + 3);
    const cuantas = { parcial: 6, nublado: 12, llovizna: 11, lluvia: 13, tormenta: 14, nieve: 10, niebla: 6 }[t] || 0;
    if (!cuantas) return '';
    const color = per === 'noche' ? '#9aa6c8' : (t === 'parcial' ? '#ffffff' : '#dfe5ee');
    const op = t === 'parcial' ? .55 : .5;
    let s = '<svg class="nubes" viewBox="0 0 2100 1080" preserveAspectRatio="xMidYMid slice" xmlns="http://www.w3.org/2000/svg"><defs>' +
      `<radialGradient id="nb${semilla}"><stop offset="0" stop-color="${color}" stop-opacity="${op}"/>` +
      `<stop offset="1" stop-color="${color}" stop-opacity="0"/></radialGradient></defs>`;
    for (let i = 0; i < cuantas; i++) {
      const cx = r() * 2100;
      const cy = 60 + r() * 360;
      const rx = 220 + r() * 320;
      s += `<ellipse cx="${cx.toFixed(0)}" cy="${cy.toFixed(0)}" rx="${rx.toFixed(0)}" ry="${(rx * (.28 + r() * .16)).toFixed(0)}" fill="url(#nb${semilla})"/>`;
    }
    return s + '</svg>';
  }

  /** Lluvia, llovizna o nieve dibujadas en un canvas a ~30 cuadros por segundo. */
  function particulas(canvas, t) {
    const ctx = canvas.getContext('2d');
    const w = canvas.width = Math.max(1, canvas.clientWidth);
    const h = canvas.height = Math.max(1, canvas.clientHeight);
    const nieve = t === 'nieve';
    const fina = t === 'llovizna';
    const n = nieve ? 120 : fina ? 90 : t === 'tormenta' ? 200 : 170;
    const ps = [];
    for (let i = 0; i < n; i++) {
      ps.push({
        x: Math.random() * w,
        y: Math.random() * h,
        v: nieve ? .5 + Math.random() * 1.1 : (fina ? 5 : 10) + Math.random() * 6,
        l: nieve ? 1 + Math.random() * 2.2 : (fina ? 5 : 10) + Math.random() * 12,
        f: Math.random() * Math.PI * 2,
      });
    }
    let vivo = true;
    let antes = 0;
    function cuadro(tiempo) {
      if (!vivo) return;
      requestAnimationFrame(cuadro);
      if (tiempo - antes < 32) return;
      const k = antes ? Math.min(3, (tiempo - antes) / 16.7) : 1;
      antes = tiempo;
      ctx.clearRect(0, 0, w, h);
      if (nieve) {
        ctx.fillStyle = 'rgba(255,255,255,.85)';
        for (const p of ps) {
          p.y += p.v * k;
          p.f += .02 * k;
          p.x += Math.sin(p.f) * .4 * k;
          if (p.y > h + 4) { p.y = -4; p.x = Math.random() * w; }
          ctx.beginPath();
          ctx.arc(p.x, p.y, p.l, 0, Math.PI * 2);
          ctx.fill();
        }
      } else {
        ctx.strokeStyle = fina ? 'rgba(210,225,255,.32)' : 'rgba(200,220,255,.36)';
        ctx.lineWidth = 1;
        ctx.beginPath();
        for (const p of ps) {
          p.y += p.v * k;
          p.x -= p.v * .12 * k;
          if (p.y > h + p.l) { p.y = -p.l; p.x = Math.random() * (w + 60); }
          ctx.moveTo(p.x, p.y);
          ctx.lineTo(p.x - p.l * .12, p.y + p.l);
        }
        ctx.stroke();
      }
    }
    requestAnimationFrame(cuadro);
    return () => { vivo = false; };
  }

  /* ---------- escenas ---------- */

  const DURA = { foto: 40000, paisaje: 32000, clima: 24000, frase: 20000 };

  let B = null;
  let activo = false;
  let temporizador = 0;
  let turno = 0;
  let capaA = true;
  let fotos = [];
  let fotoActual = -1;
  let frases = [];
  let paradas = { a: [], b: [] };

  function leerClima() {
    const c = parse(B && B.clima ? B.clima() : 'null', null);
    return c && c.actual ? c : null;
  }

  function semilla() {
    return (Date.now() / 1000 | 0) ^ (Math.random() * 1e9 | 0);
  }

  /** Chips bajo la hora: el clima de ahora y hasta cuándo llueve (o desde cuándo). */
  function chips(c) {
    const el = $('#afk-chips');
    if (!c) { el.innerHTML = ''; return; }
    const hoy = c.dias && c.dias[0];
    let html = `<div class="chip">${icono(c.actual.codigo, c.actual.dia)}<b>${grados(c.actual.temp)}</b>` +
      `<span>${esc(texto(c.actual.codigo))}${c.ciudad ? ` · ${esc(c.ciudad)}` : ''}</span></div>`;
    if (hoy) html += `<div class="chip"><span>Máx <b>${grados(hoy.max)}</b> · Mín <b>${grados(hoy.min)}</b></span></div>`;
    if (c.lluvia) {
      const seco = /^Sin /.test(c.lluvia);
      html += `<div class="chip${seco ? '' : ' agua'}">${dibujo(seco ? 'seco' : 'paraguas')}<span>${esc(c.lluvia)}</span></div>`;
    }
    el.innerHTML = html;
  }

  let animos = [];
  function animo() {
    if (!animos.length) animos = FRASES.slice().sort(() => Math.random() - .5);
    const p = $('#afk-animo-texto');
    const nuevo = animos.pop();
    p.classList.remove('visible');
    setTimeout(() => { p.textContent = nuevo; p.classList.add('visible'); }, 500);
  }

  const diaCorto = new Intl.DateTimeFormat('es-CL', { weekday: 'short' });

  function pronostico(c) {
    if (!c) {
      return '<div class="pronostico"><div class="prono-hoy"><div>' +
        '<div class="d">Elige tu ciudad desde el control del celular para ver el clima aquí.</div></div></div></div>';
    }
    const hoy = c.dias && c.dias[0];
    let dias = '';
    (c.dias || []).slice(1, 5).forEach((d) => {
      const [y, m, dd] = String(d.fecha).split('-').map(Number);
      const nombre = diaCorto.format(new Date(y, m - 1, dd)).replace('.', '');
      dias += `<div class="prono-dia"><div class="n">${esc(nombre.charAt(0).toUpperCase() + nombre.slice(1))}</div>` +
        `${icono(d.codigo, true)}<div class="m">${grados(d.max)} <span>${grados(d.min)}</span></div></div>`;
    });
    return '<div class="pronostico"><div class="prono-hoy">' + icono(c.actual.codigo, c.actual.dia) +
      `<div><div class="t">${grados(c.actual.temp)}</div><div class="d">${esc(texto(c.actual.codigo))}</div>` +
      `<div class="c">${esc(c.ciudad || '')}${hoy ? ` · Máx ${grados(hoy.max)} · Mín ${grados(hoy.min)}` : ''}</div>` +
      (c.lluvia ? `<div class="c lluvia">${dibujo(/^Sin /.test(c.lluvia) ? 'seco' : 'paraguas')}${esc(c.lluvia)}</div>` : '') +
      '</div></div>' +
      `<div class="prono-dias">${dias}</div></div>`;
  }

  function fondoDibujado(capa, c, conClima, apartado) {
    const t = c ? tipo(c.actual.codigo) : 'despejado';
    const per = periodo(c ? c.actual.dia : undefined);
    const sem = semilla();
    capa.insertAdjacentHTML('beforeend', paisaje(sem, per, conClima ? t : (t === 'despejado' || t === 'parcial' ? t : 'parcial'), apartado));
    if (conClima) {
      capa.insertAdjacentHTML('beforeend', nubes(sem, t, per));
      if (t === 'lluvia' || t === 'llovizna' || t === 'nieve' || t === 'tormenta') {
        const cv = document.createElement('canvas');
        capa.appendChild(cv);
        return { t, cv };
      }
    }
    return { t, cv: null };
  }

  function siguienteFoto() {
    if (!fotos.length) return null;
    fotoActual = (fotoActual + 1) % fotos.length;
    return fotos[fotoActual];
  }

  function credito(f) {
    if (!f) return '';
    const partes = [f.autor ? `Foto: ${f.autor}` : 'Foto', f.licencia, 'Wikimedia Commons'].filter(Boolean);
    return esc(partes.join(' · '));
  }

  function mostrar(tipoEscena) {
    const c = leerClima();
    const nueva = capaA ? $('#afk-a') : $('#afk-b');
    const vieja = capaA ? $('#afk-b') : $('#afk-a');
    const claveNueva = capaA ? 'a' : 'b';
    const claveVieja = capaA ? 'b' : 'a';
    capaA = !capaA;

    paradas[claveNueva].forEach((f) => f());
    paradas[claveNueva] = [];
    nueva.innerHTML = '';
    let textoCredito = '';
    let usarFoto = tipoEscena === 'foto' || (tipoEscena === 'frase' && fotos.length);

    if (usarFoto) {
      const f = siguienteFoto();
      if (f) {
        const img = new Image();
        img.className = 'kb kb' + (1 + Math.floor(Math.random() * 4));
        img.alt = '';
        img.onerror = () => { img.remove(); fondoDibujado(nueva, c, false, ''); $('#afk-credito').textContent = ''; };
        img.src = f.url;
        nueva.appendChild(img);
        textoCredito = credito(f);
      } else {
        usarFoto = false;
      }
    }
    if (!usarFoto) {
      const r = fondoDibujado(nueva, c, tipoEscena === 'clima', { clima: 'arriba', frase: 'lado' }[tipoEscena] || '');
      if (r.cv) {
        // el canvas necesita estar en pantalla para medir su tamaño
        requestAnimationFrame(() => paradas[claveNueva].push(particulas(r.cv, r.t)));
        if (r.t === 'tormenta') nueva.insertAdjacentHTML('beforeend', '<div class="relampago"></div>');
      }
    }

    if (tipoEscena === 'clima') {
      nueva.insertAdjacentHTML('beforeend', pronostico(c));
      textoCredito = c ? 'Datos del clima: Open-Meteo.com' : '';
    }
    $('#afk').classList.toggle('en-clima', tipoEscena === 'clima');
    $('#afk').classList.toggle('en-frase', tipoEscena === 'frase');
    chips(c);
    if (tipoEscena !== 'frase') animo();
    $('#afk-credito').innerHTML = textoCredito;

    const frase = $('#afk-frase');
    if (tipoEscena === 'frase') {
      if (!frases.length) frases = FRASES.slice().sort(() => Math.random() - .5);
      frase.textContent = frases.pop();
      frase.hidden = false;
      requestAnimationFrame(() => frase.classList.add('visible'));
    } else {
      frase.classList.remove('visible');
    }

    // aparece la nueva sobre la anterior; la anterior se apaga cuando termina el fundido
    requestAnimationFrame(() => {
      nueva.classList.add('visible');
      vieja.classList.remove('visible');
    });
    setTimeout(() => {
      if (vieja.classList.contains('visible')) return;
      paradas[claveVieja].forEach((f) => f());
      paradas[claveVieja] = [];
      vieja.innerHTML = '';
    }, 2600);
  }

  function siguiente() {
    if (!activo) return;
    const orden = fotos.length ? ['foto', 'clima', 'foto', 'frase'] : ['paisaje', 'clima', 'frase'];
    const t = orden[turno % orden.length];
    turno++;
    mostrar(t);
    temporizador = setTimeout(siguiente, DURA[t]);
  }

  /** primera: tipo de escena con que empezar ('foto', 'paisaje', 'clima' o 'frase'); opcional. */
  function iniciar(puente, primera) {
    if (activo) return;
    B = puente;
    activo = true;
    fotos = parse(B && B.fondos ? B.fondos() : '[]', []);
    fotos.sort(() => Math.random() - .5);
    fotoActual = -1;
    const orden = fotos.length ? ['foto', 'clima', 'foto', 'frase'] : ['paisaje', 'clima', 'frase'];
    turno = Math.max(0, orden.indexOf(primera));
    $('#afk').hidden = false;
    siguiente();
  }

  function detener() {
    if (!activo) return;
    activo = false;
    clearTimeout(temporizador);
    ['a', 'b'].forEach((k) => { paradas[k].forEach((f) => f()); paradas[k] = []; });
    $('#afk').hidden = true;
    $('#afk').classList.remove('en-clima', 'en-frase');
    ['#afk-a', '#afk-b'].forEach((s) => { $(s).innerHTML = ''; $(s).classList.remove('visible'); });
    $('#afk-frase').classList.remove('visible');
  }

  return { iniciar, detener, activo: () => activo, icono, texto, grados, tipo };
})();
