import { InMemoryWebStorage, UserManager, WebStorageStateStore } from 'oidc-client-ts';
import { mostrar, mostrarConsulta, mostrarDespliegue, mostrarEstadoEc2, mostrarRespaldo, mostrarTemporizador, ocultarDespliegue, ocultarRespaldo, ocultarTemporizador } from './consola.js';
import { crearVistaRegistros } from './registros.js';
import { consultar, crearGestorSolicitudes } from './solicitudes.js';
import './estilos.css';

const ingresar = document.querySelector('#ingresar');
const encender = document.querySelector('#encender');
const verificar = document.querySelector('#verificar');
const abrir = document.querySelector('#abrir');
const salir = document.querySelector('#salir');
let usuario;
let temporizador;
let inicioEspera;
let estadoServidor;
let temporizadorSincronizacion;
let intervaloCuenta;
let lecturaTemporizador;
let sincronizadoEn;
let ultimoTiempoInactivo;
let mensajeActividadHasta = 0;
const solicitudes = crearGestorSolicitudes();
const solicitudesHistorial = crearGestorSolicitudes();
const solicitudesTemporizador = crearGestorSolicitudes();
let vistaRegistros;

function detenerTemporizador(ocultar = true) {
  clearTimeout(temporizadorSincronizacion);
  temporizadorSincronizacion = undefined;
  clearInterval(intervaloCuenta);
  intervaloCuenta = undefined;
  solicitudesTemporizador.invalidar();
  lecturaTemporizador = undefined;
  sincronizadoEn = undefined;
  ultimoTiempoInactivo = undefined;
  mensajeActividadHasta = 0;
  if (ocultar) {
    ocultarTemporizador();
  }
}

function direccionSegura(valor, dominio) {
  const url = new URL(valor);
  if (url.protocol !== 'https:' || !url.hostname.endsWith(dominio) || url.username || url.password || url.port || url.search || url.hash) {
    throw new Error('Dirección inválida');
  }
  return url;
}

async function cargarConfiguracion() {
  const respuesta = await fetch('/config.json', { cache: 'no-store' });
  if (!respuesta.ok || !respuesta.headers.get('content-type')?.includes('application/json')) {
    throw new Error('Configuración pendiente');
  }
  const config = await respuesta.json();
  if (!/^us-east-2_[A-Za-z0-9]+$/.test(config.userPoolId || '') || !/^[a-z0-9]+$/.test(config.clientId || '')) {
    throw new Error('Configuración inválida');
  }
  const api = direccionSegura(config.apiUrl, '.execute-api.us-east-2.amazonaws.com');
  const aplicacion = direccionSegura(config.aplicacionUrl, '.cloudfront.net');
  const cognito = direccionSegura(config.cognitoUrl, '.auth.us-east-2.amazoncognito.com');
  if (api.pathname !== '/' || cognito.pathname !== '/' || aplicacion.pathname !== '/usuarios/login') {
    throw new Error('Ruta de configuración inválida');
  }
  if (location.protocol !== 'https:') {
    throw new Error('Se requiere HTTPS');
  }
  return { ...config, api, aplicacion, cognito };
}

function estadoVisual({ estado, instancia, consulta }) {
  const anterior = estadoServidor;
  estadoServidor = estado;
  mostrarEstadoEc2(instancia);
  mostrarConsulta(consulta);
  const estados = {
    detenida: ['Detenido', 'Puedes solicitar el encendido.', 'El reloj se inicia cuando TrazaLab vuelve a estar disponible.'],
    iniciando: ['Iniciando', 'AWS está encendiendo la instancia.', 'Esperando el arranque del servidor.'],
    comprobando: ['Comprobando', 'Esperando la confirmación de la aplicación y su base de datos.', 'Esperando una lectura del reloj del servidor.'],
    disponible: ['Disponible', 'TrazaLab y PostgreSQL respondieron correctamente.'],
    deteniendo: ['Deteniendo', 'AWS está deteniendo la instancia.', 'El servidor ya está en proceso de apagado.'],
    'no disponible': ['Atención', 'No se pudo confirmar el estado del servidor. Inténtalo de nuevo.', 'No se pudo confirmar el reloj del servidor.']
  };
  const reconocido = Object.hasOwn(estados, estado) ? estado : 'no disponible';
  const [titulo, descripcion, nota] = estados[reconocido];
  if (reconocido !== 'disponible') {
    detenerTemporizador(false);
    mostrarTemporizador(null, nota, reconocido === 'no disponible' ? 'error' : 'espera');
  } else if (anterior !== 'disponible') {
    mostrarTemporizador(null, 'Consultando el reloj del servidor…', 'espera');
  }
  const estilo = reconocido === 'no disponible' ? 'error' : reconocido;
  mostrar(descripcion, estilo, titulo);
  encender.hidden = estado !== 'detenida';
  abrir.hidden = estado !== 'disponible';
}

function limpiarSesion() {
  clearTimeout(temporizador);
  usuario = undefined;
  estadoServidor = undefined;
  detenerTemporizador();
  solicitudes.invalidar();
  solicitudesHistorial.invalidar();
  vistaRegistros.ocultar();
  ocultarDespliegue();
  ocultarRespaldo();
  mostrarEstadoEc2();
  mostrarConsulta();
  abrir.hidden = true;
  encender.hidden = true;
  verificar.hidden = true;
}

function manejarErrorSesion(error) {
  const vencida = error?.message === 'Sesión vencida';
  if (!vencida && error?.message !== 'Acceso no autorizado') {
    return false;
  }

  limpiarSesion();
  ingresar.hidden = false;
  salir.hidden = false;
  const texto = vencida
    ? 'La sesión venció. Inicia sesión nuevamente.'
    : 'No se pudo autorizar el acceso. Vuelve a iniciar sesión o consulta al responsable de las cuentas.';
  mostrar(texto, 'error', 'Atención');
  return true;
}

function mostrarError(texto, error) {
  if (!manejarErrorSesion(error)) {
    mostrar(texto, 'error', 'Atención');
  }
}

async function iniciar() {
  const config = await cargarConfiguracion();
  let renovacionSesion;
  let ultimaCargaHistorial = 0;
  const manager = new UserManager({
    authority: `https://cognito-idp.us-east-2.amazonaws.com/${config.userPoolId}`,
    client_id: config.clientId,
    redirect_uri: `${location.origin}${location.pathname}`,
    response_type: 'code',
    scope: 'openid trazalab/iniciar',
    automaticSilentRenew: false,
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    stateStore: new WebStorageStateStore({ store: window.sessionStorage })
  });

  async function consultarConSesion(ruta, metodo = 'GET') {
    if (usuario?.expired && usuario.refresh_token) {
      const sesion = usuario;
      renovacionSesion ??= manager.signinSilent({ silentRequestTimeoutInSeconds: 10 })
        .catch(() => {
          throw new Error('Sesión vencida');
        })
        .finally(() => {
          renovacionSesion = undefined;
        });
      const renovada = await renovacionSesion;
      if (usuario === sesion) {
        usuario = renovada;
      }
    }
    return consultar(config.api, ruta, metodo, usuario);
  }

  vistaRegistros = crearVistaRegistros({ consultar: consultarConSesion, manejarErrorSesion });
  abrir.href = config.aplicacion.href;
  if (location.search) {
    const callback = location.href;
    history.replaceState(null, '', location.pathname);
    usuario = await manager.signinRedirectCallback(callback);
  }
  if (!usuario) {
    mostrar('Inicia sesión para consultar el estado y operar el servidor.', 'espera', 'Sin conexión');
    ingresar.hidden = false;
  } else {
    salir.hidden = false;
    verificar.hidden = false;
    mostrarTemporizador(null, 'Consultando el estado del servidor…', 'espera');
  }
  ingresar.addEventListener('click', async () => {
    ingresar.disabled = true;
    try {
      await manager.removeUser();
      await manager.signinRedirect();
    } catch {
      ingresar.disabled = false;
      mostrar('No se pudo abrir el inicio de sesión.');
    }
  });
  encender.addEventListener('click', async () => {
    encender.disabled = true;
    verificar.disabled = true;
    clearTimeout(temporizador);
    try {
      const respuesta = await solicitudes.ejecutar(() => consultarConSesion('/iniciar', 'POST'));
      if (!respuesta.vigente) {
        return;
      }
      if (respuesta.error) {
        mostrarError('No se pudo solicitar el encendido.', respuesta.error);
        programarActualizacion(5000);
        return;
      }
      estadoVisual(respuesta.valor ?? {});
      inicioEspera = Date.now();
      await actualizar(true);
    } finally {
      encender.disabled = false;
      verificar.disabled = false;
    }
  });
  verificar.addEventListener('click', async () => {
    verificar.disabled = true;
    try {
      inicioEspera = Date.now();
      await actualizar(true);
    } catch (error) {
      mostrarError('No se pudo comprobar la disponibilidad.', error);
    } finally {
      verificar.disabled = false;
    }
  });
  salir.addEventListener('click', async () => {
    limpiarSesion();
    await manager.removeUser();
    const url = new URL('/logout', config.cognito);
    url.searchParams.set('client_id', config.clientId);
    url.searchParams.set('logout_uri', `${location.origin}${location.pathname}`);
    location.assign(url.href);
  });

  async function actualizarHistorial() {
    ultimaCargaHistorial = Date.now();
    const respuesta = await solicitudesHistorial.ejecutar(() => consultarConSesion('/historial'));
    if (!respuesta.vigente) {
      return;
    }
    if (manejarErrorSesion(respuesta.error)) {
      return;
    }
    if (respuesta.error || !Array.isArray(respuesta.valor?.eventos)) {
      vistaRegistros.mostrarErrorHistorial();
      mostrarRespaldo(null);
      return;
    }
    vistaRegistros.mostrarHistorial(respuesta.valor.eventos);
    mostrarDespliegue(respuesta.valor.despliegue);
    mostrarRespaldo(respuesta.valor.respaldo);
  }

  function pintarTemporizador() {
    if (!lecturaTemporizador) {
      return;
    }

    let segundosRestantes = null;
    let mensaje = 'La actividad autenticada en TrazaLab reinicia el contador.';
    let estado = 'contando';

    if (lecturaTemporizador.drenando) {
      segundosRestantes = 0;
      mensaje = 'Se alcanzó el umbral y el servidor está preparando el apagado seguro.';
      estado = 'preparando';
    } else if (lecturaTemporizador.solicitudActiva) {
      mensaje = 'Hay actividad en curso; el apagado espera a que termine.';
      estado = 'actividad';
    } else {
      const transcurrido = Math.floor((performance.now() - sincronizadoEn) / 1000);
      segundosRestantes = Math.max(0, lecturaTemporizador.segundosRestantes - transcurrido);

      if (segundosRestantes === 0) {
        mensaje = 'Se alcanzó el umbral. El servidor revisa el apagado cada cinco minutos.';
        estado = 'vencido';
      } else if (performance.now() < mensajeActividadHasta) {
        mensaje = 'TrazaLab reinició el contador de inactividad.';
      }
    }

    mostrarTemporizador(segundosRestantes, mensaje, estado);
  }

  function programarSincronizacionTemporizador(demora = 60000) {
    clearTimeout(temporizadorSincronizacion);

    if (!usuario || estadoServidor !== 'disponible' || document.visibilityState === 'hidden') {
      return;
    }

    temporizadorSincronizacion = setTimeout(() => sincronizarTemporizador().catch((error) => mostrarError('No se pudo sincronizar el temporizador.', error)), demora);
  }

  async function sincronizarTemporizador() {
    clearTimeout(temporizadorSincronizacion);

    if (!usuario || estadoServidor !== 'disponible' || document.visibilityState === 'hidden') {
      return;
    }

    const respuesta = await solicitudesTemporizador.ejecutar(() => consultarConSesion('/temporizador'));

    if (!respuesta.vigente) {
      return;
    }

    if (manejarErrorSesion(respuesta.error)) {
      return;
    }

    const datos = respuesta.valor?.temporizador;
    const lecturaValida = datos && datos.umbralSegundos === 1800
      && Number.isSafeInteger(datos.segundosRestantes) && datos.segundosRestantes >= 0 && datos.segundosRestantes <= datos.umbralSegundos
      && Number.isSafeInteger(datos.inactividadNanos) && datos.inactividadNanos >= 0
      && typeof datos.solicitudActiva === 'boolean' && typeof datos.drenando === 'boolean';

    if (!lecturaValida) {
      clearInterval(intervaloCuenta);
      intervaloCuenta = undefined;
      lecturaTemporizador = undefined;
      mostrarTemporizador(null, 'No se pudo sincronizar el reloj de actividad del servidor.', 'error');
      programarSincronizacionTemporizador();
      return;
    }

    const ahora = performance.now();
    if (ultimoTiempoInactivo !== undefined && !datos.solicitudActiva && datos.inactividadNanos < ultimoTiempoInactivo) {
      mensajeActividadHasta = ahora + 5000;
    }

    lecturaTemporizador = datos;
    sincronizadoEn = ahora;
    ultimoTiempoInactivo = datos.inactividadNanos;
    intervaloCuenta ??= setInterval(pintarTemporizador, 1000);
    pintarTemporizador();
    programarSincronizacionTemporizador(datos.solicitudActiva ? 10000 : 60000);
  }

  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') {
      clearTimeout(temporizador);
      clearTimeout(temporizadorSincronizacion);
      temporizadorSincronizacion = undefined;
      clearInterval(intervaloCuenta);
      intervaloCuenta = undefined;
      solicitudesTemporizador.invalidar();
    } else if (usuario) {
      void actualizar();
      void sincronizarTemporizador();
    }
  });

  function programarActualizacion(demora) {
    if (usuario && document.visibilityState !== 'hidden') {
      temporizador = setTimeout(() => void actualizar(), demora);
    }
  }

  async function actualizar(forzarHistorial = false) {
    clearTimeout(temporizador);
    const respuesta = await solicitudes.ejecutar(() => consultarConSesion('/estado'));
    if (!respuesta.vigente) {
      return;
    }
    if (respuesta.error) {
      estadoVisual({ estado: 'no disponible' });
      mostrarError('No se pudo comprobar la disponibilidad.', respuesta.error);
      if (usuario) {
        void vistaRegistros.actualizar();
        programarActualizacion(30000);
      }
      return;
    }
    const resultado = respuesta.valor ?? {};
    const estabaDisponible = estadoServidor === 'disponible';
    estadoVisual(resultado);
    void vistaRegistros.actualizar();
    if (forzarHistorial || Date.now() - ultimaCargaHistorial >= 60000) {
      void actualizarHistorial();
    }
    if (resultado.estado === 'disponible' && (!estabaDisponible || forzarHistorial)) {
      void sincronizarTemporizador();
    }
    if (['iniciando', 'comprobando', 'deteniendo'].includes(resultado.estado)) {
      inicioEspera ||= Date.now();
      programarActualizacion(Date.now() - inicioEspera < 300000 ? 5000 : 30000);
    } else {
      inicioEspera = undefined;
      programarActualizacion(30000);
    }
  }

  if (usuario) {
    try {
      await actualizar();
    } catch (error) {
      mostrarError('La sesión inició, pero no se pudo consultar el estado. Puedes volver a intentarlo.', error);
    }
  }
}

iniciar().catch((error) => {
  if (['Configuración pendiente', 'Configuración inválida', 'Ruta de configuración inválida', 'Dirección inválida'].includes(error.message)) {
    mostrar('Configuración pendiente. El panel todavía no está conectado al servicio de inicio.', 'error');
  } else if (error.message === 'Se requiere HTTPS') {
    mostrar('Se requiere una conexión HTTPS para iniciar sesión.', 'error');
  } else {
    mostrar('No se pudo iniciar el panel. Comprueba la conexión o vuelve a intentarlo.', 'error');
  }
});
