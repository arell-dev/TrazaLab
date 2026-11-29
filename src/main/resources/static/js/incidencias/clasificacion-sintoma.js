const normalizarTexto = (texto) => texto
  .normalize("NFD")
  .replace(/[\u0300-\u036f]/g, "")
  .toLocaleLowerCase("es")
  .trim();

export const inicializarClasificacionSintoma = (formulario) => {
  const categoria = formulario.querySelector("[data-categoria-sintoma]");
  const busqueda = formulario.querySelector("[data-busqueda-sintoma]");
  const clasificacion = formulario.querySelector("[data-clasificacion-sintoma]");
  const catalogo = formulario.querySelector("#catalogoSintomas");
  const sugerencias = formulario.querySelector("[data-opciones-sintoma]");
  const selector = formulario.querySelector("[data-selector-sintoma]");
  const grupoPersonalizado = formulario.querySelector("[data-sintoma-personalizado]");
  const detallePersonalizado = formulario.querySelector("[data-detalle-sintoma]");

  if (!categoria || !busqueda || !clasificacion || !catalogo || !sugerencias || !selector || !grupoPersonalizado || !detallePersonalizado) {
    return;
  }

  const opcionesCatalogo = Array.from(catalogo.content.querySelectorAll("[data-sintoma-id]"), (opcion) => ({
    id: opcion.dataset.sintomaId,
    categoria: opcion.dataset.categoria,
    nombre: opcion.textContent.trim(),
    esOtro: opcion.dataset.sintomaOtro === "true"
  }));
  const panel = formulario.closest(".flujo-panel");
  let opcionesVisibles = [];
  let indiceActivo = -1;
  let mostrarTodasAlAbrir = Boolean(opcionesCatalogo.find((opcion) => opcion.id === clasificacion.value));

  const buscarOpcion = (identificador) => opcionesCatalogo.find((opcion) => opcion.id === identificador);

  const actualizarDetallePersonalizado = () => {
    const opcionSeleccionada = buscarOpcion(clasificacion.value);
    const esOtro = opcionSeleccionada?.esOtro === true;

    grupoPersonalizado.hidden = !esOtro;
    detallePersonalizado.disabled = !esOtro;
    detallePersonalizado.required = esOtro;

    if (!esOtro) {
      detallePersonalizado.value = "";
    }
  };

  const actualizarValidez = () => {
    const opcionSeleccionada = buscarOpcion(clasificacion.value);
    const textoIngresado = normalizarTexto(busqueda.value);
    const seleccionConfirmada = opcionSeleccionada
      && opcionSeleccionada.categoria === categoria.value
      && normalizarTexto(opcionSeleccionada.nombre) === textoIngresado;

    busqueda.required = categoria.value !== "";
    busqueda.setCustomValidity(
      categoria.value && textoIngresado && !seleccionConfirmada
        ? busqueda.dataset.mensajeSintomaInvalido
        : ""
    );
  };

  const cambiarEstadoSugerencias = (abiertas) => {
    sugerencias.hidden = !abiertas;
    busqueda.setAttribute("aria-expanded", String(abiertas));
    selector.classList.toggle("selector-sintoma--abierto", abiertas);
    panel?.classList.toggle("flujo-panel--sugerencias-abiertas", abiertas);

    if (!abiertas) {
      indiceActivo = -1;
      busqueda.removeAttribute("aria-activedescendant");
    }
  };

  const marcarOpcionActiva = (indice) => {
    indiceActivo = indice;
    const opciones = Array.from(sugerencias.querySelectorAll("[role='option']:not([aria-disabled='true'])"));

    opciones.forEach((opcion, indiceOpcion) => {
      const activa = indiceOpcion === indiceActivo;
      opcion.classList.toggle("is-active", activa);
      opcion.setAttribute("aria-selected", String(activa));
    });

    const opcionActiva = opciones[indiceActivo];
    if (opcionActiva) {
      busqueda.setAttribute("aria-activedescendant", opcionActiva.id);
      opcionActiva.scrollIntoView({ block: "nearest" });
    } else {
      busqueda.removeAttribute("aria-activedescendant");
    }
  };

  const dibujarSugerencias = (textoBuscado) => {
    const consulta = normalizarTexto(textoBuscado);
    opcionesVisibles = opcionesCatalogo.filter((opcion) => {
      return opcion.categoria === categoria.value
        && normalizarTexto(opcion.nombre).includes(consulta);
    });
    sugerencias.replaceChildren();
    indiceActivo = -1;
    busqueda.removeAttribute("aria-activedescendant");

    if (opcionesVisibles.length === 0) {
      const mensaje = document.createElement("li");
      mensaje.className = "selector-sintoma__sin-resultados";
      mensaje.setAttribute("role", "option");
      mensaje.setAttribute("aria-disabled", "true");
      mensaje.textContent = "No se encontraron síntomas para esta búsqueda.";
      sugerencias.append(mensaje);
    } else {
      opcionesVisibles.forEach((opcion, indice) => {
        const elemento = document.createElement("li");
        elemento.className = "selector-sintoma__opcion";
        elemento.id = `sintoma-opcion-${indice}`;
        elemento.setAttribute("role", "option");
        elemento.setAttribute("aria-selected", "false");
        elemento.dataset.sintomaId = opcion.id;
        elemento.textContent = opcion.nombre;
        sugerencias.append(elemento);
      });
    }
  };

  const actualizarMetadatosClasificacion = (opcion) => {
    if (!opcion) {
      delete clasificacion.dataset.sintomaNombre;
      delete clasificacion.dataset.sintomaCategoria;
      delete clasificacion.dataset.sintomaOtro;
      return;
    }

    clasificacion.dataset.sintomaNombre = opcion.nombre;
    clasificacion.dataset.sintomaCategoria = opcion.categoria;
    clasificacion.dataset.sintomaOtro = String(opcion.esOtro);
  };

  const limpiarSeleccion = () => {
    if (!clasificacion.value) {
      return;
    }

    clasificacion.value = "";
    actualizarMetadatosClasificacion(null);
    actualizarDetallePersonalizado();
    clasificacion.dispatchEvent(new Event("change", { bubbles: true }));
  };

  const seleccionarOpcion = (opcion) => {
    if (!opcion) {
      return;
    }

    clasificacion.value = opcion.id;
    actualizarMetadatosClasificacion(opcion);
    busqueda.value = opcion.nombre;
    busqueda.setCustomValidity("");
    actualizarDetallePersonalizado();
    mostrarTodasAlAbrir = true;
    cambiarEstadoSugerencias(false);
    clasificacion.dispatchEvent(new Event("change", { bubbles: true }));
    busqueda.dispatchEvent(new Event("change", { bubbles: true }));
  };

  const abrirSugerencias = () => {
    if (!categoria.value || busqueda.disabled) {
      return;
    }

    const opcionSeleccionada = buscarOpcion(clasificacion.value);
    const mostrarTodas = mostrarTodasAlAbrir
      && opcionSeleccionada
      && normalizarTexto(busqueda.value) === normalizarTexto(opcionSeleccionada.nombre);

    if (mostrarTodas) {
      busqueda.select();
      dibujarSugerencias("");
      mostrarTodasAlAbrir = false;
    } else {
      dibujarSugerencias(busqueda.value);
    }

    cambiarEstadoSugerencias(true);
  };

  const procesarBusqueda = () => {
    const opcionSeleccionada = buscarOpcion(clasificacion.value);
    const consulta = normalizarTexto(busqueda.value);

    if (!consulta || (opcionSeleccionada && consulta !== normalizarTexto(opcionSeleccionada.nombre))) {
      limpiarSeleccion();
    }

    actualizarValidez();
    dibujarSugerencias(busqueda.value);
    cambiarEstadoSugerencias(Boolean(categoria.value));
  };

  const opcionDesdeElemento = (elemento) => buscarOpcion(elemento.dataset.sintomaId);

  categoria.addEventListener("change", () => {
    busqueda.value = "";
    limpiarSeleccion();
    actualizarValidez();

    if (categoria.value) {
      busqueda.placeholder = "Escribe o selecciona un síntoma";
      busqueda.disabled = false;
      dibujarSugerencias("");
      cambiarEstadoSugerencias(true);
      busqueda.focus();
    } else {
      busqueda.placeholder = "Selecciona primero una categoría";
      busqueda.disabled = true;
      cambiarEstadoSugerencias(false);
    }

    busqueda.dispatchEvent(new Event("change", { bubbles: true }));
  });

  busqueda.addEventListener("focus", abrirSugerencias);
  busqueda.addEventListener("click", () => {
    if (sugerencias.hidden) {
      abrirSugerencias();
    }
  });
  busqueda.addEventListener("input", procesarBusqueda);
  busqueda.addEventListener("blur", () => cambiarEstadoSugerencias(false));
  busqueda.addEventListener("keydown", (evento) => {
    if (evento.key === "ArrowDown" || evento.key === "ArrowUp") {
      evento.preventDefault();

      if (sugerencias.hidden) {
        abrirSugerencias();
      }

      if (opcionesVisibles.length > 0) {
        const direccion = evento.key === "ArrowDown" ? 1 : -1;
        const indiceInicial = indiceActivo === -1
          ? (direccion === 1 ? -1 : 0)
          : indiceActivo;
        const indiceSiguiente = (indiceInicial + direccion + opcionesVisibles.length) % opcionesVisibles.length;
        marcarOpcionActiva(indiceSiguiente);
      }

      return;
    }

    if (evento.key === "Enter" && !sugerencias.hidden) {
      const textoBuscado = normalizarTexto(busqueda.value);
      const opcionExacta = opcionesVisibles.find((opcion) => normalizarTexto(opcion.nombre) === textoBuscado);
      const opcionElegida = opcionesVisibles[indiceActivo]
        || opcionExacta
        || (opcionesVisibles.length === 1 ? opcionesVisibles[0] : null);

      if (opcionElegida) {
        evento.preventDefault();
        seleccionarOpcion(opcionElegida);
      }

      return;
    }

    if (evento.key === "Escape" && !sugerencias.hidden) {
      evento.preventDefault();
      const opcionSeleccionada = buscarOpcion(clasificacion.value);
      busqueda.value = opcionSeleccionada?.nombre || "";
      actualizarValidez();
      cambiarEstadoSugerencias(false);
    }
  });

  sugerencias.addEventListener("pointerdown", (evento) => {
    const elemento = evento.target instanceof Element
      ? evento.target.closest("[data-sintoma-id]")
      : null;

    if (!elemento) {
      return;
    }

    evento.preventDefault();
    seleccionarOpcion(opcionDesdeElemento(elemento));
  });

  document.addEventListener("pointerdown", (evento) => {
    if (!selector.contains(evento.target)) {
      cambiarEstadoSugerencias(false);
    }
  });

  const opcionInicial = buscarOpcion(clasificacion.value);
  if (opcionInicial) {
    categoria.value = opcionInicial.categoria;
    busqueda.value = opcionInicial.nombre;
    actualizarMetadatosClasificacion(opcionInicial);
  }

  busqueda.disabled = categoria.value === "";
  busqueda.required = categoria.value !== "";
  busqueda.placeholder = categoria.value
    ? "Escribe o selecciona un síntoma"
    : "Selecciona primero una categoría";
  actualizarValidez();
  actualizarDetallePersonalizado();
};
