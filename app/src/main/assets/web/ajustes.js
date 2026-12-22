/*
 * Umbral TV — configuración de la tele: un panel a la derecha con Wi-Fi, Bluetooth, sonido, apps y más.
 * app.js la crea con UmbralAjustes.crear(ctx). Dentro del menú se abre encima de las apps; pedida desde
 * el celular mientras se ve otra cosa, Android abre la página sola (?panel) encima de lo que se esté viendo.
 */
(() => {
  'use strict';

  const I = {
    wifi: '<path d="M2.5 9a14 14 0 0 1 19 0"/><path d="M5.8 12.5a9.3 9.3 0 0 1 12.4 0"/><path d="M9.1 16a4.6 4.6 0 0 1 5.8 0"/><path d="M12 19.5h.01"/>',
    bt: '<path d="M7 7l10 10-5 5V2l5 5L7 17"/>',
    vol: '<path d="M11 5L6 9H2v6h4l5 4z"/><path d="M15.5 8.5a5 5 0 0 1 0 7"/><path d="M19 5a10 10 0 0 1 0 14"/>',
    mudo: '<path d="M11 5L6 9H2v6h4l5 4z"/><path d="M22 9l-6 6M16 9l6 6"/>',
    pantalla: '<rect x="2" y="4" width="20" height="13" rx="2"/><path d="M8 21h8M12 17v4"/>',
    apps: '<rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/>',
    escudo: '<path d="M12 3L4 6v6c0 5 3.5 8 8 9 4.5-1 8-4 8-9V6z"/>',
    celular: '<rect x="6.5" y="2.5" width="11" height="19" rx="2.4"/><path d="M10.5 18.5h3"/>',
    info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/>',
    derecha: '<path d="M9 6l6 6-6 6"/>',
    izquierda: '<path d="M15 6l-6 6 6 6"/>',
    check: '<path d="M5 12.5L10 17l9-9.5"/>',
    candado: '<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>',
    mas: '<path d="M12 5v14M5 12h14"/>',
    menos: '<path d="M5 12h14"/>',
    ojo: '<path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
    'ojo-no': '<path d="M3 3l18 18"/><path d="M10.6 5.1A10.8 10.8 0 0 1 12 5c6.5 0 10 7 10 7a17 17 0 0 1-3.2 4.1M6.6 6.6C3.8 8.4 2 12 2 12s3.5 7 10 7c1.7 0 3.2-.5 4.5-1.2"/><path d="M9.9 9.9a3 3 0 0 0 4.2 4.2"/>',
    externa: '<path d="M14 4h6v6"/><path d="M20 4l-9 9"/><path d="M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"/>',
    buscar: '<circle cx="11" cy="11" r="6.5"/><path d="M20.5 20.5l-4.9-4.9"/>',
    audio: '<path d="M4 15v-3a8 8 0 0 1 16 0v3"/><rect x="3" y="14" width="4" height="6" rx="1.5"/><rect x="17" y="14" width="4" height="6" rx="1.5"/>',
    mando: '<path d="M6.5 8h11a4.5 4.5 0 0 1 4.5 4.5v1.3a3.2 3.2 0 0 1-5.7 2L15 14H9l-1.3 1.8a3.2 3.2 0 0 1-5.7-2v-1.3A4.5 4.5 0 0 1 6.5 8z"/><path d="M7.5 10.5v3M6 12h3M15.5 11.5h.01M17.5 13h.01"/>',
    control: '<rect x="8" y="2.5" width="8" height="19" rx="3"/><circle cx="12" cy="8" r="1.7"/><path d="M11 13h2M11 16.5h2"/>',
    teclado: '<rect x="2" y="6" width="20" height="12" rx="2"/><path d="M6 10h.01M10 10h.01M14 10h.01M18 10h.01M7 14h10"/>',
    mouse: '<rect x="7" y="3" width="10" height="18" rx="5"/><path d="M12 7v3"/>',
    pc: '<rect x="4.5" y="5" width="15" height="10" rx="1.5"/><path d="M2.5 19h19"/>',
    power: '<path d="M12 3v8"/><path d="M6.3 6.3a8 8 0 1 0 11.4 0"/>',
    reloj: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
    ajustes: '<circle cx="12" cy="12" r="3"/><path d="M19.4 13.5a7.6 7.6 0 0 0 0-3l2-1.6-2-3.4-2.4.9a7.6 7.6 0 0 0-2.6-1.5L14 2.5h-4l-.4 2.4A7.6 7.6 0 0 0 7 6.4l-2.4-.9-2 3.4 2 1.6a7.6 7.6 0 0 0 0 3l-2 1.6 2 3.4 2.4-.9a7.6 7.6 0 0 0 2.6 1.5l.4 2.4h4l.4-2.4a7.6 7.6 0 0 0 2.6-1.5l2.4.9 2-3.4z"/>',
    actualizar: '<path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3"/><path d="M19.5 4.5v4h-4"/>',
    flecha: '<path d="M12 19V5M6 11l6-6 6 6"/>',
    usuario: '<circle cx="12" cy="8" r="4"/><path d="M4.5 20c1.4-3.6 4.3-5.5 7.5-5.5s6.1 1.9 7.5 5.5"/>',
    llave: '<circle cx="8" cy="15" r="4"/><path d="M11 12l8-8M16 7l2 2M14 9l2 2"/>',
    afk: '<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M3.6 16.4l5-5 4 4 2.4-2.4 5.4 5.4"/><circle cx="16" cy="9.2" r="1.5"/>',
    nube: '<path d="M7 19h10.5a4 4 0 0 0 .6-7.95 6 6 0 0 0-11.5-1.4A4.7 4.7 0 0 0 7 19z"/>',
    casa: '<path d="M3.5 11L12 4l8.5 7"/><path d="M6 9.5V20h12V9.5"/>',
    aviso: '<path d="M12 3.5l9.5 16.5h-19z"/><path d="M12 10v4.5M12 17.3h.01"/>',
    play: '<path d="M8 5.5v13l10.5-6.5z"/>',
    basura: '<path d="M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"/>',
    ubicacion: '<path d="M12 21s-7-6.3-7-11.5a7 7 0 0 1 14 0C19 14.7 12 21 12 21z"/><circle cx="12" cy="9.5" r="2.5"/>',
    cable: '<rect x="4" y="9" width="16" height="10" rx="2"/><path d="M8 9V5h8v4M8 13v2M12 13v2M16 13v2"/>',
    qr: '<rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><path d="M14 14h3v3h-3zM20.5 14v.01M14 20.5h.01M17 20.5h3.5V17"/>',
    mayus: '<path d="M12 4l8 8h-4.5v7h-7v-7H4z"/>',
    borrar: '<path d="M9 6h11v12H9l-6-6z"/><path d="M12.5 9.5l5 5M17.5 9.5l-5 5"/>',
  };
  const ico = (n) => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true">${I[n] || ''}</svg>`;
  const GIRA = '<svg class="aj-gira" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 3a9 9 0 0 1 9 9"/></svg>';

  const SENAL = ['Sin señal', 'Señal débil', 'Señal regular', 'Señal buena', 'Señal excelente'];
  const SEGURIDAD = {
    abierta: 'Abierta, sin contraseña',
    owe: 'Abierta y cifrada',
    wpa: 'Protegida',
    wpa3: 'Protegida (WPA3)',
    wep: 'Protegida (WEP, antigua)',
    empresa: 'Red de empresa',
  };
  const TIPO_BT = {
    audio: ['audio', 'Audio'],
    mando: ['mando', 'Control de juegos'],
    control: ['control', 'Control remoto'],
    teclado: ['teclado', 'Teclado'],
    mouse: ['mouse', 'Mouse'],
    celular: ['celular', 'Celular'],
    pc: ['pc', 'Computador'],
    otro: ['bt', 'Dispositivo'],
  };
  const VELOCIDADES = [['1', 'Normal'], ['0.5', 'Rápida'], ['0', 'Al instante']];
  const AFK = [0, 2, 5, 10, 15, 30];

  const LETRAS = [
    '1234567890'.split(''),
    'qwertyuiop'.split(''),
    'asdfghjklñ'.split(''),
    ['⇧'].concat('zxcvbnm'.split(''), ['⌫']),
    ['#+=', ' ', '@', '.'],
  ];
  const SIMBOLOS = [
    '1234567890'.split(''),
    '!@#$%&*()-'.split(''),
    "_=+[]{};:'".split(''),
    ['"', ',', '?', '/', '\\', '|', '~', '<', '>', '⌫'],
    ['ABC', ' ', '.', '`'],
  ];
  const MAX_CLAVE = 63;

  function crear(ctx) {
    const B = ctx.B;
    const esc = ctx.esc;
    const parse = ctx.parse;
    const yes = ctx.yes;
    const toast = ctx.toast;
    const tiene = (m) => typeof B[m] === 'function';

    const raiz = document.getElementById('ajustes');
    const cuerpo = document.getElementById('aj-cuerpo');

    let actual = null;          // { p, datos }
    let pila = [];              // pantallas anteriores: { p, datos, foco }
    let ultimoHtml = '';
    let ultimoId = null;        // último elemento enfocado en el panel (data-id)
    let reloj = 0;
    let aj = {};                // B.ajustes()
    let redes = [];
    let redesPorNombre = {};
    let remoto = {};
    let apps = [];
    let ultimaBusqueda = 0;
    let conectando = null;      // { ssid, hasta }
    let vinculando = null;      // { mac, nombre, hasta }
    let clave = '';
    let errorClave = '';
    let ver = false;
    let mayus = false;
    let simbolos = false;
    let reiniciarHasta = 0;

    const st = () => ctx.estado();

    /* ---------- piezas ---------- */

    function fila(o) {
      const fin = o.fin === false ? '' : `<span class="aj-fin">${ico(o.fin || 'derecha')}</span>`;
      return `<button class="aj-fila f${o.clase ? ` ${o.clase}` : ''}" tabindex="-1" data-id="${esc(o.id)}" data-accion="${o.accion}"` +
        `${o.dato != null ? ` data-dato="${esc(o.dato)}"` : ''}>` +
        `${o.ico ? `<span class="aj-ico${o.color ? ` ${o.color}` : ''}">${ico(o.ico)}</span>` : ''}` +
        `<span class="aj-txt"><span class="aj-t">${esc(o.t)}</span>${o.s ? `<span class="aj-s">${esc(o.s)}</span>` : ''}</span>${fin}</button>`;
    }

    /** Fila que solo informa (no se puede elegir). */
    function dato(icono, t, s) {
      return `<div class="aj-fila info"><span class="aj-ico">${ico(icono)}</span>` +
        `<span class="aj-txt"><span class="aj-t">${esc(t)}</span>${s ? `<span class="aj-s">${esc(s)}</span>` : ''}</span></div>`;
    }

    function mosaico(id, icono, color, etiqueta, valor, destino) {
      return `<button class="aj-mosaico f" tabindex="-1" data-id="${id}" data-accion="ir" data-dato="${destino}">` +
        `<span class="aj-ico-m ${color}">${ico(icono)}</span><span class="aj-s">${esc(etiqueta)}</span>` +
        `<span class="aj-t">${esc(valor)}</span></button>`;
    }

    function interruptor(id, accion, on, nombre) {
      return `<button class="aj-switch f" tabindex="-1" role="switch" aria-checked="${on ? 'true' : 'false'}" ` +
        `aria-label="${esc(nombre)}" data-id="${id}" data-accion="${accion}"><span></span></button>`;
    }

    function tarjeta(tipo, icono, t, s, s2) {
      const fin = tipo === 'ok' ? `<span class="aj-fin">${ico('check')}</span>` : tipo === 'espera' ? `<span class="aj-fin">${GIRA}</span>` : '';
      return `<div class="aj-tarjeta ${tipo}"><span class="aj-ico">${ico(icono)}</span><span class="aj-txt">` +
        `<span class="aj-t">${esc(t)}</span>${s ? `<span class="aj-s">${esc(s)}</span>` : ''}` +
        `${s2 ? `<span class="aj-s2">${esc(s2)}</span>` : ''}</span>${fin}</div>`;
    }

    function nota(texto, color, icono) {
      return `<div class="aj-nota ${color || 'cian'}">${ico(icono || 'info')}<p>${texto}</p></div>`;
    }

    function opciones(nombre, lista, valor, etiqueta) {
      return `<div class="aj-opciones" role="radiogroup" aria-label="${esc(etiqueta)}">` + lista.map(([v, t]) =>
        `<button class="aj-op f${v === valor ? ' sel' : ''}" tabindex="-1" role="radio" aria-checked="${v === valor}" ` +
        `data-id="${nombre}:${v}" data-accion="${nombre}" data-dato="${v}">${esc(t)}</button>`).join('') + '</div>';
    }

    const migas = (volver) => `<div class="aj-migas" aria-hidden="true">${ico('izquierda')}<span>${esc(volver)}</span></div>`;
    const titulo = (t, largo) => `<h1 id="aj-titulo"${largo ? ' class="largo"' : ''}>${esc(t)}</h1>`;
    const seccion = (t, estado) => `<div class="aj-h2"><h2>${esc(t)}</h2>${estado ? `<span class="aj-estado">${estado}</span>` : ''}</div>`;
    const lista = (html) => `<div class="aj-lista">${html}</div>`;

    function barras(nivel) {
      let h = '<span class="aj-barras" aria-hidden="true">';
      for (let i = 1; i <= 4; i++) h += `<i class="b${i}${i <= nivel ? ' on' : ''}"></i>`;
      return h + '</span>';
    }

    function gb(bytes) {
      const n = Number(bytes) / 1e9;
      if (!isFinite(n)) return '—';
      return `${(n >= 100 ? Math.round(n) : Math.round(n * 10) / 10).toString().replace('.', ',')} GB`;
    }

    const tipoBt = (t) => TIPO_BT[t] || TIPO_BT.otro;

    function iconoApp(a) {
      if (ctx.real) return `<img src="/icon/${encodeURIComponent(a.pkg)}" alt="" onerror="this.remove()">`;
      return `<b>${esc((a.label || '?').charAt(0))}</b>`;
    }

    /* ---------- resúmenes ---------- */

    function resumenWifi(w) {
      if (w.red === 'cable') return 'Por cable';
      if (w.disponible === false) return 'No tiene';
      if (!w.on) return 'Apagado';
      return w.conectada ? w.ssid || 'Conectada' : 'Sin conexión';
    }

    function detalleWifi(w) {
      if (w.red === 'cable') return `Conectada por cable${w.ip ? ` · ${w.ip}` : ''}`;
      if (w.disponible === false) return 'Esta tele no tiene Wi-Fi';
      if (!w.on) return 'Apagado';
      if (w.conectada) return `${w.ssid} · ${SENAL[w.nivel] || 'Conectada'}`;
      return 'Sin conexión · elige una red';
    }

    function resumenBt(b) {
      if (b.disponible === false) return 'No tiene';
      if (!b.on) return 'Apagado';
      const n = Number(b.conectados) || 0;
      if (n) return n === 1 ? '1 conectado' : `${n} conectados`;
      return 'Activo';
    }

    function detalleBt(b) {
      if (b.disponible === false) return 'Esta tele no tiene Bluetooth';
      if (!b.on) return 'Apagado';
      const con = (b.emparejados || []).filter((d) => d.conectado);
      if (con.length === 1) return `${con[0].nombre} conectado`;
      if (con.length > 1) return `${con.length} dispositivos conectados`;
      const n = (b.emparejados || []).length;
      return n ? (n === 1 ? '1 vinculado' : `${n} vinculados`) : 'Controles, audífonos y parlantes';
    }

    function velocidad(v) {
      const e = VELOCIDADES.find((x) => x[0] === v);
      return e ? e[1] : 'Normal';
    }

    /* ---------- pantallas ---------- */

    function htmlInicio() {
      const w = aj.wifi || {};
      const b = aj.bt || {};
      const v = aj.volumen || {};
      const alm = aj.almacenamiento || {};
      const s = st();
      const afk = Number(s.afk) || 0;
      const n = Number(remoto.conectados) || 0;
      return '<div class="aj-kicker">Ajustes</div>' + titulo('Configuración') +
        '<div class="aj-mosaicos">' +
        mosaico('m-wifi', w.red === 'cable' ? 'cable' : 'wifi', 'cian', 'Wi-Fi', resumenWifi(w), 'wifi') +
        mosaico('m-bt', 'bt', 'lila', 'Bluetooth', resumenBt(b), 'bt') +
        mosaico('m-vol', v.silencio ? 'mudo' : 'vol', 'verde', 'Volumen', v.silencio ? 'Silencio' : v.max ? String(v.nivel) : '—', 'pantalla') +
        '</div>' +
        `<nav class="aj-lista aj-categorias" aria-label="Categorías">` +
        fila({ id: 'wifi', accion: 'ir', dato: 'wifi', ico: w.red === 'cable' ? 'cable' : 'wifi', t: 'Wi-Fi y red', s: detalleWifi(w) }) +
        fila({ id: 'bt', accion: 'ir', dato: 'bt', ico: 'bt', t: 'Bluetooth', s: detalleBt(b) }) +
        fila({ id: 'pantalla', accion: 'ir', dato: 'pantalla', ico: 'pantalla', t: 'Pantalla y sonido',
          s: `Animaciones: ${velocidad(aj.animaciones).toLowerCase()} · AFK ${afk ? `${afk} min` : 'apagado'}` }) +
        fila({ id: 'apps', accion: 'ir', dato: 'apps', ico: 'apps', t: 'Apps',
          s: `${apps.length === 1 ? '1 instalada' : `${apps.length} instaladas`}${alm.libre ? ` · ${gb(alm.libre)} libres` : ''}` }) +
        fila({ id: 'umbral', accion: 'ir', dato: 'umbral', ico: 'escudo', t: 'Umbral TV', s: 'PIN, nombre, clima y modo AFK' }) +
        fila({ id: 'celular', accion: 'ir', dato: 'celular', ico: 'celular', t: 'Control desde el celular',
          s: !remoto.url ? 'Escanea el código QR' : n ? (n === 1 ? '1 celular conectado' : `${n} celulares conectados`) : 'Ningún celular conectado' }) +
        fila({ id: 'sistema', accion: 'ir', dato: 'sistema', ico: 'info', t: 'Sistema',
          s: `Versión ${s.version || '—'} · ${s.update ? `hay una nueva (${s.update.name})` : 'al día'}` }) +
        '</nav>' +
        `<div class="aj-pie"><span class="aj-tecla">Atrás</span><span>${ctx.PANEL ? 'vuelve a lo que estabas viendo' : 'cierra la configuración'}</span></div>`;
    }

    function htmlWifi() {
      const w = aj.wifi || {};
      let h = migas('Configuración') + `<div class="aj-cabeza">${titulo('Wi-Fi')}` +
        `${w.disponible === false ? '' : interruptor('sw-wifi', 'wifi-onoff', w.on, 'Wi-Fi')}</div>`;
      if (w.disponible === false) return h + nota('Esta tele no tiene Wi-Fi.');
      if (conectando) h += tarjeta('espera', 'wifi', `Conectando a ${conectando.ssid}…`, 'Puede tardar unos segundos');
      else if (w.red === 'cable') h += tarjeta('ok', 'cable', 'Conectada por cable', w.ip ? `IP ${w.ip}` : '');
      else if (w.on && w.conectada) {
        h += tarjeta('ok', 'wifi', w.ssid || 'Conectada', `Conectada · ${SENAL[w.nivel] || ''}${w.banda ? ` · ${w.banda}` : ''}`, w.ip ? `IP ${w.ip}` : '');
      }
      if (!w.on) {
        h += nota('El Wi-Fi está apagado. Préndelo con el interruptor de arriba.', 'gris');
      } else if (!w.permiso) {
        h += lista(fila({ id: 'permiso', accion: 'permiso', dato: 'wifi', ico: 'ubicacion', t: 'Permitir ver las redes',
          s: 'Android lo pide para buscar redes Wi-Fi', clase: 'alerta', fin: false }));
      } else if (!w.ubicacion) {
        h += lista(fila({ id: 'ubicacion', accion: 'ubicacion', ico: 'ubicacion', t: 'Activar la ubicación',
          s: 'Android la pide para mostrar las redes cercanas', clase: 'alerta', fin: false }));
      } else {
        const buscando = Date.now() - ultimaBusqueda < 6000;
        h += seccion('Redes disponibles', buscando ? `${GIRA}Buscando redes…` : '');
        const otras = redes.filter((r) => !(w.conectada && r.ssid === w.ssid));
        if (aj.conectar === 'android' && otras.length) {
          h += nota(Number(aj.sdk) >= 30
            ? 'Para conectar desde aquí, activa el control por depuración en el celular (<b>Ajustes › Control de apps</b>). Mientras, al elegir una red se abre el Wi-Fi de Android.'
            : 'Esta tele no deja conectar redes nuevas desde Umbral: al elegir una se abre el Wi-Fi de Android.', 'gris');
        }
        h += otras.length ? lista(otras.map(filaRed).join(''))
          : `<p class="aj-vacio">${buscando ? 'Buscando…' : 'No se ven otras redes por ahora.'}</p>`;
      }
      h += lista(
        fila({ id: 'oculta', accion: 'android', dato: 'wifi', ico: 'mas', t: 'Agregar red oculta', clase: 'punteada', fin: 'externa' }) +
        fila({ id: 'android-wifi', accion: 'android', dato: 'wifi', ico: 'ajustes', t: 'Wi-Fi en Android',
          s: 'Redes guardadas, proxy y más', fin: 'externa' })
      );
      return h;
    }

    function filaRed(r) {
      const protegida = r.seguridad !== 'abierta' && r.seguridad !== 'owe';
      const detalle = `${SEGURIDAD[r.seguridad] || 'Protegida'}${r.banda ? ` · ${r.banda}` : ''}`;
      return `<button class="aj-fila aj-red f" tabindex="-1" data-id="red:${esc(r.ssid)}" data-accion="red" data-dato="${esc(r.ssid)}">` +
        `${barras(r.nivel)}<span class="aj-txt"><span class="aj-t">${esc(r.ssid)}</span><span class="aj-s">${esc(detalle)}</span></span>` +
        `${protegida ? `<span class="aj-fin" role="img" aria-label="Protegida">${ico('candado')}</span>` : ''}</button>`;
    }

    function htmlClave() {
      const r = actual.datos || {};
      const filas = simbolos ? SIMBOLOS : LETRAS;
      const largo = Array.from(clave).length;
      const valor = clave
        ? `<span class="aj-texto">${ver ? esc(clave) : '•'.repeat(largo)}</span><i class="aj-cursor"></i>`
        : '<i class="aj-cursor"></i><span class="aj-pista">Contraseña</span>';
      return migas('Wi-Fi') + titulo(r.ssid || 'Red', true) +
        `<p class="aj-sub">Escribe la contraseña · ${esc(SEGURIDAD[r.seguridad] || 'Protegida')}</p>` +
        `<div class="aj-campo${errorClave ? ' err' : ''}">` +
        `<span class="aj-oculto" id="aj-clave-nombre">Contraseña de ${esc(r.ssid || 'la red')}</span>` +
        `<div class="aj-valor" role="textbox" aria-readonly="true" aria-labelledby="aj-clave-nombre">${valor}</div>` +
        `<button class="aj-mostrar f" tabindex="-1" data-id="ver" data-accion="ver" aria-pressed="${ver}">${ico(ver ? 'ojo-no' : 'ojo')}` +
        `<span>${ver ? 'Ocultar' : 'Mostrar'}</span></button></div>` +
        (errorClave ? `<p class="aj-error" role="alert">${esc(errorClave)}</p>` : '') +
        `<div class="aj-teclado" role="group" aria-label="Teclado">${filas.map(filaTeclas).join('')}</div>` +
        '<div class="aj-botones">' +
        '<button class="aj-boton principal f" tabindex="-1" data-id="conectar" data-accion="conectar">Conectar</button>' +
        '<button class="aj-boton f" tabindex="-1" data-id="cancelar" data-accion="atras">Cancelar</button></div>' +
        nota('¿Tienes el celular a mano? Escríbela en <b>Umbral › Teclado</b> y aparece aquí.', 'cian', 'celular');
    }

    function filaTeclas(f, i) {
      return `<div class="aj-tfila">${f.map((k, j) => teclaHtml(k, `k${i}-${j}`)).join('')}</div>`;
    }

    function teclaHtml(k, id) {
      const base = `class="aj-k f" tabindex="-1" data-id="${id}"`;
      if (k === '⇧') {
        return `<button class="aj-k esp f${mayus ? ' activa' : ''}" tabindex="-1" data-id="${id}" style="flex-grow:1.5" ` +
          `data-accion="mayus" aria-pressed="${mayus}" aria-label="Mayúsculas">${ico('mayus')}</button>`;
      }
      if (k === '⌫') {
        return `<button class="aj-k esp f" tabindex="-1" data-id="${id}" style="flex-grow:1.5" data-accion="borrar" aria-label="Borrar">${ico('borrar')}</button>`;
      }
      if (k === '#+=' || k === 'ABC') {
        return `<button class="aj-k esp f" tabindex="-1" data-id="${id}" style="flex-grow:2" data-accion="simbolos" ` +
          `aria-label="${k === 'ABC' ? 'Letras' : 'Símbolos'}">${k}</button>`;
      }
      if (k === ' ') {
        return `<button class="aj-k esp f" tabindex="-1" data-id="${id}" style="flex-grow:6" data-accion="letra" data-dato=" ">Espacio</button>`;
      }
      const c = mayus && !simbolos ? k.toUpperCase() : k;
      return `<button ${base} data-accion="letra" data-dato="${esc(c)}">${esc(c)}</button>`;
    }

    function htmlBt() {
      const b = aj.bt || {};
      let h = migas('Configuración') + `<div class="aj-cabeza">${titulo('Bluetooth')}` +
        `${b.disponible === false ? '' : interruptor('sw-bt', 'bt-onoff', b.on, 'Bluetooth')}</div>`;
      const android = fila({ id: 'android-bt', accion: 'android', dato: 'bt', ico: 'ajustes', t: 'Bluetooth en Android',
        s: 'Conectar y desconectar lo vinculado', fin: 'externa' });
      if (b.disponible === false) return h + nota('Esta tele no tiene Bluetooth.');
      if (!b.permiso) {
        return h + lista(fila({ id: 'permiso', accion: 'permiso', dato: 'bt', ico: 'bt', t: 'Permitir el Bluetooth',
          s: 'Para ver lo vinculado y buscar dispositivos nuevos', clase: 'alerta', fin: false }) + android);
      }
      if (!b.on) return h + nota('El Bluetooth está apagado. Préndelo con el interruptor de arriba.', 'gris') + lista(android);
      const vinc = b.emparejados || [];
      h += seccion('Vinculados');
      h += vinc.length ? lista(vinc.map((d) => {
        const t = tipoBt(d.tipo);
        return fila({ id: `d:${d.mac}`, accion: 'disp', dato: d.mac, ico: t[0], t: d.nombre, s: d.conectado ? `Conectado · ${t[1]}` : t[1] });
      }).join('')) : '<p class="aj-vacio">Todavía no hay nada vinculado.</p>';
      const cerca = b.cerca || [];
      h += seccion('Cerca', b.buscando ? `${GIRA}Buscando…` : '');
      if (cerca.length) {
        h += lista(cerca.map((d) => {
          const t = tipoBt(d.tipo);
          const pendiente = vinculando && vinculando.mac === d.mac;
          return fila({ id: `c:${d.mac}`, accion: 'vincular', dato: d.mac, ico: t[0], t: d.nombre,
            s: pendiente ? 'Vinculando… si pide un código, acéptalo' : `${t[1]} · elige para vincular`, fin: 'mas', clase: pendiente ? 'alerta' : '' });
        }).join(''));
      } else if (b.buscando) {
        h += '<p class="aj-vacio">Pon el control, audífono o parlante en modo vincular.</p>';
      }
      h += lista((b.buscando ? '' : fila({ id: 'buscar', accion: 'bt-buscar', ico: 'buscar', t: cerca.length ? 'Buscar de nuevo' : 'Buscar dispositivos',
        s: 'Pon el dispositivo en modo vincular', clase: 'punteada', fin: false })) + android);
      return h;
    }

    function htmlDisp() {
      const mac = (actual.datos || {}).mac;
      const lista0 = (aj.bt && aj.bt.emparejados) || [];
      const d = lista0.find((x) => x.mac === mac) || actual.datos || {};
      const t = tipoBt(d.tipo);
      return migas('Bluetooth') +
        `<div class="aj-ficha"><span class="aj-ico grande">${ico(t[0])}</span><div>${titulo(d.nombre || 'Dispositivo', true)}` +
        `<p class="aj-sub">${d.conectado ? 'Conectado' : 'Vinculado'} · ${esc(t[1])}</p></div></div>` +
        lista(
          fila({ id: 'conectar', accion: 'android', dato: 'bt', ico: 'bt', t: d.conectado ? 'Desconectar' : 'Conectar',
            s: 'Se hace en el Bluetooth de Android', fin: 'externa' }) +
          fila({ id: 'olvidar', accion: 'olvidar', dato: mac, ico: 'basura', t: 'Olvidar este dispositivo',
            s: 'Para volver a usarlo hay que vincularlo otra vez', fin: false })
        );
    }

    function htmlPantalla() {
      const v = aj.volumen || {};
      const s = st();
      let h = migas('Configuración') + titulo('Pantalla y sonido');
      h += seccion('Volumen', v.max ? (v.silencio ? 'Silencio' : `${v.nivel} de ${v.max}`) : '');
      if (v.fijo) {
        h += nota('Esta tele maneja el volumen con su propio control.', 'gris');
      } else if (v.max) {
        const pct = Math.max(0, Math.min(100, Math.round((Number(v.nivel) / Number(v.max)) * 100)));
        h += '<div class="aj-vol">' +
          `<button class="aj-red-b f" tabindex="-1" data-id="vol-" data-accion="vol" data-dato="-1" aria-label="Bajar el volumen">${ico('menos')}</button>` +
          `<div class="aj-barra${v.silencio ? ' apagada' : ''}" role="meter" aria-label="Volumen" aria-valuemin="0" aria-valuemax="${v.max}" aria-valuenow="${v.nivel}"><i style="width:${pct}%"></i></div>` +
          `<button class="aj-red-b f" tabindex="-1" data-id="vol+" data-accion="vol" data-dato="1" aria-label="Subir el volumen">${ico('mas')}</button>` +
          `<button class="aj-red-b f${v.silencio ? ' activa' : ''}" tabindex="-1" data-id="mudo" data-accion="vol" data-dato="2" ` +
          `aria-pressed="${!!v.silencio}" aria-label="${v.silencio ? 'Quitar el silencio' : 'Silenciar'}">${ico(v.silencio ? 'mudo' : 'vol')}</button>` +
          '</div>';
      }
      h += seccion('Velocidad de la tele') + opciones('vel', VELOCIDADES, aj.animaciones || '1', 'Velocidad de la tele') +
        `<p class="aj-ayuda">${aj.depuracion ? 'Acelera las animaciones de menús, apps y ajustes.'
          : 'Necesita el control por depuración: actívalo en el celular, en Ajustes › Control de apps.'}</p>`;
      const afk = String(Number(s.afk) || 0);
      const opc = AFK.map((m) => [String(m), m ? `${m} min` : 'Nunca']);
      if (!opc.some((o) => o[0] === afk)) opc.push([afk, `${afk} min`]);
      h += seccion('Modo AFK') + opciones('afk', opc, afk, 'Modo AFK') +
        '<p class="aj-ayuda">Fotos, hora y clima en pantalla después de ese tiempo sin tocar el control en el menú.</p>';
      h += lista(
        fila({ id: 'android-pantalla', accion: 'android', dato: 'pantalla', ico: 'pantalla', t: 'Imagen de la tele', s: 'Brillo, modo de imagen y resolución', fin: 'externa' }) +
        fila({ id: 'android-sonido', accion: 'android', dato: 'sonido', ico: 'vol', t: 'Sonido de la tele', s: 'Modo de sonido y salida de audio', fin: 'externa' })
      );
      return h;
    }

    function htmlApps() {
      const alm = aj.almacenamiento || {};
      let h = migas('Configuración') + titulo('Apps') +
        `<p class="aj-sub">${apps.length === 1 ? '1 instalada' : `${apps.length} instaladas`}${alm.libre ? ` · ${gb(alm.libre)} libres` : ''}</p>`;
      h += apps.length ? lista(apps.map((a) =>
        `<button class="aj-fila f" tabindex="-1" data-id="app:${esc(a.pkg)}" data-accion="app" data-dato="${esc(a.pkg)}">` +
        `<span class="aj-ico app">${iconoApp(a)}</span><span class="aj-txt"><span class="aj-t">${esc(a.label)}</span></span>` +
        `<span class="aj-fin">${ico('derecha')}</span></button>`).join('')) : '<p class="aj-vacio">No hay apps para mostrar.</p>';
      h += lista(fila({ id: 'android-apps', accion: 'android', dato: 'apps', ico: 'ajustes', t: 'Todas las apps en Android',
        s: 'También las del sistema', fin: 'externa' }));
      return h;
    }

    function htmlApp() {
      const a = actual.datos || {};
      return migas('Apps') +
        `<div class="aj-ficha"><span class="aj-ico grande app">${iconoApp(a)}</span><div>${titulo(a.label || 'App', true)}` +
        `<p class="aj-sub">${esc(a.pkg || '')}</p></div></div>` +
        lista(
          fila({ id: 'abrir', accion: 'abrir-app', dato: a.pkg, ico: 'play', t: `Abrir ${a.label || 'la app'}`, fin: false }) +
          fila({ id: 'info', accion: 'android', dato: `app:${a.pkg}`, ico: 'info', t: 'Información de la app',
            s: 'Espacio, permisos y forzar detención', fin: 'externa' }) +
          fila({ id: 'desinstalar', accion: 'desinstalar', dato: a.pkg, ico: 'basura', t: 'Desinstalar',
            s: 'Android pregunta antes de borrarla', fin: false })
        );
    }

    function htmlUmbral() {
      const s = st();
      const c = ctx.clima();
      let h = migas('Configuración') + titulo('Umbral TV');
      h += lista(
        fila({ id: 'nombre', accion: 'nombre', ico: 'usuario', t: 'Tu nombre', s: s.name || 'Sin nombre', fin: false }) +
        fila({ id: 'pin', accion: 'pin', ico: 'llave', t: 'Cambiar PIN',
          s: s.pinDefault ? 'Todavía es 1234: cámbialo' : `PIN de ${s.pinLength} números`, clase: s.pinDefault ? 'alerta' : '', fin: false }) +
        fila({ id: 'bloquear', accion: 'bloquear', ico: 'candado', t: 'Bloquear ahora', s: 'Para volver a usarla hay que escribir el PIN', fin: false }) +
        (ctx.PANEL ? '' : fila({ id: 'afk-ahora', accion: 'afk-ahora', ico: 'afk', t: 'Modo AFK ahora', s: 'Fotos, hora y clima en pantalla', fin: false }))
      );
      h += seccion('Estado');
      h += lista(
        (s.home === false
          ? fila({ id: 'inicio-tele', accion: 'inicio-tele', ico: 'aviso', t: 'Inicio de la tele', s: 'Falta dejar a Umbral como inicio: elige para arreglarlo', clase: 'alerta', fin: false })
          : dato('casa', 'Inicio de la tele', 'Umbral aparece al prender y al salir de las apps')) +
        (s.service
          ? dato('check', 'Servicio de Umbral', 'Activo')
          : fila({ id: 'servicio', accion: 'servicio', ico: 'aviso', t: 'Servicio de Umbral', s: 'Desactivado: actívalo en Accesibilidad', clase: 'alerta', fin: 'externa' })) +
        dato('nube', 'Clima', c && c.ciudad ? `${c.ciudad} · se cambia desde el celular` : 'La ciudad se elige desde el celular, en Ajustes')
      );
      return h;
    }

    function htmlCelular() {
      let h = migas('Configuración') + titulo('Control desde el celular');
      if (!remoto.url) {
        return h + nota(esc(remoto.error || 'El control desde el celular funciona con el servicio de Umbral TV activo (Accesibilidad).'), 'gris');
      }
      const n = Number(remoto.conectados) || 0;
      h += tarjeta(n ? 'ok' : 'neutra', 'celular', n ? (n === 1 ? '1 celular conectado' : `${n} celulares conectados`) : 'Ningún celular conectado',
        remoto.url.split('#')[0], 'El celular tiene que estar en el mismo Wi-Fi que la tele');
      if (remoto.fija) {
        h += nota(`Dirección fija: <b>${esc(remoto.fija.replace('http://', ''))}</b>. El control del celular la usa solo y sigue funcionando aunque la tele cambie de Wi-Fi o de dirección.`, 'cian');
      }
      h += lista(
        fila({ id: 'qr', accion: 'qr', ico: 'qr', t: 'Mostrar el código QR', s: 'Escanéalo con la cámara del celular', fin: false }) +
        fila({ id: 'token', accion: 'token', ico: 'actualizar', t: 'Código nuevo', s: 'Desconecta a los celulares que tenían el anterior', fin: false })
      );
      h += remoto.adb === 'conectado'
        ? nota('Control de apps por depuración activo: el celular maneja Netflix, YouTube y todas las demás apps.', 'verde', 'check')
        : nota('Para manejar Netflix, YouTube y las demás apps: en el celular, <b>Ajustes › Control de apps</b>.', 'cian');
      return h;
    }

    function htmlSistema() {
      const s = st();
      const alm = aj.almacenamiento || {};
      const confirmar = reiniciarHasta > Date.now();
      let h = migas('Configuración') + titulo('Sistema');
      h += lista(
        (s.update
          ? fila({ id: 'actualizar', accion: 'actualizar', ico: 'flecha', t: `Instalar Umbral TV ${s.update.name}`, s: `Tienes la ${s.version}`, clase: 'alerta', fin: false })
          : fila({ id: 'buscar-act', accion: 'buscar-act', ico: 'actualizar', t: `Umbral TV ${s.version || ''}`.trim(), s: 'Al día · elige para buscar una versión nueva', fin: false })) +
        fila({ id: 'fecha', accion: 'android', dato: 'fecha', ico: 'reloj', t: 'Fecha y hora', s: 'Zona horaria y formato', fin: 'externa' }) +
        fila({ id: 'reiniciar', accion: 'reiniciar', ico: 'power', t: 'Reiniciar la tele',
          s: confirmar ? 'Presiona de nuevo para reiniciar' : aj.depuracion ? 'Se apaga y vuelve a prender' : 'Necesita el control por depuración',
          clase: confirmar ? 'alerta' : '', fin: false }) +
        fila({ id: 'android-todo', accion: 'android', dato: 'todo', ico: 'ajustes', t: 'Todos los ajustes de Android', fin: 'externa' })
      );
      h += seccion('Esta tele');
      h += '<dl class="aj-datos">' +
        `<div><dt>Modelo</dt><dd>${esc(aj.modelo || '—')}</dd></div>` +
        `<div><dt>Android</dt><dd>${esc(aj.android || '—')}</dd></div>` +
        `<div><dt>Control por depuración</dt><dd>${aj.depuracion ? 'Activo' : 'Apagado'}</dd></div>` +
        `<div><dt>Espacio</dt><dd>${alm.total ? `${gb(alm.libre)} libres de ${gb(alm.total)}` : '—'}</dd></div>` +
        '</dl>';
      if (alm.total) {
        const usado = Math.max(0, Math.min(100, Math.round((1 - Number(alm.libre) / Number(alm.total)) * 100)));
        h += `<div class="aj-barra ancha" role="meter" aria-label="Espacio usado" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${usado}"><i style="width:${usado}%"></i></div>`;
      }
      return h;
    }

    const PANTALLAS = {
      inicio: htmlInicio,
      wifi: htmlWifi,
      clave: htmlClave,
      bt: htmlBt,
      'bt-disp': htmlDisp,
      pantalla: htmlPantalla,
      apps: htmlApps,
      app: htmlApp,
      umbral: htmlUmbral,
      celular: htmlCelular,
      sistema: htmlSistema,
    };
    const SIN_REFRESCO = { clave: 1, apps: 1, app: 1 };

    /* ---------- datos ---------- */

    function cargar() {
      if (tiene('ajustes')) aj = parse(B.ajustes(), aj) || aj;
      const p = actual ? actual.p : '';
      if (p === 'wifi' && tiene('wifiRedes')) {
        redes = parse(B.wifiRedes(), []) || [];
        redesPorNombre = {};
        redes.forEach((r) => { redesPorNombre[r.ssid] = r; });
      }
      if ((p === 'inicio' || p === 'celular') && tiene('remoto')) remoto = parse(B.remoto(), {}) || {};
      revisarPendientes();
    }

    function buscarRedes() {
      ultimaBusqueda = Date.now();
      if (tiene('wifiBuscar')) B.wifiBuscar();
    }

    /** Conexión o vínculo pedidos: avisa cuando resultan o cuando se acaba el tiempo. */
    function revisarPendientes() {
      const ahora = Date.now();
      if (conectando) {
        const w = aj.wifi || {};
        if (w.conectada && w.ssid === conectando.ssid) {
          const fija = tiene('remoto') && (parse(B.remoto(), {}) || {}).fija;
          if (fija) toast(`Conectado a ${conectando.ssid}. El control del celular vuelve solo si el celular está en esta misma red.`, 5000);
          else toast(`Conectado a ${conectando.ssid}`);
          conectando = null;
        } else if (ahora > conectando.hasta) {
          toast(`No se pudo conectar a ${conectando.ssid}. Revisa la contraseña y vuelve a intentarlo.`, 6000);
          conectando = null;
        }
      }
      if (vinculando) {
        const vinc = (aj.bt && aj.bt.emparejados) || [];
        if (vinc.some((d) => d.mac === vinculando.mac)) {
          toast(`Listo: ${vinculando.nombre} quedó vinculado`);
          vinculando = null;
        } else if (ahora > vinculando.hasta) {
          vinculando = null;
        }
      }
    }

    /* ---------- dibujo y foco ---------- */

    function idEnfocado() {
      const a = document.activeElement;
      return a && cuerpo.contains(a) && a.dataset ? a.dataset.id || null : null;
    }

    function buscarId(id) {
      if (!id) return null;
      const el = cuerpo.querySelector(`[data-id="${CSS.escape(id)}"]`);
      return el && el.offsetParent !== null ? el : null;
    }

    function focoPorDefecto() {
      if (!actual) return null;
      const preferido = { inicio: 'wifi', clave: 'k1-0', pantalla: 'vol+' }[actual.p];
      const el = buscarId(preferido);
      if (el) return el;
      if (actual.p === 'pantalla') return cuerpo.querySelector('.f');
      // Lo primero de la lista (una red, un dispositivo...), no el interruptor de arriba
      return cuerpo.querySelector('.aj-lista .f') || cuerpo.querySelector('.f');
    }

    function pintar(nueva, focoId) {
      if (!actual || raiz.hidden) return;
      const html = PANTALLAS[actual.p]();
      if (!nueva && html === ultimoHtml) return;
      const id = focoId || idEnfocado() || ultimoId;
      const arriba = cuerpo.scrollTop;
      ultimoHtml = html;
      cuerpo.innerHTML = html;
      cuerpo.scrollTop = nueva ? 0 : arriba;
      const v = cuerpo.querySelector('.aj-valor');
      if (v) v.scrollLeft = v.scrollWidth;   // en una contraseña larga se ve el final
      if (ctx.alcance() !== raiz) return;    // hay una ventana encima (PIN, QR): el foco sigue ahí
      const el = (!nueva || focoId) && buscarId(id) ? buscarId(id) : focoPorDefecto();
      if (el) ctx.focus(el);
    }

    /** Hasta dónde correr el panel para que "el" quede a la vista. null: ya se ve. */
    function destino(el) {
      if (el === cuerpo.querySelector('.f')) return 0;
      const c = cuerpo.getBoundingClientRect();
      const r = el.getBoundingClientRect();
      const margen = c.height * 0.12;
      if (r.top < c.top + margen) return Math.max(0, cuerpo.scrollTop - (c.top + margen - r.top));
      if (r.bottom > c.bottom - margen) return cuerpo.scrollTop + r.bottom - (c.bottom - margen);
      return null;
    }

    /* ---------- navegación ---------- */

    function alEntrar(p) {
      if (p === 'wifi') buscarRedes();
      if (p === 'apps' && tiene('apps')) apps = parse(B.apps(), []) || [];
      if (p === 'clave' && tiene('tecladoActivo')) B.tecladoActivo(true);
      cargar();
    }

    function alSalir(p) {
      if (p === 'clave') {
        if (tiene('tecladoActivo')) B.tecladoActivo(false);
        clave = '';
        errorClave = '';
      }
    }

    function entrar(p, datos) {
      const destino = PANTALLAS[p] ? p : 'inicio';
      if (actual) {
        pila.push({ p: actual.p, datos: actual.datos, foco: idEnfocado() || ultimoId });
        alSalir(actual.p);
      }
      actual = { p: destino, datos: datos || null };
      ultimoId = null;
      alEntrar(destino);
      pintar(true);
    }

    function atras() {
      if (!actual) return false;
      alSalir(actual.p);
      if (!pila.length) {
        cerrar();
        return true;
      }
      const antes = pila.pop();
      actual = { p: antes.p, datos: antes.datos };
      ultimoId = antes.foco;
      if (actual.p === 'apps' && tiene('apps')) apps = parse(B.apps(), apps) || apps;
      cargar();
      pintar(true, antes.foco);
      return true;
    }

    function abrir(p) {
      if (st().locked) return;
      const destino = PANTALLAS[p] && p !== 'clave' && p !== 'bt-disp' && p !== 'app' ? p : 'inicio';
      if (actual) alSalir(actual.p);
      raiz.hidden = false;
      document.body.classList.add('con-ajustes');
      if (tiene('apps')) apps = parse(B.apps(), []) || [];
      pila = destino === 'inicio' ? [] : [{ p: 'inicio', datos: null, foco: destino }];
      actual = { p: destino, datos: null };
      ultimoId = null;
      alEntrar(destino);
      pintar(true);
      clearInterval(reloj);
      reloj = setInterval(cadaRato, 2000);
    }

    function cerrar() {
      if (raiz.hidden) return;
      if (actual) alSalir(actual.p);
      clearInterval(reloj);
      reloj = 0;
      if (ctx.PANEL && tiene('cerrarPanel')) {
        B.cerrarPanel();   // Android cierra el panel y vuelve a lo que se estaba viendo
        return;
      }
      raiz.hidden = true;
      document.body.classList.remove('con-ajustes');
      actual = null;
      pila = [];
      ultimoHtml = '';
      cuerpo.innerHTML = '';
      ctx.alCerrar();
    }

    function cadaRato() {
      if (!actual || raiz.hidden || document.hidden || SIN_REFRESCO[actual.p]) return;
      if (actual.p === 'wifi' && Date.now() - ultimaBusqueda > 30000) buscarRedes();   // Android limita las búsquedas
      cargar();
      pintar();
    }

    /* ---------- acciones ---------- */

    function prenderApagar(r, cual, mensaje) {
      const x = String(r);
      if (x === 'ok' || x === 'esperando') {
        toast(mensaje);
        setTimeout(() => { cargar(); pintar(); }, 1200);
      } else if (x === 'android') {
        toast('Esta tele no deja hacerlo desde Umbral: se abre en los ajustes de Android.', 4000);
        if (tiene('ajusteAndroid')) B.ajusteAndroid(cual);
      } else if (x === 'no') {
        toast('No se pudo cambiar');
      }
      // "dialogo": Android pregunta con su propia ventana
    }

    function elegirRed(ssid) {
      const r = redesPorNombre[ssid];
      if (!r) return;
      const w = aj.wifi || {};
      if (w.conectada && w.ssid === ssid) {
        toast(`Ya estás conectado a ${ssid}`);
        return;
      }
      if (r.seguridad === 'empresa' || aj.conectar === 'android') {
        if (r.seguridad === 'empresa') toast('Las redes de empresa se conectan en el Wi-Fi de Android', 4000);
        B.ajusteAndroid('wifi');
        return;
      }
      if (r.seguridad === 'abierta' || r.seguridad === 'owe') {
        pedirConexion(ssid, r.seguridad, '');
        return;
      }
      clave = '';
      errorClave = '';
      ver = false;
      mayus = false;
      simbolos = false;
      entrar('clave', { ssid, seguridad: r.seguridad });
    }

    function pedirConexion(ssid, seguridad, k) {
      const r = String(B.wifiConectar(ssid, seguridad, k));
      if (r === 'ok' || r === 'esperando') {
        conectando = { ssid, hasta: Date.now() + 25000 };
        if (actual && actual.p === 'clave') atras();
        else pintar();
        return;
      }
      if (r === 'android') {
        B.ajusteAndroid('wifi');
        return;
      }
      if (r.indexOf('error:') === 0) {
        errorClave = r.slice(6);
        if (actual && actual.p === 'clave') pintar();
        else toast(errorClave, 5000);
        return;
      }
      toast('No se pudo conectar');
    }

    function conectar() {
      if (!actual || actual.p !== 'clave') return;
      const r = actual.datos || {};
      const n = Array.from(clave).length;
      const minimo = r.seguridad === 'wep' ? 5 : 8;
      if (n < minimo) {
        errorClave = n ? `La contraseña tiene al menos ${minimo} caracteres` : 'Escribe la contraseña';
        pintar();
        return;
      }
      errorClave = '';
      pedirConexion(r.ssid, r.seguridad, clave);
    }

    function texto(v) {
      if (!escribiendo()) return;
      const s = String(v == null ? '' : v).replace(/[\r\n\t]/g, '');
      if (!s) return;
      clave = Array.from(clave + s).slice(0, MAX_CLAVE).join('');
      errorClave = '';
      pintar();
    }

    function borrar(n) {
      if (!escribiendo()) return;
      const l = Array.from(clave);
      l.splice(Math.max(0, l.length - Math.max(1, Number(n) || 1)));
      clave = l.join('');
      pintar();
    }

    const ACCIONES = {
      ir: (d) => entrar(d),
      atras: () => atras(),
      'wifi-onoff': () => {
        const on = !(aj.wifi && aj.wifi.on);
        prenderApagar(B.wifiEncender(on), 'wifi', on ? 'Prendiendo el Wi-Fi…' : 'Apagando el Wi-Fi…');
      },
      'bt-onoff': () => {
        const on = !(aj.bt && aj.bt.on);
        prenderApagar(B.btEncender(on), 'bt', on ? 'Prendiendo el Bluetooth…' : 'Apagando el Bluetooth…');
      },
      red: (d) => elegirRed(d),
      permiso: (d) => {
        if (String(B.pedirPermisos(d)) === 'depuracion') toast('Dando el permiso…');
      },
      ubicacion: () => {
        if (String(B.activarUbicacion()) === 'depuracion') toast('Activando la ubicación…');
      },
      android: (d) => {
        if (!yes(B.ajusteAndroid(d))) toast('Esta tele no tiene esa pantalla');
      },
      ver: () => { ver = !ver; pintar(); },
      mayus: () => { mayus = !mayus; pintar(); },
      simbolos: () => { simbolos = !simbolos; pintar(); },
      letra: (d) => texto(d),
      borrar: () => borrar(1),
      conectar: () => conectar(),
      'bt-buscar': () => {
        const r = String(B.btBuscar(true));
        if (r === 'permiso') B.pedirPermisos('bt');
        else if (r === 'apagado') toast('Prende el Bluetooth primero');
        else if (r !== 'ok') toast('Esta tele no pudo buscar dispositivos');
        cargar();
        pintar();
      },
      disp: (d) => {
        const disp = ((aj.bt && aj.bt.emparejados) || []).find((x) => x.mac === d);
        entrar('bt-disp', disp || { mac: d });
      },
      vincular: (d) => {
        const disp = ((aj.bt && aj.bt.cerca) || []).find((x) => x.mac === d) || { nombre: 'el dispositivo' };
        if (yes(B.btVincular(d))) {
          vinculando = { mac: d, nombre: disp.nombre, hasta: Date.now() + 40000 };
          toast(`Vinculando con ${disp.nombre}… si aparece un código, acéptalo`, 5000);
          pintar();
        } else {
          toast('No se pudo vincular. Revisa que esté en modo vincular y cerca de la tele.', 5000);
        }
      },
      olvidar: (d) => {
        if (String(B.btOlvidar(d)) === 'ok') {
          toast('Listo: dispositivo olvidado');
          atras();
        } else {
          B.ajusteAndroid('bt');
        }
      },
      vol: (d) => {
        const r = parse(B.volumen(Number(d)), null);
        if (r) aj.volumen = r;
        pintar();
      },
      vel: (d) => {
        if (!aj.depuracion) {
          toast('Para cambiar la velocidad, activa el control por depuración en el celular: Ajustes › Control de apps.', 6000);
          return;
        }
        if (yes(B.animaciones(d))) {
          aj.animaciones = d;
          toast(d === '0' ? 'Listo: la tele quedó sin animaciones' : d === '0.5' ? 'Listo: animaciones al doble de rápido' : 'Listo: animaciones normales');
          pintar();
        } else {
          toast('No se pudo cambiar la velocidad');
        }
      },
      afk: (d) => {
        B.setAfk(Number(d));
        ctx.leerEstado();
        pintar();
      },
      app: (d) => {
        const a = apps.find((x) => x.pkg === d);
        if (a) entrar('app', a);
      },
      'abrir-app': (d) => {
        if (!yes(B.launch(d))) toast('No se pudo abrir la app');
      },
      desinstalar: (d) => {
        if (!yes(B.desinstalar(d))) toast('Esta app no se puede desinstalar desde aquí');
      },
      nombre: () => B.editName(),
      pin: () => ctx.cambiarPin(),
      bloquear: () => ctx.bloquear(),
      'afk-ahora': () => {
        cerrar();
        ctx.afkAhora();
      },
      'inicio-tele': () => B.fixHome(),
      servicio: () => B.openAccessibility(),
      qr: () => ctx.abrirRemoto(),
      token: () => {
        B.nuevoToken();
        toast('Código nuevo: los celulares conectados tienen que escanearlo otra vez.', 4000);
        cargar();
        pintar();
      },
      actualizar: () => ctx.actualizar(),
      'buscar-act': () => {
        toast('Buscando una versión nueva…');
        B.checkUpdate();
      },
      reiniciar: () => {
        if (!aj.depuracion) {
          toast('Para reiniciar desde aquí, activa el control por depuración en el celular: Ajustes › Control de apps.', 6000);
          return;
        }
        if (reiniciarHasta < Date.now()) {
          reiniciarHasta = Date.now() + 4000;
          pintar();
          setTimeout(pintar, 4100);
          return;
        }
        reiniciarHasta = 0;
        if (yes(B.reiniciar())) toast('Reiniciando la tele…', 8000);
        else toast('No se pudo reiniciar');
      },
    };

    cuerpo.addEventListener('click', (e) => {
      const el = e.target.closest('[data-accion]');
      if (!el || !cuerpo.contains(el)) return;
      const fn = ACCIONES[el.dataset.accion];
      if (fn) fn(el.dataset.dato);
    });

    cuerpo.addEventListener('focusin', (e) => {
      const id = e.target && e.target.dataset ? e.target.dataset.id : null;
      if (id) ultimoId = id;
    });

    // Clic fuera del panel (en el navegador, con mouse): lo cierra.
    raiz.addEventListener('click', (e) => {
      if (e.target === raiz || e.target.classList.contains('aj-velo')) atras();
    });

    function escribiendo() {
      return !!actual && actual.p === 'clave' && !raiz.hidden;
    }

    return {
      abrir,
      cerrar,
      atras,
      texto,
      borrar,
      conectar,
      escribiendo,
      destino,
      caja: () => cuerpo,
      abierto: () => !raiz.hidden,
      elemento: () => raiz,
      contiene: (el) => !!el && cuerpo.contains(el),
      focoInicial: () => buscarId(ultimoId) || focoPorDefecto(),
      refrescar() {
        if (!actual || raiz.hidden) return;
        if (actual.p === 'apps' && tiene('apps')) apps = parse(B.apps(), apps) || apps;
        cargar();
        pintar();
      },
      /** Aviso de Android (por ejemplo, una conexión que falló). */
      aviso(t) {
        conectando = null;
        toast(t, 6000);
        pintar();
      },
    };
  }

  window.UmbralAjustes = { crear };
})();
