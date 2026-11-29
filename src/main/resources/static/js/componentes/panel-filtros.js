export const inicializarPanelFiltros = (contenedor) => {
  const boton = contenedor.querySelector("[data-abrir-filtros]");
  const panel = contenedor.querySelector("[data-panel-filtros]");

  const mostrarPanel = (abierto) => {
    panel.hidden = !abierto;
    boton.setAttribute("aria-expanded", String(abierto));
  };

  mostrarPanel(false);
  boton.addEventListener("click", () => mostrarPanel(panel.hidden));

  document.addEventListener("click", (evento) => {
    if (!panel.hidden && !contenedor.contains(evento.target)) {
      mostrarPanel(false);
    }
  });

  document.addEventListener("keydown", (evento) => {
    if (evento.key === "Escape" && !panel.hidden) {
      evento.preventDefault();
      mostrarPanel(false);
      boton.focus();
    }
  });
};
