import { mostrarAviso } from '../componentes/avisos.js';

const panel = document.querySelector('[data-seguridad]');

if (panel) {
  iniciarSeguridad(panel);
}

function iniciarSeguridad(panel) {
  const estado = panel.querySelector('[data-estado-seguridad]');
  const token = panel.querySelector('[data-token-valor]');
  const contenedorToken = panel.querySelector('[data-token-contenedor]');
  let ocupado = false;
  let vencimiento;

  panel.querySelector('[data-verificar-llave]')?.addEventListener('click', evento => {
    operar(evento.currentTarget, async () => {
      comprobarNavegador();
      const opciones = await enviar('webauthn/autenticacion/opciones');
      const publicKey = PublicKeyCredential.parseRequestOptionsFromJSON?.(opciones) ?? opcionesBinarias(opciones);
      const llave = await navigator.credentials.get({ publicKey });
      const respuesta = await enviar('webauthn/autenticacion/verificar', credencialJson(llave));
      if (respuesta.sesionIniciada) {
        window.location.replace(panel.dataset.inicio);
      } else {
        informar('Verificación completada.');
      }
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
      } else {
        window.location.reload();
      }
    });
  });

  for (const boton of panel.querySelectorAll('[data-retirar-llave]')) {
    boton.addEventListener('click', () => {
      operar(boton, async () => {
        await enviar('llaves/retirar', { id: boton.dataset.retirarLlave });
        window.location.reload();
      });
    });
  }

  panel.querySelector('[data-emitir-token]')?.addEventListener('click', evento => {
    operar(evento.currentTarget, async () => {
      const respuesta = await enviar('tokens');
      window.clearTimeout(vencimiento);
      token.value = respuesta.token;
      contenedorToken.hidden = false;
      informar('Token generado.');
      vencimiento = window.setTimeout(limpiarToken, respuesta.expiraEn * 1000);
    });
  });

  panel.querySelector('[data-copiar-token]')?.addEventListener('click', evento => {
    operar(evento.currentTarget, async () => {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(token.value);
        informar('Token copiado.');
      } else {
        token.select();
        informar('Token seleccionado. Usa el comando de copiar de tu dispositivo.');
      }
    });
  });

  window.addEventListener('pagehide', limpiarToken);

  async function operar(boton, accion) {
    if (ocupado) {
      return;
    }
    ocupado = true;
    boton.disabled = true;
    informar('');
    try {
      await accion();
    } catch (excepcion) {
      const mensaje = excepcion.name === 'NotAllowedError'
        ? 'La verificación se canceló o agotó el tiempo. Inténtalo de nuevo.'
        : excepcion.message;
      mostrarAviso(mensaje);
    } finally {
      ocupado = false;
      boton.disabled = false;
    }
  }

  async function enviar(ruta, cuerpo) {
    const cabeceras = {
      Accept: 'application/json, application/problem+json',
      [panel.dataset.cabecera]: panel.dataset.csrf
    };
    const solicitud = { method: 'POST', credentials: 'same-origin', headers: cabeceras };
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
      const mensaje = respuesta.status === 403 ? 'Vuelve a verificar tu llave o passkey.' : 'No se completó la operación. Inténtalo de nuevo.';
      throw new Error(problema?.detail ?? mensaje);
    }
    return respuesta.status === 204 ? null : respuesta.json();
  }

  function informar(mensaje) {
    if (estado) {
      estado.textContent = mensaje;
    }
  }

  function limpiarToken() {
    if (token) {
      token.value = '';
      contenedorToken.hidden = true;
    }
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
