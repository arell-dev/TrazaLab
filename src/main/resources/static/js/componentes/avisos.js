export const inicializarAvisos = () => {
  document.querySelectorAll("[data-toast]").forEach((toast) => {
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
