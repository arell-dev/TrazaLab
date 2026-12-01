export const inicializarAvisos = () => {
  document.querySelectorAll("[data-toast]").forEach((toast) => {
    if (toast.dataset.toastInicializado === "true") {
      return;
    }
    toast.dataset.toastInicializado = "true";
    const contenedor = toast.closest(".app-toast-container");
    const estado = contenedor.querySelector("[data-toast-estado]");
    const mensaje = toast.querySelector("[data-toast-mensaje]").textContent;
    const temporal = toast.dataset.toastTemporal === "true";
    let anterior;
    let espera;

    const cerrar = () => {
      const recuperarFoco = toast.contains(document.activeElement);
      clearTimeout(espera);
      contenedor.remove();
      if (recuperarFoco && anterior?.isConnected) {
        anterior.focus();
      }
    };

    const programarCierre = () => {
      clearTimeout(espera);
      if (temporal && !toast.matches(":focus-within, :hover")) {
        espera = setTimeout(cerrar, 6000);
      }
    };

    toast.querySelector("[data-toast-close]").addEventListener("click", cerrar);
    toast.addEventListener("focusin", (evento) => {
      if (!toast.contains(evento.relatedTarget)) {
        anterior = evento.relatedTarget;
      }
      clearTimeout(espera);
    });
    toast.addEventListener("focusout", () => requestAnimationFrame(programarCierre));
    toast.addEventListener("mouseenter", () => clearTimeout(espera));
    toast.addEventListener("mouseleave", programarCierre);
    requestAnimationFrame(() => requestAnimationFrame(() => {
      estado.textContent = mensaje;
      programarCierre();
    }));
  });
};

export const mostrarAviso = (mensaje) => {
  document.querySelectorAll("[data-aviso-dinamico]").forEach((aviso) => aviso.remove());
  const contenedor = document.createElement("div");
  contenedor.className = "toast-container position-fixed bottom-0 end-0 p-3 app-toast-container";
  contenedor.dataset.avisoDinamico = "";
  contenedor.setAttribute("role", "region");
  contenedor.setAttribute("aria-label", "Avisos");

  const estado = document.createElement("div");
  estado.className = "visually-hidden";
  estado.setAttribute("role", "status");
  estado.setAttribute("aria-live", "polite");
  estado.setAttribute("aria-atomic", "true");

  const aviso = document.createElement("div");
  aviso.className = "toast show app-toast";
  aviso.dataset.toast = "";
  aviso.dataset.toastTemporal = "true";

  const contenido = document.createElement("div");
  contenido.className = "d-flex align-items-center";
  const texto = document.createElement("div");
  texto.className = "toast-body";
  texto.dataset.toastMensaje = "";
  texto.textContent = mensaje;
  const cerrar = document.createElement("button");
  cerrar.className = "btn-close me-3";
  cerrar.type = "button";
  cerrar.setAttribute("aria-label", "Cerrar aviso");
  cerrar.dataset.toastClose = "";
  contenido.append(texto, cerrar);
  aviso.append(contenido);
  contenedor.append(estado, aviso);
  estado.dataset.toastEstado = "";
  document.body.append(contenedor);
  if (typeof contenedor.showPopover === "function") {
    contenedor.setAttribute("popover", "manual");
    contenedor.showPopover();
  }
  inicializarAvisos();
};
