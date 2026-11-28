const mensaje = document.querySelector('#mensaje');
const indicador = document.querySelector('#indicador');
const estadoEc2 = document.querySelector('#estado-ec2');
const despliegue = document.querySelector('#despliegue');
const consultaSalud = document.querySelector('#consulta-salud');
const detalleConsulta = document.querySelector('#detalle-consulta');
const temporizador = document.querySelector('#temporizador');
const cuentaRegresiva = document.querySelector('#cuenta-regresiva');
const cuentaRegresivaPendiente = document.querySelector('#cuenta-regresiva-pendiente');
const notaTemporizador = document.querySelector('#nota-temporizador');
const repositorio = 'https://github.com/arell-dev/TrazaLab';
const formatoFecha = new Intl.DateTimeFormat('es-PE', {
  dateStyle: 'short',
  timeStyle: 'medium',
  timeZone: 'America/Lima'
});

let despliegueVisible;

function crearCampo(nombre, valor) {
  const campo = document.createElement('div');
  const etiqueta = document.createElement('dt');
  const contenido = document.createElement('dd');
  etiqueta.textContent = nombre;
  contenido.append(valor);
  campo.append(etiqueta, contenido);
  return campo;
}

function crearEnlace(texto, ruta) {
  const enlace = document.createElement('a');
  enlace.textContent = texto;
  enlace.href = repositorio + ruta;
  return enlace;
}

export function mostrarDespliegue(datos) {
  const clave = datos ? [datos.version, datos.fecha, datos.commit, datos.digest].join('|') : null;
  if (!despliegue.hidden && clave === despliegueVisible) {
    return;
  }

  despliegueVisible = clave;
  despliegue.hidden = false;
  const titulo = document.createElement('h2');
  titulo.textContent = 'Último despliegue verificado';

  if (!datos || !/^v\d+\.\d+\.\d+$/.test(datos.version || '') || !/^[a-f0-9]{40}$/.test(datos.commit || '') || !/^sha256:[a-f0-9]{64}$/.test(datos.digest || '') || Number.isNaN(Date.parse(datos.fecha))) {
    const nota = document.createElement('p');
    nota.className = 'nota';
    nota.textContent = 'Información no disponible.';
    despliegue.replaceChildren(titulo, nota);
    return;
  }

  const lista = document.createElement('dl');
  const fecha = document.createElement('time');
  fecha.dateTime = datos.fecha;
  fecha.textContent = formatoFecha.format(new Date(datos.fecha));
  lista.append(
    crearCampo('Versión', crearEnlace(datos.version, `/releases/tag/${datos.version}`)),
    crearCampo('Fecha (Lima)', fecha),
    crearCampo('Commit', crearEnlace(datos.commit, `/commit/${datos.commit}`)),
    crearCampo('Digest de imagen', datos.digest)
  );
  despliegue.replaceChildren(titulo, lista);
}

export function ocultarDespliegue() {
  despliegue.hidden = true;
  despliegue.replaceChildren();
}

export function mostrarConsulta(consulta) {
  consultaSalud.hidden = !consulta;
  if (!consulta) {
    detalleConsulta.replaceChildren();
    consultaSalud.open = false;
    return;
  }

  const campos = [
    crearCampo('Ruta', consulta.ruta),
    crearCampo('HTTP', consulta.codigoHttp == null ? 'Sin respuesta' : String(consulta.codigoHttp)),
    crearCampo('Duración', `${consulta.duracionMs} ms`),
    crearCampo('Respuesta', consulta.respuesta ? JSON.stringify(consulta.respuesta) : 'No disponible')
  ];
  if (consulta.motivo) {
    campos.push(crearCampo('Motivo', consulta.motivo));
  }
  detalleConsulta.replaceChildren(...campos);
}

export function mostrarEstadoEc2(estado) {
  estadoEc2.hidden = !estado;
  estadoEc2.textContent = estado ? `EC2 ${estado}` : '';
}

export function mostrarTemporizador(segundosRestantes, mensaje, estado = 'contando') {
  temporizador.hidden = false;
  temporizador.dataset.estado = estado;
  if (notaTemporizador.textContent !== mensaje) {
    notaTemporizador.textContent = mensaje;
  }

  const tieneLectura = Number.isSafeInteger(segundosRestantes) && segundosRestantes >= 0;
  cuentaRegresiva.hidden = !tieneLectura;
  cuentaRegresivaPendiente.hidden = tieneLectura;
  if (!tieneLectura) {
    return;
  }

  const minutos = Math.floor(segundosRestantes / 60);
  const segundos = segundosRestantes % 60;
  cuentaRegresiva.dateTime = `PT${minutos}M${segundos}S`;
  cuentaRegresiva.textContent = `${String(minutos).padStart(2, '0')}:${String(segundos).padStart(2, '0')}`;
}

export function ocultarTemporizador() {
  temporizador.hidden = true;
  temporizador.removeAttribute('data-estado');
  cuentaRegresiva.hidden = true;
  cuentaRegresivaPendiente.hidden = false;
  notaTemporizador.textContent = '';
}

export function mostrar(texto, estilo = 'espera', estado = 'En espera') {
  if (mensaje.textContent !== texto) {
    mensaje.textContent = texto;
  }
  indicador.dataset.estado = estilo;
  indicador.textContent = estado;
}
