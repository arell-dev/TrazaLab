import { iniciarSelectorEquipoModal } from "../componentes/selector-equipo-modal.js";
import { enfocarErrorFormulario, limpiarErrorCampo, mostrarErrorCampo, validarCampos } from "../componentes/validacion-formularios.js";
import { iniciarPanelMonitoreo } from "../componentes/monitoreo.js";

const contarCaracteres = (formulario) => {
  const campo = formulario.querySelector("#descripcion");
  const contador = formulario.querySelector("[data-conteo-caracteres]");

  const actualizar = () => {
    contador.textContent = String(campo.value.length);
  };

  campo.addEventListener("input", actualizar);
  actualizar();
};

const iniciarAsistente = (formulario) => {
  const paneles = Array.from(formulario.querySelectorAll("[data-step-panel]"));
  const incidenciaId = formulario.dataset.incidenciaId;
  const indicadores = Array.from(formulario.querySelectorAll("[data-step-indicator]"));
  const entradaEquipo = formulario.querySelector("#codigoQr");
  const buscadorEquipo = incidenciaId
    ? formulario.querySelector("#busqueda-equipo")
    : formulario.querySelector("[data-abrir-equipo]");
  const botonAnterior = formulario.querySelector("[data-step-back]");
  const botonSiguiente = formulario.querySelector("[data-step-next]");
  const botonGuardar = formulario.querySelector("[data-step-submit]");
  const botonCancelar = formulario.querySelector("[data-step-cancel]");
  const selectorTipo = formulario.querySelector("#tipo");
  const selectorFalla = formulario.querySelector("#fallaId");
  const grupoFalla = formulario.querySelector("[data-grupo-falla]");
  const selectorAccion = formulario.querySelector("#accionComponente");
  const selectorComponente = formulario.querySelector("#serieComponenteActual");
  const grupoActual = formulario.querySelector("[data-serie-actual]");
  const grupoNuevo = formulario.querySelector("[data-componente-nuevo]");
  const datosComponenteNuevo = grupoNuevo.querySelectorAll("input");
  const resumenEquipo = formulario.querySelector("[data-resumen-equipo]");
  const resumenTipo = formulario.querySelector("[data-resumen-tipo]");
  const resumenFalla = formulario.querySelector("[data-resumen-falla]");
  const resumenTrabajo = formulario.querySelector("[data-resumen-descripcion]");
  const resumenComponente = formulario.querySelector("[data-resumen-componente]");
  const panelEquipo = formulario.querySelector("[data-equipo-resumen]");
  const seleccionarMonitor = iniciarPanelMonitoreo(panelEquipo.querySelector("[data-monitoreo-panel]"));
  const errorEquipo = formulario.querySelector("[data-equipo-error]");
  const indicadorCarga = formulario.querySelector("[data-equipo-cargando]");
  const botonReintentar = formulario.querySelector("[data-equipo-reintentar]");
  let borradorEquipo = {
    falla: formulario.dataset.initialFalla || "",
    componente: formulario.dataset.initialComponente || ""
  };
  let equipoVerificado = null;
  let consultaEquipo;
  let pasoActual = 1;

  const rellenarOpciones = (selector, opciones, texto, valor) => {
    selector.replaceChildren(new Option(texto, ""));
    opciones.forEach((opcion) => selector.add(opcion));
    if (opciones.some((opcion) => opcion.value === valor)) {
      selector.value = valor;
    }
  };

  const actualizarResumenEquipo = (equipo) => {
    formulario.querySelector("[data-equipo-titulo]").textContent = equipo.codigoQr;
    formulario.querySelector("[data-equipo-modelo]").textContent = [equipo.marca, equipo.modelo].filter(Boolean).join(" ");
    formulario.querySelector("[data-equipo-ubicacion]").textContent = equipo.ubicacion || "Sin ubicación";
    formulario.querySelector("[data-equipo-serie]").textContent = equipo.numeroSerie || "Sin serie";
  };

  const aplicarReglasComponentes = () => {
    const accion = selectorAccion.value;
    const requiereActual = ["intervenido", "reemplazado", "retirado"].includes(accion);
    const requiereNuevo = ["instalado", "reemplazado"].includes(accion);
    grupoActual.hidden = !requiereActual;
    grupoNuevo.hidden = !requiereNuevo;
    selectorComponente.required = requiereActual;
    selectorComponente.disabled = !requiereActual;
    datosComponenteNuevo.forEach((campo) => {
      campo.required = requiereNuevo;
      campo.disabled = !requiereNuevo;
    });
  };

  const actualizarReglasFalla = () => {
    const esCorrectivo = selectorTipo.value === "correctivo";
    grupoFalla.hidden = !esCorrectivo;
    selectorFalla.required = esCorrectivo;
    selectorFalla.disabled = !esCorrectivo || !equipoVerificado;
  };

  const actualizarContinuar = () => {
    botonSiguiente.disabled = pasoActual === 1 && !indicadorCarga.hidden;
  };

  const actualizarResumen = () => {
    resumenEquipo.textContent = equipoVerificado?.codigoQr || "Sin verificar";
    resumenTipo.textContent = selectorTipo.selectedOptions[0]?.textContent.trim() || "—";
    resumenFalla.textContent = selectorTipo.value === "correctivo"
      ? selectorFalla.selectedOptions[0]?.textContent.trim() || "Ninguna"
      : "Ninguna";
    resumenTrabajo.textContent = formulario.querySelector("#descripcion").value.trim() || "—";
    const componenteNuevo = Array.from(datosComponenteNuevo)
      .filter((campo) => !campo.disabled)
      .map((campo) => campo.value.trim())
      .join(" · ");
    resumenComponente.textContent = selectorAccion.value
      ? [selectorAccion.selectedOptions[0]?.textContent, selectorComponente.disabled ? "" : selectorComponente.selectedOptions[0]?.textContent, componenteNuevo]
        .filter(Boolean)
        .join(" · ")
      : "Sin cambios";
  };

  const mostrarPaso = (numero) => {
    const pasoAnterior = pasoActual;
    pasoActual = numero;
    paneles.forEach((panel) => {
      panel.hidden = Number(panel.dataset.stepPanel) !== numero;
    });
    indicadores.forEach((indicador) => {
      const paso = Number(indicador.dataset.stepIndicator);
      indicador.classList.toggle("is-active", paso === numero);
      indicador.classList.toggle("is-complete", paso < numero);
      indicador.disabled = paso > numero;
      indicador.removeAttribute("aria-current");
      indicador.removeAttribute("aria-disabled");
      if (paso === numero) {
        indicador.setAttribute("aria-current", "step");
        indicador.setAttribute("aria-disabled", "true");
      }
    });
    botonAnterior.hidden = numero === 1;
    botonCancelar.hidden = numero !== 1;
    botonSiguiente.hidden = numero === paneles.length;
    botonGuardar.hidden = numero !== paneles.length;
    panelEquipo.hidden = numero === 1 || !equipoVerificado;
    seleccionarMonitor(panelEquipo.hidden ? null : equipoVerificado.codigoQr);
    actualizarContinuar();
    if (numero === paneles.length) {
      actualizarResumen();
    }
    if (pasoAnterior !== numero) {
      paneles.find((panel) => Number(panel.dataset.stepPanel) === numero)
        ?.querySelector("h2")?.focus({ preventScroll: true });
      window.scrollTo(0, 0);
    }
  };

  const cargarEquipo = async (codigoQr) => {
    consultaEquipo?.abort();
    consultaEquipo = new AbortController();
    const { signal } = consultaEquipo;
    const endpoint = new URL(formulario.dataset.equipoUrl, window.location.origin);
    endpoint.searchParams.set("codigoQr", codigoQr);
    if (incidenciaId) {
      endpoint.searchParams.set("incidenciaId", incidenciaId);
    }
    if (borradorEquipo.falla) {
      endpoint.searchParams.set("fallaId", borradorEquipo.falla);
    }
    errorEquipo.hidden = true;
    botonReintentar.hidden = true;
    indicadorCarga.hidden = false;
    actualizarContinuar();

    try {
      const respuesta = await fetch(endpoint, { headers: { Accept: "application/json" }, signal });
      const datos = await respuesta.json().catch(() => ({}));
      if (!respuesta.ok) {
        throw new Error(datos.detail || "No se encontró el equipo.");
      }
      if (signal.aborted) {
        return;
      }

      equipoVerificado = datos.equipo;
      entradaEquipo.value = equipoVerificado.codigoQr;
      selectorEquipo?.actualizarSeleccion(equipoVerificado.codigoQr, equipoVerificado.ubicacion);
      actualizarResumenEquipo(equipoVerificado);
      panelEquipo.hidden = pasoActual === 1;
      seleccionarMonitor(panelEquipo.hidden ? null : equipoVerificado.codigoQr);
      rellenarOpciones(selectorFalla, datos.fallas.map((falla) => new Option(
        `#${falla.id} · ${falla.tipoFalla} · ${falla.descripcion}`,
        String(falla.id)
      )), datos.fallas.length ? "Selecciona una falla" : "Sin fallas confirmadas", borradorEquipo.falla);
      rellenarOpciones(selectorComponente, datos.componentes.map((componente) => new Option(
        `${componente.tipo} · ${componente.nombre} · ${componente.numeroSerie}`,
        componente.numeroSerie
      )), datos.componentes.length ? "Selecciona un componente" : "Sin componentes instalados", borradorEquipo.componente);
      aplicarReglasComponentes();
      actualizarReglasFalla();
    } catch (error) {
      if (!signal.aborted) {
        errorEquipo.textContent = error instanceof TypeError
          ? "No se pudieron cargar las fallas y los componentes. Comprueba la conexión."
          : error.message || "No se pudo consultar el equipo.";
        errorEquipo.hidden = false;
        botonReintentar.hidden = false;
      }
    } finally {
      if (!signal.aborted) {
        indicadorCarga.hidden = true;
        actualizarContinuar();
      }
    }
  };

  const descartarSeleccionesDeEquipo = () => {
    borradorEquipo = {};
    equipoVerificado = null;
    panelEquipo.hidden = true;
    seleccionarMonitor(null);
    selectorAccion.value = "";
    datosComponenteNuevo.forEach((campo) => {
      campo.value = "";
      limpiarErrorCampo(campo);
    });
    [selectorFalla, selectorComponente, selectorAccion].forEach(limpiarErrorCampo);
    selectorFalla.replaceChildren(new Option("Selecciona un equipo", ""));
    selectorComponente.replaceChildren(new Option("Selecciona un equipo", ""));
    actualizarReglasFalla();
    aplicarReglasComponentes();
    actualizarContinuar();
  };

  const selectorEquipo = incidenciaId ? null : iniciarSelectorEquipoModal({
    codigoQr: entradaEquipo,
    activador: buscadorEquipo,
    dialogo: document.querySelector("[data-selector-equipo-dialog]")
  }, (equipo) => {
    limpiarErrorCampo(buscadorEquipo);
    if (equipo) {
      if (entradaEquipo.value.toLowerCase() !== equipo.codigoQr.toLowerCase()) {
        descartarSeleccionesDeEquipo();
      }
      entradaEquipo.value = equipo.codigoQr;
      if (!equipoVerificado) {
        cargarEquipo(equipo.codigoQr);
      }
      return;
    }
    consultaEquipo?.abort();
    entradaEquipo.value = "";
    descartarSeleccionesDeEquipo();
    indicadorCarga.hidden = true;
    errorEquipo.hidden = true;
    botonReintentar.hidden = true;
    actualizarContinuar();
  });
  botonReintentar.addEventListener("click", () => cargarEquipo(entradaEquipo.value));
  selectorTipo.addEventListener("change", () => {
    actualizarReglasFalla();
    if (selectorFalla.disabled) {
      limpiarErrorCampo(selectorFalla);
    }
  });
  selectorAccion.addEventListener("change", () => {
    aplicarReglasComponentes();
    [selectorComponente, ...datosComponenteNuevo].filter((campo) => campo.disabled).forEach(limpiarErrorCampo);
  });
  indicadores.forEach((indicador) => {
    indicador.addEventListener("click", () => {
      const paso = Number(indicador.dataset.stepIndicator);
      if (paso < pasoActual) {
        mostrarPaso(paso);
      }
    });
  });

  botonSiguiente.addEventListener("click", () => {
    if (pasoActual === 1 && !equipoVerificado) {
      if (!botonReintentar.hidden) {
        botonReintentar.focus();
      } else {
        mostrarErrorCampo(buscadorEquipo, "Selecciona el equipo del mantenimiento.");
        buscadorEquipo.focus();
      }
      return;
    }
    const panelActual = paneles[pasoActual - 1];
    if (validarCampos(panelActual)) {
      mostrarPaso(Math.min(pasoActual + 1, paneles.length));
    }
  });

  botonAnterior.addEventListener("click", () => mostrarPaso(Math.max(pasoActual - 1, 1)));
  formulario.addEventListener("submit", (evento) => {
    if (pasoActual !== paneles.length || !equipoVerificado) {
      evento.preventDefault();
    }
  });

  actualizarReglasFalla();
  aplicarReglasComponentes();
  contarCaracteres(formulario);
  if (entradaEquipo.value && formulario.dataset.qrInvalido !== "true") {
    const pasoInicial = Number(formulario.dataset.initialStep);
    cargarEquipo(entradaEquipo.value).then(() => {
      if (pasoInicial > 1 && equipoVerificado) {
        mostrarPaso(pasoInicial);
      }
      enfocarErrorFormulario(formulario);
    });
  } else {
    enfocarErrorFormulario(formulario);
  }
};

document.querySelectorAll("#formulario-mantenimiento").forEach(iniciarAsistente);
