const completarDatos = (contenedor, equipo) => {
  const codigo = document.createElement("strong");
  codigo.textContent = equipo.codigoQr;
  const modelo = document.createElement("span");
  modelo.textContent = equipo.modelo || "Modelo sin registrar";
  const ubicacion = document.createElement("span");
  ubicacion.textContent = equipo.ubicacion || "Ubicación sin registrar";
  contenedor.replaceChildren(codigo, modelo, ubicacion);
};

const iniciarBusquedaEquipo = (selector, crearAccion) => {
  const entrada = selector.querySelector("[data-entrada-equipo]");
  const resultados = selector.querySelector("[data-resultados-equipo]");
  const mensaje = selector.querySelector("[data-mensaje-busqueda]");
  let espera;
  let consulta;

  const cancelarBusqueda = () => {
    clearTimeout(espera);
    consulta?.abort();
    resultados.replaceChildren();
    resultados.hidden = true;
    mensaje.textContent = "";
  };

  const buscar = async (texto) => {
    consulta = new AbortController();
    const { signal } = consulta;
    const endpoint = new URL(selector.dataset.busquedaUrl, window.location.origin);
    endpoint.searchParams.set("texto", texto);

    try {
      const respuesta = await fetch(endpoint, { headers: { Accept: "application/json" }, signal });
      if (!respuesta.ok) {
        throw new Error("No se pudo buscar el equipo.");
      }
      const equipos = await respuesta.json();
      if (signal.aborted) {
        return;
      }

      equipos.forEach((equipo) => {
        const fila = document.createElement("li");
        const accion = crearAccion(equipo);
        accion.className = "selector-equipo__fila selector-equipo__datos";
        completarDatos(accion, equipo);
        fila.append(accion);
        resultados.append(fila);
      });
      resultados.hidden = equipos.length === 0;
      mensaje.textContent = equipos.length === 0 ? "No se encontraron equipos."
        : equipos.length === 1 ? "1 equipo encontrado." : `${equipos.length} equipos encontrados.`;
    } catch {
      if (!signal.aborted) {
        mensaje.textContent = "No se pudo buscar. Comprueba la conexión y vuelve a intentarlo.";
      }
    }
  };

  const programarBusqueda = () => {
    cancelarBusqueda();
    const texto = entrada.value.trim();
    if (texto.length >= 2) {
      espera = setTimeout(() => buscar(texto), 250);
    }
  };

  entrada.addEventListener("input", (evento) => {
    if (!evento.isComposing) {
      programarBusqueda();
    }
  });
  entrada.addEventListener("compositionstart", cancelarBusqueda);
  entrada.addEventListener("compositionend", programarBusqueda);
  return { entrada, cancelarBusqueda };
};

export const iniciarBusquedaFichas = (formulario) => {
  iniciarBusquedaEquipo(formulario, (equipo) => {
    const enlace = document.createElement("a");
    const destino = new URL(formulario.action);
    destino.searchParams.set("codigoQr", equipo.codigoQr);
    enlace.href = destino;
    return enlace;
  });
};

export const iniciarSelectorEquipo = (formulario, alSeleccionar, alCambiar) => {
  const selector = formulario.querySelector("[data-selector-equipo]");
  const busqueda = selector.querySelector("[data-busqueda-equipo]");
  const seleccion = selector.querySelector("[data-seleccion-equipo]");
  const datosSeleccion = seleccion.querySelector("[data-datos-seleccion]");
  const cambiar = seleccion.querySelector("[data-cambiar-equipo]");

  const mostrarSeleccion = (equipo) => {
    cancelarBusqueda();
    completarDatos(datosSeleccion, equipo);
    busqueda.hidden = true;
    seleccion.hidden = false;
  };

  const { entrada, cancelarBusqueda } = iniciarBusquedaEquipo(selector, (equipo) => {
    const boton = document.createElement("button");
    boton.type = "button";
    boton.addEventListener("click", () => {
      mostrarSeleccion(equipo);
      alSeleccionar(equipo);
      if (!seleccion.closest("[hidden]")) {
        cambiar.focus();
      }
    });
    return boton;
  });
  cambiar.addEventListener("click", () => {
    alCambiar();
    seleccion.hidden = true;
    busqueda.hidden = false;
    entrada.value = "";
    entrada.focus();
  });

  return { mostrarSeleccion };
};
