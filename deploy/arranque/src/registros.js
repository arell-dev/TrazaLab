import { crearGestorSolicitudes } from './solicitudes.js';

const panel = document.querySelector('#panel-registros');
const abrirHistorial = document.querySelector('#abrir-historial');
const panelHistorial = document.querySelector('#panel-historial');
const fechaRegistros = document.querySelector('#fecha-registros');
const dias = document.querySelector('#dias');
const tituloEventos = document.querySelector('#titulo-eventos');
const terminal = document.querySelector('.terminal');
const eventos = document.querySelector('#eventos');
const notaRegistros = document.querySelector('#nota-registros');
const anteriores = document.querySelector('#historial-anterior');
const eventosAnteriores = document.querySelector('#eventos-anteriores');
const notaHistorial = document.querySelector('#nota-historial');
const cargar = document.querySelector('#cargar-registros');
const recientes = document.querySelector('#registros-recientes');
const zonaLima = 'America/Lima';
const formatoDia = new Intl.DateTimeFormat('es-PE', { dateStyle: 'full', timeZone: zonaLima });
const formatoHora = new Intl.DateTimeFormat('es-PE', { timeStyle: 'medium', timeZone: zonaLima, hourCycle: 'h23' });
const formatoClaveDia = new Intl.DateTimeFormat('en-CA', {
  timeZone: zonaLima,
  year: 'numeric',
  month: '2-digit',
  day: '2-digit'
});

function diaLima(fecha = new Date()) {
  const partes = formatoClaveDia.formatToParts(fecha);
  return ['year', 'month', 'day'].map(unidad => partes.find(parte => parte.type === unidad).value).join('-');
}

function describirDia(dia) {
  return formatoDia.format(new Date(`${dia}T12:00:00Z`));
}

function crearLinea(registro) {
  const item = document.createElement('li');
  const hora = document.createElement('time');
  const origen = document.createElement('span');
  const mensaje = document.createElement('span');
  hora.className = 'evento-hora';
  hora.dateTime = registro.fecha;
  hora.textContent = formatoHora.format(new Date(registro.fecha));
  origen.className = 'evento-origen';
  origen.textContent = registro.origen;
  if (typeof registro.comandoSsm === 'string') {
    const comando = document.createElement('span');
    comando.className = 'evento-comando';
    comando.textContent = registro.comandoSsm;
    origen.append(comando);
  }
  mensaje.className = 'evento-mensaje';
  mensaje.textContent = registro.mensaje;
  item.append(hora, origen, mensaje);
  return item;
}

export function crearVistaRegistros({ consultar, manejarErrorSesion }) {
  const solicitudes = crearGestorSolicitudes();
  const lineas = new Map();
  const historialAnterior = new Map();
  let dia;
  let cursor;
  let cargando = false;
  let consultandoAnteriores = false;
  let errorRegistros = false;
  let errorHistorial = false;
  let registrosVisibles = '';

  function cerrarMenu(devolverFoco = false) {
    panelHistorial.classList.remove('abierto');
    if (abrirHistorial.getAttribute('aria-expanded') === 'true') {
      abrirHistorial.setAttribute('aria-expanded', 'false');
      if (devolverFoco) {
        abrirHistorial.focus();
      }
    }
  }

  function actualizarLimites() {
    const hoy = diaLima();
    const inicio = new Date(`${hoy}T12:00:00Z`);
    inicio.setUTCDate(inicio.getUTCDate() - 29);
    fechaRegistros.min = inicio.toISOString().slice(0, 10);
    fechaRegistros.max = hoy;
    return hoy;
  }

  function pintarAnteriores() {
    const registros = historialAnterior.get(dia) ?? [];
    anteriores.hidden = registros.length === 0;
    eventosAnteriores.replaceChildren(...registros.map(crearLinea));
    notaHistorial.hidden = !errorHistorial;
    notaHistorial.textContent = errorHistorial ? 'No se pudo consultar el historial anterior.' : '';

    for (const boton of dias.children) {
      if (boton.dataset.dia === dia) {
        boton.setAttribute('aria-current', 'date');
      } else {
        boton.removeAttribute('aria-current');
      }
    }
  }

  function pintarEstado() {
    cargar.hidden = !cursor;
    cargar.setAttribute('aria-disabled', String(cargando));
    recientes.hidden = !consultandoAnteriores && !errorRegistros;
    recientes.textContent = errorRegistros ? 'Volver a intentar' : 'Volver a los recientes';
    recientes.setAttribute('aria-disabled', String(cargando));

    let nota = '';
    if (errorRegistros) {
      nota = 'No se pudieron actualizar los registros de este día.';
    } else if (cargando && lineas.size === 0) {
      nota = 'Consultando registros…';
    } else if (lineas.size === 0) {
      nota = cursor ? 'Hay más registros para consultar.' : 'No hay registros del servidor para este día.';
    } else if (consultandoAnteriores) {
      nota = 'Actualización automática en pausa mientras consultas páginas anteriores.';
    }
    if (notaRegistros.textContent !== nota) {
      notaRegistros.textContent = nota;
    }
  }

  async function actualizar(mas = false) {
    if (panel.hidden || cargando || (consultandoAnteriores && !mas)) {
      return;
    }

    cargando = true;
    const parametros = new URLSearchParams({ dia });
    if (mas && cursor) {
      parametros.set('cursor', cursor);
    }

    const cursorConsultado = cursor;
    pintarEstado();
    const resultado = await solicitudes.ejecutar(() => consultar(`/registros?${parametros}`));
    if (!resultado.vigente) {
      return;
    }

    cargando = false;
    if (manejarErrorSesion(resultado.error)) {
      return;
    }
    if (resultado.error || !Array.isArray(resultado.valor?.registros)) {
      errorRegistros = true;
      pintarEstado();
      return;
    }

    errorRegistros = false;
    consultandoAnteriores = mas;
    const siguienteCursor = resultado.valor.cursor;
    cursor = typeof siguienteCursor === 'string' && (!mas || siguienteCursor !== cursorConsultado) ? siguienteCursor : null;
    if (!mas) {
      lineas.clear();
    }
    for (const registro of resultado.valor.registros) {
      if (typeof registro?.id === 'string' && typeof registro.mensaje === 'string' && typeof registro.origen === 'string' && typeof registro.fecha === 'string' && !Number.isNaN(Date.parse(registro.fecha))) {
        lineas.set(registro.id, registro);
      }
    }
    const registros = [...lineas.values()].sort((primero, segundo) => Date.parse(segundo.fecha) - Date.parse(primero.fecha));
    const clave = registros.map(registro => registro.id).join('|');
    if (registrosVisibles !== clave) {
      registrosVisibles = clave;
      eventos.replaceChildren(...registros.map(crearLinea));
    }
    const focoEnCargar = document.activeElement === cargar;
    pintarEstado();
    if (cargar.hidden && focoEnCargar) {
      terminal.focus();
    }
  }

  function seleccionarDia(nuevoDia) {
    solicitudes.invalidar();
    dia = nuevoDia;
    fechaRegistros.value = dia;
    tituloEventos.textContent = describirDia(dia);
    cursor = null;
    cargando = false;
    consultandoAnteriores = false;
    errorRegistros = false;
    registrosVisibles = '';
    lineas.clear();
    eventos.replaceChildren();
    terminal.scrollTop = 0;
    anteriores.open = false;
    pintarAnteriores();
    return actualizar();
  }

  fechaRegistros.addEventListener('change', () => {
    actualizarLimites();
    if (fechaRegistros.validity.valid && fechaRegistros.value && fechaRegistros.value !== dia) {
      cerrarMenu(true);
      void seleccionarDia(fechaRegistros.value);
    } else {
      fechaRegistros.value = dia;
    }
  });
  abrirHistorial.addEventListener('click', () => {
    const abierto = panelHistorial.classList.toggle('abierto');
    abrirHistorial.setAttribute('aria-expanded', String(abierto));
    if (abierto) {
      fechaRegistros.focus();
    }
  });
  document.addEventListener('keydown', evento => {
    if (evento.key === 'Escape') {
      cerrarMenu(true);
    }
  });
  recientes.addEventListener('click', () => {
    if (!cargando) {
      consultandoAnteriores = false;
      terminal.scrollTop = 0;
      terminal.focus();
      void actualizar();
    }
  });
  cargar.addEventListener('click', () => {
    if (cursor) {
      void actualizar(true);
    }
  });

  return {
    actualizar() {
      const hoy = actualizarLimites();
      panel.hidden = false;
      if (!dia || dia < fechaRegistros.min) {
        return seleccionarDia(hoy);
      }
      if (dia === hoy || errorRegistros) {
        return actualizar();
      }
    },
    mostrarHistorial(registros) {
      errorHistorial = false;
      historialAnterior.clear();
      actualizarLimites();
      for (const registro of registros) {
        if (typeof registro?.mensaje !== 'string' || typeof registro.fecha !== 'string' || Number.isNaN(Date.parse(registro.fecha))) {
          continue;
        }
        const clave = diaLima(new Date(registro.fecha));
        if (clave < fechaRegistros.min || clave > fechaRegistros.max) {
          continue;
        }
        if (!historialAnterior.has(clave)) {
          historialAnterior.set(clave, []);
        }
        historialAnterior.get(clave).push({ ...registro, origen: 'Historial' });
      }
      const fechas = [...historialAnterior.keys()].sort().reverse();
      if (fechas.join('|') !== [...dias.children].map(boton => boton.dataset.dia).join('|')) {
        dias.replaceChildren(...fechas.map(fecha => {
          const boton = document.createElement('button');
          boton.type = 'button';
          boton.dataset.dia = fecha;
          boton.textContent = describirDia(fecha);
          boton.addEventListener('click', () => {
            cerrarMenu(true);
            void seleccionarDia(fecha);
          });
          return boton;
        }));
      }
      dias.hidden = fechas.length === 0;
      pintarAnteriores();
    },
    mostrarErrorHistorial() {
      errorHistorial = true;
      pintarAnteriores();
    },
    ocultar() {
      solicitudes.invalidar();
      panel.hidden = true;
      cerrarMenu();
      cargando = false;
      dia = undefined;
      historialAnterior.clear();
      lineas.clear();
      dias.replaceChildren();
      eventos.replaceChildren();
      eventosAnteriores.replaceChildren();
    }
  };
}
