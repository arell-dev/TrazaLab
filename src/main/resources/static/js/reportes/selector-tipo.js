export function iniciarSelectorTipo(campo) {
  const selector = document.querySelector("[data-reportes-selector]");
  const resumen = selector.querySelector("summary");
  const etiqueta = selector.querySelector("[data-tipo-seleccionado]");
  const campoBusqueda = selector.querySelector("[data-tipo-busqueda]");
  const panel = selector.querySelector(".reportes-selector__panel");
  const opciones = selector.querySelector("[data-tipo-opciones]");
  const estado = selector.querySelector("[data-tipo-sin-coincidencias]");
  const grupos = new Map();

  function normalizar(texto) {
    return texto.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase().trim();
  }

  Array.from(campo.options).forEach((opcion) => {
    const categoria = opcion.dataset.categoria ?? "";
    if (!grupos.has(categoria)) {
      const grupo = document.createElement("fieldset");
      if (categoria) {
        const titulo = document.createElement("legend");
        titulo.textContent = categoria;
        grupo.append(titulo);
      }
      opciones.append(grupo);
      grupos.set(categoria, { grupo, opciones: [] });
    }

    const boton = document.createElement("button");
    boton.type = "button";
    boton.dataset.tipoValor = opcion.value;
    boton.textContent = opcion.dataset.nombre ?? opcion.textContent;
    const grupo = grupos.get(categoria);
    grupo.grupo.append(boton);
    grupo.opciones.push({ boton, texto: normalizar(opcion.textContent) });
  });

  function sincronizarSeleccion() {
    etiqueta.textContent = campo.selectedOptions[0]?.textContent ?? "Todos los tipos";
    opciones.querySelectorAll("[data-tipo-valor]").forEach((boton) => {
      boton.setAttribute("aria-pressed", String(boton.dataset.tipoValor === campo.value));
    });
  }

  function filtrarOpciones() {
    const palabras = normalizar(campoBusqueda.value).split(/\s+/);
    let coincidencias = 0;
    grupos.forEach(({ grupo, opciones: tipos }) => {
      let visibles = 0;
      tipos.forEach(({ boton, texto }) => {
        const coincide = palabras.every((palabra) => texto.includes(palabra));
        boton.hidden = !coincide;
        visibles += Number(coincide);
      });
      grupo.hidden = visibles === 0;
      coincidencias += visibles;
    });
    opciones.scrollTop = 0;
    estado.textContent = coincidencias === 0 ? "No hay tipos que coincidan con la búsqueda." : "";
  }

  function seleccionar(boton) {
    const valorAnterior = campo.value;
    campo.value = boton.dataset.tipoValor;
    sincronizarSeleccion();
    selector.open = false;
    resumen.focus();
    if (campo.value !== valorAnterior) {
      campo.dispatchEvent(new Event("change", { bubbles: true }));
    }
  }

  campoBusqueda.addEventListener("input", filtrarOpciones);
  opciones.addEventListener("click", (evento) => {
    const boton = evento.target.closest("[data-tipo-valor]");
    if (boton) {
      seleccionar(boton);
    }
  });
  resumen.addEventListener("click", (evento) => {
    if (evento.detail === 0 && !selector.open) {
      window.requestAnimationFrame(() => {
        if (selector.open) {
          campoBusqueda.focus();
        }
      });
    }
  });
  selector.addEventListener("keydown", (evento) => {
    if (evento.isComposing) {
      return;
    }
    if (evento.key === "Escape" && selector.open) {
      evento.preventDefault();
      selector.open = false;
      resumen.focus();
      return;
    }
    if (evento.key === "ArrowDown" && evento.target === resumen) {
      evento.preventDefault();
      selector.open = true;
      campoBusqueda.focus();
      return;
    }
    if (evento.target === campoBusqueda && ["ArrowDown", "Enter"].includes(evento.key)) {
      evento.preventDefault();
      const primeraOpcion = opciones.querySelector("[data-tipo-valor]:not([hidden])");
      if (primeraOpcion) {
        if (evento.key === "ArrowDown") {
          primeraOpcion.focus();
        } else {
          seleccionar(primeraOpcion);
        }
      }
    }
  });
  selector.addEventListener("toggle", () => {
    if (selector.open) {
      const limite = window.visualViewport?.height ?? document.documentElement.clientHeight;
      if (getComputedStyle(panel).position === "static" && panel.getBoundingClientRect().bottom > limite) {
        panel.scrollIntoView({ block: "nearest" });
      }
      return;
    }
    campoBusqueda.value = "";
    filtrarOpciones();
  });
  selector.addEventListener("focusout", (evento) => {
    if (evento.relatedTarget && !selector.contains(evento.relatedTarget)) {
      selector.open = false;
    }
  });
  document.addEventListener("click", (evento) => {
    if (!selector.contains(evento.target)) {
      selector.open = false;
    }
  });

  sincronizarSeleccion();
  campo.hidden = true;
  selector.hidden = false;
  return sincronizarSeleccion;
}
