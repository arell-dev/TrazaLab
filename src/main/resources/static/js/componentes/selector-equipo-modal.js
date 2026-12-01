import { inicializarUbicacion } from "../equipos/ubicacion.js";

export function iniciarSelectorEquipoModal({ codigoQr, activador, dialogo }, alSeleccionar) {
  const etiquetaSeleccion = activador.querySelector("[data-equipo-seleccionado]");
  const etiquetaUbicacion = activador.querySelector("[data-ubicacion-equipo]");
  const descripcionesBase = (activador.getAttribute("aria-describedby") || "")
    .split(/\s+/)
    .filter((identificador) => identificador && identificador !== etiquetaUbicacion?.id);
  const textoSinSeleccion = activador.dataset.equipoVacio || "Busca por código QR";
  const quitar = activador.parentElement.querySelector("[data-quitar-equipo]");
  const cerrar = dialogo.querySelector("[data-cerrar-equipo]");
  const entrada = dialogo.querySelector("[data-entrada-equipo]");
  const resultados = dialogo.querySelector("[data-resultados-equipo]");
  const mensaje = dialogo.querySelector("[data-mensaje-busqueda]");
  const campoTorre = dialogo.querySelector("[data-ubicacion-torre]");
  const campoPiso = dialogo.querySelector("[data-ubicacion-piso]");
  const campoAula = dialogo.querySelector("[data-ubicacion-aula]");
  const formularioUbicacion = dialogo.querySelector("[data-ubicacion-selectores]");
  let temporizador;
  let consulta;
  let codigoSeleccionado = "";
  let ubicacionSeleccionada = "";

  function cancelarBusqueda() {
    window.clearTimeout(temporizador);
    consulta?.abort();
    consulta = null;
    resultados.replaceChildren();
    resultados.hidden = true;
  }

  function actualizarSeleccion(codigo, resumenUbicacion) {
    const codigoActual = codigo || "";
    if (codigoActual !== codigoSeleccionado) {
      ubicacionSeleccionada = "";
    }
    if (resumenUbicacion !== undefined) {
      ubicacionSeleccionada = resumenUbicacion;
    }

    codigoSeleccionado = codigoActual;
    etiquetaSeleccion.textContent = codigoActual || textoSinSeleccion;
    if (etiquetaUbicacion) {
      etiquetaUbicacion.textContent = ubicacionSeleccionada;
      etiquetaUbicacion.hidden = !ubicacionSeleccionada;
      etiquetaUbicacion.title = ubicacionSeleccionada;
    }
    quitar.hidden = !codigoActual;
    const descripciones = [...descripcionesBase];
    if (ubicacionSeleccionada && etiquetaUbicacion) {
      descripciones.push(etiquetaUbicacion.id);
    }
    if (descripciones.length) {
      activador.setAttribute("aria-describedby", descripciones.join(" "));
    } else {
      activador.removeAttribute("aria-describedby");
    }
    activador.classList.toggle("reportes-equipo__abrir--seleccionado", Boolean(codigoActual));
  }

  function resumirUbicacion(equipo) {
    if (!ubicacion) {
      return equipo.ubicacion || "Ubicación sin registrar";
    }

    const ubicacionActual = ubicacion.valores();
    const partes = [
      ubicacionActual.edificio ? campoTorre.selectedOptions[0]?.textContent.trim() : "",
      ubicacionActual.piso ? campoPiso.selectedOptions[0]?.textContent.trim() : "",
      ubicacionActual.ubicacionId ? campoAula.selectedOptions[0]?.textContent.trim() : ""
    ].filter(Boolean);

    return partes.join(" · ") || equipo.ubicacion || "Ubicación sin registrar";
  }

  function crearResultado(equipo) {
    const fila = document.createElement("li");
    const boton = document.createElement("button");
    const codigo = document.createElement("strong");
    const detalle = document.createElement("span");

    boton.type = "button";
    boton.className = "reportes-dialogo__resultado";
    codigo.textContent = equipo.codigoQr;
    detalle.textContent = [equipo.modelo || "Modelo sin registrar", equipo.ubicacion || "Ubicación sin registrar"].join(" · ");
    boton.append(codigo, detalle);
    boton.addEventListener("click", () => {
      cancelarBusqueda();
      codigoQr.value = equipo.codigoQr;
      actualizarSeleccion(equipo.codigoQr, resumirUbicacion(equipo));
      entrada.value = "";
      dialogo.close();
      alSeleccionar(equipo);
    });
    fila.append(boton);
    return fila;
  }

  async function buscar(texto, ubicacionId) {
    const solicitud = new AbortController();
    consulta = solicitud;
    const endpoint = new URL(dialogo.dataset.busquedaUrl, window.location.origin);
    endpoint.searchParams.set("texto", texto);
    if (ubicacionId) {
      endpoint.searchParams.set("ubicacionId", ubicacionId);
    }

    try {
      const respuesta = await fetch(endpoint, {
        headers: { Accept: "application/json" },
        signal: solicitud.signal
      });
      if (!respuesta.ok) {
        throw new Error("No se pudo buscar el equipo.");
      }
      const equipos = await respuesta.json();
      if (solicitud.signal.aborted) {
        return;
      }

      resultados.replaceChildren(...equipos.map(crearResultado));
      resultados.hidden = equipos.length === 0;
      if (equipos.length === 0) {
        mensaje.textContent = ubicacionId ? "No se encontraron equipos en esta aula." : "No se encontraron equipos.";
      } else {
        const cantidad = equipos.length === 1 ? "1 equipo encontrado" : `${equipos.length} equipos encontrados`;
        mensaje.textContent = ubicacionId ? `${cantidad} en el aula seleccionada.` : `${cantidad}.`;
      }
    } catch {
      if (!solicitud.signal.aborted) {
        mensaje.textContent = "No se pudo buscar. Comprueba la conexión y vuelve a intentarlo.";
      }
    }
  }

  function programarBusqueda() {
    cancelarBusqueda();
    const texto = entrada.value.trim();
    const ubicacionId = ubicacion?.valores().ubicacionId ?? "";
    if (texto.length < 2) {
      mensaje.textContent = ubicacionId
        ? "Aula seleccionada. Escribe al menos dos caracteres del código de la PC."
        : "Escribe al menos dos caracteres del código de la PC.";
      return;
    }

    mensaje.textContent = "Buscando equipos…";
    temporizador = window.setTimeout(() => buscar(texto, ubicacionId), 300);
  }

  const ubicacion = formularioUbicacion ? inicializarUbicacion(programarBusqueda, formularioUbicacion) : null;

  activador.addEventListener("click", () => {
    if (!dialogo.open) {
      dialogo.showModal();
      entrada.focus();
      programarBusqueda();
    }
  });
  cerrar.addEventListener("click", () => dialogo.close());
  quitar.addEventListener("click", () => {
    cancelarBusqueda();
    codigoQr.value = "";
    entrada.value = "";
    actualizarSeleccion("");
    alSeleccionar();
  });
  entrada.addEventListener("input", (evento) => {
    if (!evento.isComposing) {
      programarBusqueda();
    }
  });
  entrada.addEventListener("compositionstart", cancelarBusqueda);
  entrada.addEventListener("compositionend", programarBusqueda);
  entrada.addEventListener("keydown", (evento) => {
    if (evento.isComposing) {
      return;
    }
    if (evento.key === "ArrowDown") {
      const primerResultado = resultados.querySelector("button");
      if (primerResultado) {
        evento.preventDefault();
        primerResultado.focus();
      }
    }
    if (evento.key === "Enter") {
      const primerResultado = resultados.querySelector("button");
      if (primerResultado) {
        evento.preventDefault();
        primerResultado.click();
      }
    }
  });
  dialogo.addEventListener("close", cancelarBusqueda);

  actualizarSeleccion(codigoQr.value);
  codigoQr.hidden = true;
  activador.hidden = false;
  return {
    actualizarSeleccion,
    enfocarActivador() {
      activador.focus();
    }
  };
}
