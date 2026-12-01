import { iniciarSelectorEquipoModal } from "../componentes/selector-equipo-modal.js";
import { mostrarEquipoVerificado } from "./equipo-verificado.js";
import { inicializarClasificacionSintoma } from "./clasificacion-sintoma.js";
import { enfocarErrorFormulario, limpiarErrorCampo, validarCampos } from "../componentes/validacion-formularios.js";
import { iniciarPanelMonitoreo } from "../componentes/monitoreo.js";

const inicializarContadores = () => {
  document.querySelectorAll("[data-caracteres-maximos]").forEach((campo) => {
    const contador = campo.closest("[data-grupo-caracteres]")?.querySelector("[data-conteo-caracteres]");

    if (!contador) {
      return;
    }

    const actualizar = () => {
      contador.textContent = String(campo.value.length);
    };

    campo.addEventListener("input", actualizar);
    actualizar();
  });
};

const inicializarFormularioIncidencia = () => {
  const formulario = document.querySelector("#formulario-incidencia");

  if (!formulario) {
    return;
  }

  const paneles = Array.from(formulario.querySelectorAll("[data-step-panel]"));
  const indicadores = Array.from(formulario.querySelectorAll("[data-step-indicator]"));
  const botonAnterior = formulario.querySelector("[data-step-back]");
  const botonSiguiente = formulario.querySelector("[data-step-next]");
  const botonGuardar = formulario.querySelector("[data-step-submit]");
  const enlaceCancelar = formulario.querySelector("[data-step-cancel]");
  const entradaEquipo = formulario.querySelector("#codigoQr");
  const activadorEquipo = formulario.querySelector("[data-abrir-equipo]");
  const selectorTipo = formulario.querySelector("#tipoFallaId");
  const selectorCategoriaSintoma = formulario.querySelector("[data-categoria-sintoma]");
  const entradaBusquedaSintoma = formulario.querySelector("[data-busqueda-sintoma]");
  const entradaSintomaPersonalizado = formulario.querySelector("[data-detalle-sintoma]");
  const entradaDescripcion = formulario.querySelector("#descripcion");
  const mensajeErrorEquipo = formulario.querySelector("[data-equipo-error]");
  const panelEquipo = formulario.querySelector("[data-equipo-resumen]");
  const seleccionarMonitor = iniciarPanelMonitoreo(panelEquipo.querySelector("[data-monitoreo-panel]"));
  let pasoActual = 1;
  let consultaEquipo;
  let equipoVerificado = null;

  inicializarClasificacionSintoma(formulario);

  const actualizarResumen = () => {
    const resumenEquipo = formulario.querySelector("[data-resumen-equipo]");
    const resumenUbicacion = formulario.querySelector("[data-resumen-ubicacion]");
    const resumenTipo = formulario.querySelector("[data-resumen-tipo]");
    const resumenDescripcion = formulario.querySelector("[data-resumen-descripcion]");

    if (!resumenEquipo || !resumenTipo || !resumenDescripcion) {
      return;
    }

    const fabricanteModelo = [equipoVerificado?.marca, equipoVerificado?.modelo].filter(Boolean).join(" ");
    resumenEquipo.textContent = [equipoVerificado?.codigoQr, fabricanteModelo].filter(Boolean).join(" · ");
    if (resumenUbicacion) {
      resumenUbicacion.textContent = equipoVerificado?.ubicacion || "No registrada";
    }
    const categoriaSeleccionada = selectorTipo.dataset.sintomaCategoria || "";
    const nombreSeleccionado = selectorTipo.dataset.sintomaNombre || "";
    const detallePersonalizado = formulario.querySelector("[data-detalle-sintoma]")?.value.trim();
    const sintomaSeleccionado = selectorTipo.dataset.sintomaOtro === "true"
      ? `Otro${detallePersonalizado ? `: ${detallePersonalizado}` : ""}`
      : nombreSeleccionado;
    resumenTipo.textContent = sintomaSeleccionado
      ? [categoriaSeleccionada, sintomaSeleccionado].filter(Boolean).join(" · ")
      : "Selecciona una clasificación";
    resumenDescripcion.textContent = entradaDescripcion.value.trim() || "Sin descripción";
  };

  const mostrarPaso = (numero) => {
    const pasoAnterior = pasoActual;
    pasoActual = numero;

    paneles.forEach((panel) => {
      panel.hidden = Number(panel.dataset.stepPanel) !== pasoActual;
    });

    indicadores.forEach((indicador) => {
      const paso = Number(indicador.dataset.stepIndicator);
      indicador.classList.toggle("is-active", paso === pasoActual);
      indicador.classList.toggle("is-complete", paso < pasoActual);
      const numeroIndicador = indicador.querySelector(".incidencia-stepper__number");

      if (numeroIndicador) {
        numeroIndicador.textContent = paso < pasoActual ? "✓" : String(paso);
      }

      if (paso === pasoActual) {
        indicador.setAttribute("aria-current", "step");
      } else {
        indicador.removeAttribute("aria-current");
      }
    });

    botonAnterior.hidden = pasoActual === 1;
    botonSiguiente.hidden = pasoActual === paneles.length || (pasoActual === 1 && !equipoVerificado);
    botonGuardar.hidden = pasoActual !== paneles.length;
    enlaceCancelar.hidden = pasoActual !== 1;
    botonSiguiente.textContent = pasoActual === 1
      ? "Continuar"
      : "Siguiente";
    panelEquipo.hidden = pasoActual !== 2 || !equipoVerificado;
    seleccionarMonitor(panelEquipo.hidden ? null : equipoVerificado.codigoQr);

    if (pasoActual === paneles.length) {
      actualizarResumen();
    }

    if (pasoAnterior !== pasoActual) {
      const encabezadoPaso = paneles
        .find((panel) => Number(panel.dataset.stepPanel) === pasoActual)
        ?.querySelector("h2");
      encabezadoPaso?.focus({ preventScroll: true });
      window.scrollTo(0, 0);
    }
  };

  const seleccionarEquipo = (equipo) => {
    equipoVerificado = equipo;
    entradaEquipo.value = equipo.codigoQr;
    mensajeErrorEquipo.hidden = true;
    mostrarEquipoVerificado(formulario, equipo);
    mostrarPaso(2);
  };

  const consultarEquipo = async (ruta, codigoQr, signal) => {
    const endpoint = new URL(ruta, window.location.origin);
    endpoint.searchParams.set("codigoQr", codigoQr);
    const respuesta = await fetch(endpoint, { headers: { Accept: "application/json" }, signal });
    if (!respuesta.ok) {
      throw new Error("No se pudo consultar el equipo.");
    }
    return respuesta.json();
  };

  const cargarDatosEquipo = async (codigoQr, restaurar = false) => {
    consultaEquipo?.abort();
    consultaEquipo = new AbortController();
    const { signal } = consultaEquipo;
    try {
      const equipo = await consultarEquipo(formulario.dataset.equipoUrl, codigoQr, signal);
      if (signal.aborted) {
        return;
      }
      if (restaurar) {
        selectorEquipo.actualizarSeleccion(equipo.codigoQr, equipo.ubicacion);
        seleccionarEquipo(equipo);
        enfocarErrorFormulario(formulario);
      } else {
        equipoVerificado = equipo;
        mostrarEquipoVerificado(formulario, equipoVerificado);
        if (pasoActual === paneles.length) {
          actualizarResumen();
        }
      }
      if (formulario.dataset.equipoHistorialUrl) {
        const historial = await consultarEquipo(formulario.dataset.equipoHistorialUrl, codigoQr, signal);
        if (!signal.aborted) {
          equipoVerificado.incidencias = historial.incidencias;
          mostrarEquipoVerificado(formulario, equipoVerificado);
        }
      }
    } catch {
      if (!signal.aborted && !equipoVerificado) {
        mensajeErrorEquipo.textContent = "No se pudo recuperar el equipo del reporte. Búscalo nuevamente.";
        mensajeErrorEquipo.hidden = false;
      } else if (!signal.aborted && formulario.dataset.equipoHistorialUrl) {
        equipoVerificado.errorHistorial = true;
        mostrarEquipoVerificado(formulario, equipoVerificado);
      }
    }
  };

  const selectorEquipo = iniciarSelectorEquipoModal({
    codigoQr: entradaEquipo,
    activador: activadorEquipo,
    dialogo: document.querySelector("[data-selector-equipo-dialog]")
  }, (equipo) => {
    limpiarErrorCampo(activadorEquipo);
    mensajeErrorEquipo.hidden = true;
    if (equipo) {
      seleccionarEquipo(equipo);
      cargarDatosEquipo(equipo.codigoQr);
      return;
    }
    consultaEquipo?.abort();
    equipoVerificado = null;
    entradaEquipo.value = "";
    mostrarPaso(1);
  });

  botonSiguiente.addEventListener("click", () => {
    const panelActual = paneles.find((panel) => Number(panel.dataset.stepPanel) === pasoActual);
    if (!validarCampos(panelActual)) {
      return;
    }

    if (equipoVerificado) {
      mostrarPaso(Math.min(pasoActual + 1, paneles.length));
    }
  });

  botonAnterior.addEventListener("click", () => {
    mostrarPaso(Math.max(pasoActual - 1, 1));
  });

  [selectorCategoriaSintoma, selectorTipo, entradaBusquedaSintoma, entradaDescripcion, entradaSintomaPersonalizado].filter(Boolean).forEach((campo) => {
    campo.addEventListener("input", actualizarResumen);
    campo.addEventListener("change", actualizarResumen);
  });

  formulario.addEventListener("submit", (evento) => {
    if (pasoActual !== paneles.length || !equipoVerificado) {
      evento.preventDefault();
    }
  });

  mostrarPaso(pasoActual);

  if (entradaEquipo.value && formulario.dataset.qrInvalido !== "true") {
    cargarDatosEquipo(entradaEquipo.value, true);
  } else {
    enfocarErrorFormulario(formulario);
  }
};

inicializarContadores();
inicializarFormularioIncidencia();
