import { mostrarAviso } from '../componentes/avisos.js';
import { limpiarErrorCampo, mostrarErrorCampo } from '../componentes/validacion-formularios.js';
import { iniciarSelectorEquipoModal } from '../componentes/selector-equipo-modal.js';
import { iniciarSelectorUbicacionModal } from '../componentes/selector-ubicacion-modal.js';

const panel = document.querySelector('[data-seguridad]');

if (panel) {
  iniciarSeguridad(panel);
}

function iniciarSeguridad(panel) {
  const dialogo = panel.parentElement.querySelector('[data-dialogo-confirmacion]');
  const tituloDialogo = dialogo.querySelector('[data-dialogo-titulo]');
  const descripcionDialogo = dialogo.querySelector('[data-dialogo-descripcion]');
  const mensajeDialogo = dialogo.querySelector('[data-dialogo-mensaje]');
  const botonEjecutar = dialogo.querySelector('[data-ejecutar-accion]');
  const iconoDialogo = dialogo.querySelector('[data-dialogo-icono]');
  const encabezadoAjustes = panel.querySelector('[data-ajustes-heading]');
  const descripcionAjustes = panel.querySelector('[data-ajustes-summary]');
  const menuAjustes = panel.querySelector('#ajustesDrawer');
  const botonMenuAjustes = panel.querySelector('[data-abrir-menu-ajustes]');
  const token = panel.querySelector('[data-token-valor]');
  const botonMostrarToken = panel.querySelector('[data-mostrar-token]');
  const contenedorToken = panel.querySelector('[data-token-contenedor]');
  const formularioMonitor = panel.querySelector('[data-formulario-monitor]');
  const formularioAltaMonitor = panel.querySelector('[data-formulario-alta-monitor]');
  const selectorUbicacionAlta = panel.querySelector('[data-dialogo-ubicacion-alta]');
  const campoUbicacionAlta = formularioAltaMonitor?.querySelector('[data-ubicacion-alta-id]');
  const botonUbicacionAlta = panel.querySelector('[data-abrir-ubicacion]');
  const etiquetaUbicacionAlta = panel.querySelector('[data-ubicacion-alta-etiqueta]');
  const resumenUbicacionAlta = panel.querySelector('[data-ubicacion-alta-resumen]');
  const quitarUbicacionAlta = panel.querySelector('[data-quitar-ubicacion]');
  const codigoEquipoMonitor = formularioMonitor?.querySelector('[name="codigoQr"]');
  const activadorEquipoMonitor = formularioMonitor?.querySelector('[data-abrir-equipo]');
  const dialogoEquipoMonitor = panel.querySelector('[data-dialogo-equipo-monitor]');
  const errorEquipoMonitor = formularioMonitor?.querySelector('[data-error-campo="boton-equipo-monitor"]');
  let accionPendiente;
  let ocupado = false;
  let tokenActual = '';
  let tokenVence = 0;
  let temporizadorToken;
  const temporizadoresCodigos = new Map();
  const consultasCodigos = new Map();

  if (codigoEquipoMonitor && activadorEquipoMonitor && dialogoEquipoMonitor) {
    iniciarSelectorEquipoModal({
      codigoQr: codigoEquipoMonitor,
      activador: activadorEquipoMonitor,
      dialogo: dialogoEquipoMonitor
    }, limpiarErrorEquipo);
  }

  let ubicacionAlta;
  if (selectorUbicacionAlta && campoUbicacionAlta && botonUbicacionAlta && etiquetaUbicacionAlta && resumenUbicacionAlta && quitarUbicacionAlta) {
    ubicacionAlta = iniciarSelectorUbicacionModal({
      activador: botonUbicacionAlta,
      dialogo: selectorUbicacionAlta,
      campoId: campoUbicacionAlta,
      etiqueta: etiquetaUbicacionAlta,
      resumen: resumenUbicacionAlta,
      quitar: quitarUbicacionAlta
    });
  }

  if (menuAjustes && botonMenuAjustes) {
    menuAjustes.addEventListener('show.bs.offcanvas', () => {
      botonMenuAjustes.setAttribute('aria-expanded', 'true');
    });
    menuAjustes.addEventListener('hidden.bs.offcanvas', () => {
      botonMenuAjustes.setAttribute('aria-expanded', 'false');
      if (window.matchMedia('(max-width: 991.98px)').matches) {
        botonMenuAjustes.focus();
      }
    });
  }

  for (const boton of panel.querySelectorAll('[data-confirmar]')) {
    boton.addEventListener('click', () => {
      const accion = accionDesdeBoton(boton);
      if (accion.tipo === 'revocar-instalacion' && !accion.codigoQr) {
        mostrarErrorEquipo('Selecciona un equipo antes de revocar el monitor.');
        return;
      }
      abrirConfirmacion(accion);
    });
  }

  for (const pestana of panel.querySelectorAll('[role="tab"][data-ajustes-titulo]')) {
    pestana.addEventListener('click', () => {
      encabezadoAjustes.textContent = pestana.dataset.ajustesTitulo;
      descripcionAjustes.textContent = pestana.dataset.ajustesDescripcion;
      if (pestana.dataset.bsTarget !== '#contenido-api') {
        ocultarToken();
      }
      if (pestana.dataset.bsTarget !== '#contenido-monitor') {
        ocultarCodigos();
      }
      if (menuAjustes?.classList.contains('show') && window.bootstrap?.Offcanvas) {
        window.bootstrap.Offcanvas.getInstance(menuAjustes)?.hide();
      }
    });
  }

  panel.querySelector('[data-abrir-verificacion]')?.addEventListener('click', () => {
    abrirConfirmacion({ tipo: 'verificar', etiqueta: 'Verificar identidad' });
  });

  formularioMonitor?.addEventListener('submit', evento => {
    evento.preventDefault();
    const codigoQr = codigoEquipoMonitor.value.trim();
    if (!codigoQr) {
      mostrarErrorEquipo('Selecciona un equipo para generar el código de instalación.');
      return;
    }
    limpiarErrorEquipo();
    abrirConfirmacion({
      tipo: 'generar-instalacion',
      codigoQr
    });
  });

  formularioAltaMonitor?.addEventListener('submit', evento => {
    evento.preventDefault();
    if (!campoUbicacionAlta.value) {
      botonUbicacionAlta.focus();
      selectorUbicacionAlta.showModal();
      selectorUbicacionAlta.querySelector('[data-ubicacion-torre]').focus();
      return;
    }
    abrirConfirmacion({
      tipo: 'autorizar-alta-monitor',
      ubicacionId: Number(campoUbicacionAlta.value),
      aula: [resumenUbicacionAlta.textContent.trim(), etiquetaUbicacionAlta.textContent.trim()].join(' · ')
    });
  });

  panel.querySelector('[data-registrar-llave]')?.addEventListener('submit', evento => {
    evento.preventDefault();
    const formulario = evento.currentTarget;
    operar(evento.submitter ?? formulario.querySelector('button'), async () => {
      comprobarNavegador();
      const datos = new FormData(formulario);
      const opciones = await enviar('webauthn/registro/opciones', { codigo: datos.get('codigo') });
      const publicKey = PublicKeyCredential.parseCreationOptionsFromJSON?.(opciones) ?? opcionesBinarias(opciones);
      const llave = await navigator.credentials.create({ publicKey });
      const respuesta = await enviar('webauthn/registro/verificar', {
        credencial: credencialJson(llave),
        etiqueta: datos.get('etiqueta')
      });
      if (respuesta.sesionIniciada) {
        window.location.replace(panel.dataset.inicio);
        return;
      }
      mostrarAviso('Passkey agregada.');
      window.location.reload();
    });
  });

  botonEjecutar.addEventListener('click', () => operar(botonEjecutar, ejecutarAccionPendiente));

  for (const boton of panel.querySelectorAll('[data-copiar-token]')) {
    boton.addEventListener('click', () => {
      if (Date.now() >= tokenVence) {
        caducarToken();
        return;
      }
      copiarTexto(tokenActual, boton);
    });
  }

  botonMostrarToken?.addEventListener('click', () => {
    if (!tokenActual) {
      return;
    }
    alternarVisibilidadSecreto(botonMostrarToken, token, 'token');
  });

  for (const boton of panel.querySelectorAll('[data-copiar-codigo]')) {
    boton.addEventListener('click', () => {
      const emision = boton.closest('.seguridad-codigo').dataset.emision;
      const datos = temporizadoresCodigos.get(emision);
      copiarTexto(datos?.codigo, boton);
    });
  }

  for (const boton of panel.querySelectorAll('[data-mostrar-codigo]')) {
    boton.addEventListener('click', () => {
      const contenedor = boton.closest('.seguridad-codigo');
      const datos = temporizadoresCodigos.get(contenedor.dataset.emision);
      if (!datos?.codigo) {
        return;
      }
      alternarVisibilidadSecreto(boton, datos.input, 'código');
    });
  }

  dialogo.addEventListener('close', () => {
    accionPendiente = null;
    dialogo.returnValue = '';
    botonEjecutar.disabled = false;
    botonEjecutar.textContent = 'Confirmar y continuar';
    mensajeDialogo.hidden = true;
    mensajeDialogo.textContent = '';
  });

  document.addEventListener('visibilitychange', () => {
    if (document.hidden) {
      detenerTemporizadoresCodigos();
      ocultarSecretos();
      return;
    }
    caducarToken();
    iniciarTemporizadoresCodigos();
    for (const emisionId of temporizadoresCodigos.keys()) {
      consultarEstadoCodigo(emisionId);
    }
  });

  window.addEventListener('blur', ocultarSecretos);

  window.addEventListener('online', () => {
    for (const emisionId of temporizadoresCodigos.keys()) {
      consultarEstadoCodigo(emisionId);
    }
  });

  iniciarTemporizadoresCodigos();

  function abrirConfirmacion(accion) {
    accionPendiente = accion;
    tituloDialogo.textContent = tituloAccion(accion);
    descripcionDialogo.textContent = descripcionAccion(accion);
    mensajeDialogo.hidden = true;
    mensajeDialogo.textContent = '';
    const destructiva = accionDestructiva(accion.tipo);
    botonEjecutar.classList.toggle('btn-danger', destructiva);
    botonEjecutar.classList.toggle('btn-primary', !destructiva);
    iconoDialogo.classList.toggle('seguridad-dialogo__icono--danger', destructiva);
    botonEjecutar.textContent = accion.tipo === 'verificar'
      ? 'Verificar con passkey'
      : panel.dataset.verificacionReciente === 'true'
        ? textoBotonConfirmacion(accion)
        : 'Verificar y continuar';
    dialogo.showModal();
  }

  async function ejecutarAccionPendiente() {
    if (!accionPendiente) {
      return;
    }
    if (accionPendiente.tipo === 'verificar') {
      await verificarPasskey();
      panel.dataset.verificacionReciente = 'true';
      dialogo.close('completado');
      mostrarAviso('Identidad verificada.');
      return;
    }

    if (panel.dataset.verificacionReciente === 'true') {
      try {
        await ejecutarAccion(accionPendiente);
        return;
      } catch (error) {
        if (error.codigo !== 'REAUTENTICACION_REQUERIDA') {
          throw error;
        }
      }
    }

    if (panel.dataset.tieneLlaves !== 'true') {
      throw new Error('Registra una passkey en Seguridad para confirmar esta acción.');
    }

    botonEjecutar.textContent = 'Verifica tu identidad…';
    await verificarPasskey();
    panel.dataset.verificacionReciente = 'true';
    botonEjecutar.textContent = 'Continuando…';
    await ejecutarAccion(accionPendiente);
  }

  async function ejecutarAccion(accion) {
    if (accion.tipo === 'emitir-token') {
      const respuesta = await enviar('tokens');
      window.clearTimeout(temporizadorToken);
      tokenActual = respuesta.token;
      tokenVence = Date.now() + respuesta.expiraEn * 1000;
      token.value = tokenActual;
      token.type = 'password';
      restablecerBotonSecreto(botonMostrarToken, 'token');
      contenedorToken.hidden = false;
      temporizadorToken = window.setTimeout(caducarToken, respuesta.expiraEn * 1000);
      cerrarConResultado('Token generado.');
      return;
    }

    if (accion.tipo === 'generar-consola' || accion.tipo === 'generar-instalacion') {
      const ruta = accion.tipo === 'generar-consola' ? 'monitor/codigo' : 'monitor/instalaciones';
      const cuerpo = accion.tipo === 'generar-instalacion' ? { codigoQr: accion.codigoQr } : null;
      const respuesta = await enviar(ruta, cuerpo);
      mostrarCodigo(accion.tipo, respuesta);
      cerrarConResultado(accion.tipo === 'generar-consola' ? 'Código de consola generado. Pégalo al ejecutar trazalab.' : 'Código para vincular la PC generado.');
      return;
    }

    if (accion.tipo === 'autorizar-alta-monitor') {
      const respuesta = await enviar('monitor/altas', { ubicacionId: accion.ubicacionId });
      mostrarCodigo('generar-instalacion', respuesta);
      panel.querySelector('[data-codigo-instalacion] [data-estado-codigo]').textContent = `Autorización emitida para ${accion.aula}.`;
      cerrarConResultado(`Alta de PC autorizada para ${accion.aula}. Pega el código en Vincular TrazaLab Monitor.`);
      formularioAltaMonitor.reset();
      ubicacionAlta?.limpiar();
      return;
    }

    if (accion.tipo === 'revocar-instalacion') {
      await enviar('monitor/instalaciones/revocar', { codigoQr: accion.codigoQr });
      const emision = panel.querySelector('[data-codigo-instalacion]').dataset.emision;
      const codigo = temporizadoresCodigos.get(emision);
      if (codigo) {
        mostrarEstadoCodigo('instalacion', 'REVOCADO', codigo);
      }
      cerrarConResultado('Instalación revocada.');
      return;
    }

    if (accion.tipo === 'retirar-llave') {
      await enviar('llaves/retirar', { id: accion.id });
      dialogo.close('completado');
      document.activeElement?.blur();
      document.querySelector(`[data-retirar-llave="${CSS.escape(accion.id)}"]`)?.closest('li')?.remove();
      mostrarAviso('Passkey retirada.');
      return;
    }

    if (accion.tipo === 'revocar-sesion' || accion.tipo === 'revocar-sesion-monitor') {
      const ruta = accion.tipo === 'revocar-sesion'
        ? `sesiones/${encodeURIComponent(accion.id)}/revocar`
        : `monitor/sesiones/${encodeURIComponent(accion.id)}/revocar`;
      const respuesta = await enviar(ruta);
      dialogo.close('completado');
      if (accion.tipo === 'revocar-sesion' && respuesta?.sesionActual) {
        window.location.assign('/usuarios/login?salio');
        return;
      }
      panel.querySelector(`[data-sesion${accion.tipo === 'revocar-sesion' ? '' : '-monitor'}="${CSS.escape(accion.id)}"]`)?.remove();
      mostrarAviso('Sesión revocada.');
    }
  }

  async function verificarPasskey() {
    comprobarNavegador();
    const opciones = await enviar('webauthn/autenticacion/opciones');
    const publicKey = PublicKeyCredential.parseRequestOptionsFromJSON?.(opciones) ?? opcionesBinarias(opciones);
    const llave = await navigator.credentials.get({ publicKey });
    const respuesta = await enviar('webauthn/autenticacion/verificar', credencialJson(llave));
    if (respuesta.sesionIniciada) {
      window.location.replace(panel.dataset.inicio);
      return;
    }
  }

  async function enviar(ruta, cuerpo, metodo = 'POST') {
    const cabeceras = {
      Accept: 'application/json, application/problem+json',
      [panel.dataset.cabecera]: panel.dataset.csrf
    };
    const solicitud = { method: metodo, credentials: 'same-origin', headers: cabeceras };
    if (cuerpo) {
      cabeceras['Content-Type'] = 'application/json';
      solicitud.body = JSON.stringify(cuerpo);
    }
    const respuesta = await fetch(panel.dataset.base + '/' + ruta, solicitud);
    if (respuesta.redirected || respuesta.status === 401) {
      throw new Error('La sesión caducó. Vuelve a iniciar sesión.');
    }
    if (!respuesta.ok) {
      const problema = await respuesta.json().catch(() => null);
      const mensaje = respuesta.status === 503
        ? 'La emisión de tokens no está habilitada en este servidor. Configura la clave de firma JWT y reinicia TrazaLab.'
        : respuesta.status === 403
          ? problema?.detail ?? 'Tu cuenta no tiene permiso para realizar esta acción.'
          : respuesta.status >= 500
            ? 'El servidor no pudo completar la operación. Inténtalo más tarde o contacta al administrador.'
            : problema?.detail ?? 'No se completó la operación. Revisa los datos e inténtalo de nuevo.';
      const error = new Error(mensaje);
      error.status = respuesta.status;
      error.codigo = problema?.codigo;
      if (problema?.type === 'urn:trazalab:error:reautenticacion-requerida') {
        error.codigo = 'REAUTENTICACION_REQUERIDA';
      }
      throw error;
    }
    return respuesta.status === 204 ? null : respuesta.json();
  }

  function mostrarCodigo(tipo, respuesta) {
    const selector = tipo === 'generar-consola' ? 'consola' : 'instalacion';
    const contenedor = panel.querySelector(`[data-codigo-${selector}]`);
    const input = contenedor.querySelector('[data-codigo-valor]');
    const cuentaRegresiva = contenedor.querySelector('[data-cuenta-regresiva]');
    const estado = contenedor.querySelector('[data-estado-codigo]');
    const datos = {
      id: respuesta.id,
      codigo: respuesta.codigo,
      vence: Date.parse(respuesta.vence),
      diferenciaServidor: Date.parse(respuesta.servidorAhora) - Date.now(),
      selector,
      contenedor,
      input,
      cuentaRegresiva,
      estado
    };
    for (const [idAnterior, codigoAnterior] of temporizadoresCodigos) {
      if (codigoAnterior.selector === selector) {
        clearInterval(codigoAnterior.temporizador);
        clearInterval(codigoAnterior.consulta);
        codigoAnterior.codigo = '';
        temporizadoresCodigos.delete(idAnterior);
      }
    }
    input.type = 'password';
    input.value = respuesta.codigo;
    contenedor.querySelector('.seguridad-secreto').hidden = false;
    for (const boton of contenedor.querySelectorAll('[data-mostrar-codigo]')) {
      restablecerBotonSecreto(boton, 'código');
    }
    contenedor.querySelector('label').hidden = false;
    estado.textContent = '';
    contenedor.dataset.emision = respuesta.id;
    contenedor.hidden = false;
    temporizadoresCodigos.set(respuesta.id, datos);
    actualizarCuentaRegresiva(datos);
    iniciarTemporizadoresCodigos();
  }

  function iniciarTemporizadoresCodigos() {
    if (document.hidden) {
      return;
    }
    for (const [emisionId, datos] of temporizadoresCodigos) {
      if (datos.temporizador) {
        continue;
      }
      datos.temporizador = window.setInterval(() => actualizarCuentaRegresiva(datos), 1000);
      datos.consulta = window.setInterval(() => consultarEstadoCodigo(emisionId), 5000);
    }
  }

  function detenerTemporizadoresCodigos() {
    for (const datos of temporizadoresCodigos.values()) {
      clearInterval(datos.temporizador);
      clearInterval(datos.consulta);
      datos.temporizador = null;
      datos.consulta = null;
    }
  }

  function actualizarCuentaRegresiva(datos) {
    const milisegundos = datos.vence - (Date.now() + datos.diferenciaServidor);
    if (milisegundos <= 0) {
      datos.codigo = '';
      datos.input.value = '';
      datos.input.type = 'password';
      datos.contenedor.querySelector('.seguridad-secreto').hidden = true;
      datos.contenedor.querySelector('label').hidden = true;
      for (const boton of datos.contenedor.querySelectorAll('[data-mostrar-codigo]')) {
        restablecerBotonSecreto(boton, 'código');
      }
      datos.cuentaRegresiva.textContent = 'Tiempo agotado. Comprobando estado…';
      if (!datos.estadoFinalPendiente) {
        datos.estadoFinalPendiente = true;
        clearInterval(datos.temporizador);
        datos.temporizador = null;
        consultarEstadoCodigo(datos.id);
      }
      return;
    }
    const segundos = Math.ceil(milisegundos / 1000);
    const minutos = Math.floor(segundos / 60);
    const restantes = segundos % 60;
    datos.cuentaRegresiva.textContent = `Vence en ${String(minutos).padStart(2, '0')}:${String(restantes).padStart(2, '0')}`;
  }

  async function consultarEstadoCodigo(emisionId) {
    if (consultasCodigos.get(emisionId)) {
      return;
    }
    const datos = temporizadoresCodigos.get(emisionId);
    if (!datos) {
      return;
    }
    consultasCodigos.set(emisionId, true);
    try {
      const estado = await enviar(`monitor/codigos/${encodeURIComponent(emisionId)}`, null, 'GET');
      datos.diferenciaServidor = Date.parse(estado.servidorAhora) - Date.now();
      if (estado.estado !== 'ACTIVO') {
        mostrarEstadoCodigo(datos.selector, estado.estado, datos);
      } else {
        actualizarCuentaRegresiva(datos);
      }
    } catch (error) {
      if ([401, 403].includes(error.status) || error.message.includes('sesión caducó')) {
        mostrarEstadoCodigo(datos.selector, 'NO_DISPONIBLE', datos);
      }
    } finally {
      consultasCodigos.delete(emisionId);
    }
  }

  function mostrarEstadoCodigo(selector, estado, datos = null) {
    const contenedor = datos?.contenedor ?? panel.querySelector(`[data-codigo-${selector}]`);
    if (!contenedor) {
      return;
    }
    const contenido = datos ?? {
      id: contenedor.dataset.emision,
      input: contenedor.querySelector('[data-codigo-valor]'),
      cuentaRegresiva: contenedor.querySelector('[data-cuenta-regresiva]'),
      estado: contenedor.querySelector('[data-estado-codigo]')
    };
    contenido.codigo = '';
    contenido.input.value = '';
    contenido.input.type = 'password';
    contenedor.querySelector('.seguridad-secreto').hidden = true;
    contenedor.querySelector('label').hidden = true;
    contenido.cuentaRegresiva.textContent = '';
    contenido.estado.textContent = textoEstadoCodigo(estado);
    contenido.estado.classList.toggle('text-success', estado === 'USADO');
    contenido.estado.classList.toggle('text-body-secondary', estado !== 'USADO');
    contenedor.hidden = false;
    if (contenido.id) {
      const temporizador = temporizadoresCodigos.get(contenido.id);
      if (temporizador) {
        clearInterval(temporizador.temporizador);
        clearInterval(temporizador.consulta);
        temporizadoresCodigos.delete(contenido.id);
      }
    }
    for (const boton of contenedor.querySelectorAll('[data-mostrar-codigo]')) {
      restablecerBotonSecreto(boton, 'código');
    }
    if (estado !== 'NO_DISPONIBLE') {
      mostrarAviso(textoEstadoCodigo(estado));
    }
  }

  function cerrarConResultado(mensaje) {
    dialogo.close('completado');
    mostrarAviso(mensaje);
  }

  function copiarTexto(texto, boton) {
    operar(boton, async () => {
      if (!texto) {
        throw new Error('El token o código ya no está disponible.');
      }
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(texto);
        mostrarAviso('Copiado al portapapeles.');
      } else {
        throw new Error('El navegador no permite copiar desde esta página. Usa Mostrar para copiar el valor manualmente.');
      }
    });
  }

  function alternarVisibilidadSecreto(boton, campo, nombre) {
    const visible = boton.getAttribute('aria-pressed') !== 'true';
    campo.type = visible ? 'text' : 'password';
    boton.setAttribute('aria-pressed', String(visible));
    boton.setAttribute('aria-label', `${visible ? 'Ocultar' : 'Mostrar'} ${nombre}`);
    boton.title = `${visible ? 'Ocultar' : 'Mostrar'} ${nombre}`;
    boton.querySelector('[data-icono-mostrar]').hidden = visible;
    boton.querySelector('[data-icono-ocultar]').hidden = !visible;
  }

  function restablecerBotonSecreto(boton, nombre) {
    if (!boton) {
      return;
    }
    boton.setAttribute('aria-pressed', 'false');
    boton.setAttribute('aria-label', `Mostrar ${nombre}`);
    boton.title = `Mostrar ${nombre}`;
    boton.querySelector('[data-icono-mostrar]').hidden = false;
    boton.querySelector('[data-icono-ocultar]').hidden = true;
  }

  function ocultarToken() {
    token.type = 'password';
    if (botonMostrarToken) {
      restablecerBotonSecreto(botonMostrarToken, 'token');
    }
  }

  function ocultarCodigos() {
    for (const datos of temporizadoresCodigos.values()) {
      datos.input.type = 'password';
      for (const boton of datos.contenedor.querySelectorAll('[data-mostrar-codigo]')) {
        restablecerBotonSecreto(boton, 'código');
      }
    }
  }

  function ocultarSecretos() {
    ocultarToken();
    ocultarCodigos();
  }

  function caducarToken() {
    if (!tokenActual || Date.now() < tokenVence) {
      return;
    }
    tokenActual = '';
    tokenVence = 0;
    token.value = '';
    token.type = 'password';
    restablecerBotonSecreto(botonMostrarToken, 'token');
    contenedorToken.hidden = true;
    mostrarAviso('Token vencido. Genera uno nuevo para continuar.');
  }

  async function operar(boton, accion) {
    if (ocupado) {
      return;
    }
    ocupado = true;
    boton.disabled = true;
    try {
      await accion();
    } catch (error) {
      const mensaje = error.name === 'NotAllowedError'
        ? 'No se completó la verificación. Puedes intentarlo de nuevo desde este cuadro.'
        : error instanceof TypeError
          ? 'No fue posible conectar con TrazaLab. Comprueba tu conexión e inténtalo de nuevo.'
          : error.message;
      mensajeDialogo.textContent = mensaje;
      mensajeDialogo.hidden = false;
      if (dialogo.open) {
        botonEjecutar.textContent = 'Intentar de nuevo';
      } else {
        mostrarAviso(mensaje);
      }
    } finally {
      ocupado = false;
      boton.disabled = false;
    }
  }

  function accionDesdeBoton(boton) {
    const accion = { tipo: boton.dataset.accion, id: boton.dataset.id, etiqueta: boton.dataset.etiqueta };
    if (boton.dataset.actual === 'true') {
      accion.actual = true;
    }
    if (boton.dataset.equipo) {
      accion.equipo = boton.dataset.equipo;
    }
    if (accion.tipo === 'revocar-instalacion') {
      accion.codigoQr = panel.querySelector('[name="codigoQr"]').value.trim();
    }
    return accion;
  }

  function mostrarErrorEquipo(mensaje) {
    if (!errorEquipoMonitor || !activadorEquipoMonitor) {
      return;
    }
    const descripciones = new Set((activadorEquipoMonitor.getAttribute('aria-describedby') || '').split(/\s+/).filter(Boolean));
    descripciones.add(errorEquipoMonitor.id);
    activadorEquipoMonitor.setAttribute('aria-describedby', [...descripciones].join(' '));
    mostrarErrorCampo(activadorEquipoMonitor, mensaje);
    activadorEquipoMonitor.focus();
  }

  function limpiarErrorEquipo() {
    if (!errorEquipoMonitor || !activadorEquipoMonitor) {
      return;
    }
    limpiarErrorCampo(activadorEquipoMonitor);
    const descripciones = (activadorEquipoMonitor.getAttribute('aria-describedby') || '')
      .split(/\s+/)
      .filter(id => id && id !== errorEquipoMonitor.id);
    if (descripciones.length) {
      activadorEquipoMonitor.setAttribute('aria-describedby', descripciones.join(' '));
    } else {
      activadorEquipoMonitor.removeAttribute('aria-describedby');
    }
  }

  function tituloAccion(accion) {
    const titulos = {
      verificar: 'Verificar identidad',
      'emitir-token': 'Generar token de API',
      'generar-consola': 'Generar código de consola',
      'generar-instalacion': 'Generar código de instalación',
      'autorizar-alta-monitor': 'Autorizar alta de PC',
      'revocar-instalacion': 'Revocar instalación',
      'retirar-llave': 'Retirar passkey',
      'revocar-sesion': accion.actual ? 'Cerrar sesión actual' : 'Revocar sesión',
      'revocar-sesion-monitor': 'Revocar sesión de consola'
    };
    return titulos[accion.tipo] ?? 'Confirmar acción';
  }

  function accionDestructiva(tipo) {
    return ['revocar-instalacion', 'retirar-llave', 'revocar-sesion', 'revocar-sesion-monitor'].includes(tipo);
  }

  function textoBotonConfirmacion(accion) {
    const textos = {
      'emitir-token': 'Generar token',
      'generar-consola': 'Generar código de consola',
      'generar-instalacion': 'Generar código de PC',
      'autorizar-alta-monitor': 'Autorizar instalación',
      'revocar-instalacion': 'Revocar instalación',
      'retirar-llave': 'Retirar passkey',
      'revocar-sesion': accion.actual ? 'Cerrar sesión' : 'Revocar sesión',
      'revocar-sesion-monitor': 'Revocar sesión'
    };
    return textos[accion.tipo] ?? 'Confirmar';
  }

  function descripcionAccion(accion) {
    const descripciones = {
      verificar: 'Confirma tu identidad con la passkey registrada en este navegador.',
      'emitir-token': 'Se generará un token que vence en cinco minutos o al cerrar sesión.',
      'generar-consola': 'El código inicia la sesión técnica en la CLI trazalab. Se usa una vez, vence en 60 minutos y reemplaza el código de consola pendiente. No registra PCs.',
      'generar-instalacion': `Se generará un código para vincular la PC ${accion.codigoQr}. Vence en 15 minutos, reemplaza el código pendiente y al usarlo sustituye la instalación vigente. No es para iniciar sesión en la CLI.`,
      'autorizar-alta-monitor': `Se emitirá un código para dar de alta una PC nueva en ${accion.aula}. Pégalo en el asistente de vinculación de Windows; no lo uses en la CLI. La serie, marca y modelo se leerán desde la PC durante la instalación.`,
      'revocar-instalacion': `Se revocarán el código pendiente y la instalación del equipo ${accion.codigoQr || 'seleccionado'}.`,
      'retirar-llave': `Se retirará la passkey «${accion.etiqueta}». Esta acción requiere verificar tu identidad.`,
      'revocar-sesion': accion.actual ? 'Se cerrará la sesión de este navegador.' : 'Se cerrará la sesión del navegador seleccionado.',
      'revocar-sesion-monitor': `Se cerrará la sesión de consola del equipo ${accion.equipo}.`
    };
    return descripciones[accion.tipo] ?? 'Confirma para continuar.';
  }

  function textoEstadoCodigo(estado) {
    const mensajes = {
      USADO: 'Código utilizado. Ya no está disponible.',
      EXPIRADO: 'Código vencido. Ya no está disponible.',
      REEMPLAZADO: 'Código sustituido. Ya no está disponible.',
      REVOCADO: 'Código revocado. Ya no está disponible.',
      NO_DISPONIBLE: 'Código no disponible.'
    };
    return mensajes[estado] ?? 'Código no disponible.';
  }
}

function comprobarNavegador() {
  if (!window.isSecureContext || !window.PublicKeyCredential || !navigator.credentials) {
    throw new Error('Abre TrazaLab en un navegador compatible con WebAuthn y comprueba que la conexión sea segura.');
  }
}

function opcionesBinarias(opciones) {
  const resultado = { ...opciones, challenge: decodificar(opciones.challenge) };
  if (opciones.user) {
    resultado.user = { ...opciones.user, id: decodificar(opciones.user.id) };
  }
  for (const campo of ['allowCredentials', 'excludeCredentials']) {
    if (opciones[campo]) {
      resultado[campo] = opciones[campo].map(credencial => ({ ...credencial, id: decodificar(credencial.id) }));
    }
  }
  return resultado;
}

function credencialJson(credencial) {
  if (!credencial) {
    throw new Error('El navegador no devolvió una llave o passkey.');
  }
  const datos = credencial.toJSON?.();
  const respuesta = credencial.response;
  const resultado = {
    id: credencial.id,
    rawId: datos?.rawId ?? codificar(credencial.rawId),
    type: credencial.type,
    clientExtensionResults: credencial.getClientExtensionResults(),
    response: {
      clientDataJSON: datos?.response.clientDataJSON ?? codificar(respuesta.clientDataJSON)
    }
  };
  if (respuesta.attestationObject) {
    resultado.response.attestationObject = datos?.response.attestationObject ?? codificar(respuesta.attestationObject);
    resultado.response.transports = respuesta.getTransports?.() ?? [];
  } else {
    resultado.response.authenticatorData = datos?.response.authenticatorData ?? codificar(respuesta.authenticatorData);
    resultado.response.signature = datos?.response.signature ?? codificar(respuesta.signature);
    resultado.response.userHandle = datos?.response.userHandle ?? (respuesta.userHandle ? codificar(respuesta.userHandle) : null);
  }
  return resultado;
}

function decodificar(valor) {
  const binario = atob(valor.replace(/-/g, '+').replace(/_/g, '/'));
  return Uint8Array.from(binario, caracter => caracter.charCodeAt(0));
}

function codificar(buffer) {
  const caracteres = Array.from(new Uint8Array(buffer), valor => String.fromCharCode(valor)).join('');
  return btoa(caracteres).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}
