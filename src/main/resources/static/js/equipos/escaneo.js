import { iniciarSelectorEquipoModal } from "../componentes/selector-equipo-modal.js";

const inicializarLectorQr = (formulario) => {
  const pagina = formulario.closest("main");
  const video = pagina.querySelector("[data-lector-video]");
  const mensaje = pagina.querySelector("[data-lector-mensaje]");
  const iniciar = pagina.querySelector("[data-lector-iniciar]");
  const detener = pagina.querySelector("[data-lector-detener]");

  let controlesLector = null;
  let intentoCamara = null;
  iniciar.hidden = false;

  const detenerCamara = () => {
    intentoCamara = null;
    controlesLector?.stop();
    controlesLector = null;
    video.srcObject?.getTracks().forEach((pista) => pista.stop());
    video.srcObject = null;
    video.hidden = true;
    iniciar.hidden = false;
    detener.hidden = true;
  };

  iniciar.addEventListener("click", async () => {
    if (!window.isSecureContext || !navigator.mediaDevices?.getUserMedia) {
      mensaje.textContent = "La cámara requiere HTTPS o localhost. Usa el buscador de equipos.";
      return;
    }

    if (!window.ZXingBrowser?.BrowserQRCodeReader) {
      mensaje.textContent = "No se pudo cargar el lector QR. Usa el buscador de equipos.";
      return;
    }

    iniciar.disabled = true;
    mensaje.textContent = "Solicitando permiso para usar la cámara…";
    const intento = Symbol();
    intentoCamara = intento;

    try {
      const lector = new window.ZXingBrowser.BrowserQRCodeReader();
      video.hidden = false;
      iniciar.hidden = true;
      detener.hidden = false;
      detener.focus();
      const controles = await lector.decodeFromVideoDevice(undefined, video, (resultado) => {
        const codigoQr = resultado?.getText().trim();
        if (!codigoQr || intentoCamara !== intento) {
          return;
        }
        mensaje.textContent = "Código detectado. Abriendo la ficha del equipo…";
        detenerCamara();
        const destino = new URL(formulario.action);
        destino.searchParams.set("codigoQr", codigoQr);
        window.location.assign(destino);
      });
      if (intentoCamara !== intento) {
        controles.stop();
        return;
      }
      controlesLector = controles;
      mensaje.textContent = "Centra el código QR dentro del recuadro.";
    } catch (error) {
      if (intentoCamara === intento) {
        detenerCamara();
        iniciar.disabled = false;
        iniciar.focus();
        mensaje.textContent = error.name === "NotAllowedError"
          ? "No se concedió permiso para usar la cámara. Usa el buscador de equipos."
          : "No se pudo iniciar la cámara. Usa el buscador de equipos.";
      }
    } finally {
      iniciar.disabled = false;
    }
  });

  detener.addEventListener("click", () => {
    detenerCamara();
    iniciar.focus();
    mensaje.textContent = "Cámara detenida.";
  });
  formulario.addEventListener("submit", detenerCamara);
  window.addEventListener("pagehide", detenerCamara);
};

const formulario = document.querySelector("[data-lector-form]");
if (formulario) {
  iniciarSelectorEquipoModal({
    codigoQr: formulario.querySelector("[name='codigoQr']"),
    activador: formulario.querySelector("[data-abrir-equipo]"),
    dialogo: document.querySelector("[data-selector-equipo-dialog]")
  }, (equipo) => {
    if (equipo) {
      formulario.requestSubmit();
    }
  });
  inicializarLectorQr(formulario);
}
