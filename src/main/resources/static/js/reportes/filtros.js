import { iniciarSelectorEquipoModal } from "../componentes/selector-equipo-modal.js";

const formulario = document.querySelector("[data-reportes-filtros]");
const contenedor = document.querySelector("[data-reportes-contenedor]");
const exportacion = document.querySelector("[data-reportes-exportacion]");
const limpiar = document.querySelector("[data-reportes-limpiar]");
const estado = document.querySelector("[data-reportes-estado]");
const aviso = document.querySelector("[data-reportes-error]");
const resumenExportacion = exportacion.querySelector("summary");
const campoEquipo = formulario.elements.codigoQr;
const selectorEquipo = iniciarSelectorEquipoModal({
  codigoQr: campoEquipo,
  activador: formulario.querySelector("[data-abrir-equipo]"),
  dialogo: document.querySelector("[data-selector-equipo-dialog]")
}, () => cargarResultados(leerConsulta()));
const nombresFiltros = ["desde", "hasta", "codigoQr", "categoriaFallaId"];
let temporizador;
let solicitudActual;

function leerConsulta() {
  const consulta = new URLSearchParams();
  nombresFiltros.forEach((nombre) => {
    const valor = formulario.elements[nombre].value.trim();
    if (valor) {
      consulta.set(nombre, valor);
    }
  });
  return consulta;
}

function restaurarFormulario(consulta) {
  formulario.elements.desde.value = consulta.get("desde") ?? formulario.dataset.desdeInicial;
  formulario.elements.hasta.value = consulta.get("hasta") ?? formulario.dataset.hastaInicial;
  campoEquipo.value = consulta.get("codigoQr") ?? "";
  formulario.elements.categoriaFallaId.value = consulta.get("categoriaFallaId") ?? "";
  selectorEquipo.actualizarSeleccion(campoEquipo.value);
}

function bloquearExportacion() {
  exportacion.open = false;
  exportacion.dataset.bloqueado = "";
  resumenExportacion.setAttribute("aria-disabled", "true");
}

function actualizarExportacion(resultados) {
  const consulta = new URLSearchParams();
  nombresFiltros.forEach((nombre) => {
    if (resultados.dataset[nombre]) {
      consulta.set(nombre, resultados.dataset[nombre]);
    }
  });
  exportacion.querySelectorAll("[data-exportacion]").forEach((enlace) => {
    const url = new URL(enlace.dataset.exportacion, window.location.origin);
    url.search = consulta.toString();
    enlace.href = url.href;
  });
  exportacion.hidden = resultados.dataset.valido !== "true";
  delete exportacion.dataset.bloqueado;
  resumenExportacion.removeAttribute("aria-disabled");
}

function cancelarConsulta() {
  window.clearTimeout(temporizador);
  solicitudActual?.abort();
  solicitudActual = null;
}

function mostrarError(mensaje) {
  aviso.textContent = mensaje;
  aviso.hidden = false;
  estado.textContent = "";
}

async function cargarResultados(consulta, { cambiarHistorial = true, enfocarRecurrencias = false } = {}) {
  cancelarConsulta();
  bloquearExportacion();
  aviso.hidden = true;
  if (!formulario.checkValidity()) {
    contenedor.setAttribute("aria-busy", "false");
    mostrarError("Selecciona dos fechas válidas hasta hoy para actualizar el informe.");
    return;
  }

  const solicitud = new AbortController();
  solicitudActual = solicitud;
  contenedor.setAttribute("aria-busy", "true");
  estado.textContent = "Actualizando el informe.";

  try {
    const url = new URL(formulario.dataset.resultadosUrl, window.location.origin);
    url.search = consulta.toString();
    const respuesta = await fetch(url, { signal: solicitud.signal });
    if (!respuesta.ok || respuesta.redirected) {
      throw new Error("No se pudo consultar el informe.");
    }

    const html = await respuesta.text();
    if (solicitud.signal.aborted) {
      return;
    }
    const documento = new DOMParser().parseFromString(html, "text/html");
    const resultados = documento.querySelector("[data-reportes-resultados]");
    if (!resultados) {
      throw new Error("La respuesta no contiene el informe.");
    }

    contenedor.replaceChildren(resultados);
    actualizarExportacion(resultados);
    estado.textContent = resultados.dataset.valido === "true" ? "Informe actualizado." : "";

    if (cambiarHistorial) {
      const destino = new URL(formulario.action);
      if (resultados.dataset.pagina === "0") {
        consulta.delete("pagina");
      } else {
        consulta.set("pagina", resultados.dataset.pagina);
      }
      destino.search = consulta.toString();
      if (destino.href !== window.location.href) {
        window.history.pushState(null, "", destino);
      }
    }
    if (enfocarRecurrencias) {
      resultados.querySelector("[data-reportes-recurrencias]")?.focus();
    }
  } catch (error) {
    if (!solicitud.signal.aborted) {
      mostrarError("El informe sigue mostrando la consulta anterior. Para reintentar, cambia un filtro o vuelve a seleccionar el equipo.");
    }
  } finally {
    if (solicitudActual === solicitud) {
      solicitudActual = null;
      contenedor.setAttribute("aria-busy", "false");
    }
  }
}

function programarBusqueda() {
  cancelarConsulta();
  bloquearExportacion();
  temporizador = window.setTimeout(() => cargarResultados(leerConsulta()), 300);
}

function esClicNormal(evento) {
  return !evento.defaultPrevented && evento.button === 0 && !evento.ctrlKey && !evento.metaKey && !evento.shiftKey && !evento.altKey;
}

campoEquipo.addEventListener("input", (evento) => {
  if (!evento.isComposing) {
    programarBusqueda();
  }
});
campoEquipo.addEventListener("compositionstart", () => {
  cancelarConsulta();
  bloquearExportacion();
});
campoEquipo.addEventListener("compositionend", programarBusqueda);
campoEquipo.addEventListener("keydown", (evento) => {
  if (evento.key === "Enter" && !evento.isComposing) {
    evento.preventDefault();
    cargarResultados(leerConsulta());
  }
});

formulario.addEventListener("change", (evento) => {
  if (evento.target !== campoEquipo) {
    cargarResultados(leerConsulta());
  }
});

formulario.addEventListener("submit", (evento) => {
  evento.preventDefault();
  cargarResultados(leerConsulta());
});

limpiar.addEventListener("click", (evento) => {
  if (esClicNormal(evento)) {
    evento.preventDefault();
    const consulta = new URLSearchParams();
    restaurarFormulario(consulta);
    cargarResultados(consulta);
  }
});

contenedor.addEventListener("click", (evento) => {
  const equipo = evento.target.closest("[data-reportes-equipo]");
  if (equipo && esClicNormal(evento)) {
    evento.preventDefault();
    campoEquipo.value = equipo.dataset.reportesEquipo;
    selectorEquipo.actualizarSeleccion(campoEquipo.value);
    if (evento.detail === 0) {
      selectorEquipo.enfocarActivador();
    }
    cargarResultados(leerConsulta());
    return;
  }
  const enlace = evento.target.closest("[data-reportes-pagina]");
  if (!enlace || !esClicNormal(evento)) {
    return;
  }
  evento.preventDefault();
  const destino = new URL(enlace.href).searchParams;
  const consulta = leerConsulta();
  const mismosFiltros = nombresFiltros.every((nombre) => (destino.get(nombre)?.trim() ?? "") === (consulta.get(nombre) ?? ""));
  if (mismosFiltros) {
    consulta.set("pagina", destino.get("pagina"));
  }
  cargarResultados(consulta, { enfocarRecurrencias: true });
});

resumenExportacion.addEventListener("click", (evento) => {
  if ("bloqueado" in exportacion.dataset) {
    evento.preventDefault();
  }
});

document.addEventListener("click", (evento) => {
  if (evento.target.closest("[data-exportacion]")) {
    exportacion.open = false;
    resumenExportacion.focus();
  } else if (!exportacion.contains(evento.target)) {
    exportacion.open = false;
  }
});

exportacion.addEventListener("keydown", (evento) => {
  if (evento.key === "Escape" && exportacion.open) {
    evento.preventDefault();
    exportacion.open = false;
    resumenExportacion.focus();
  }
});

window.addEventListener("popstate", () => {
  const consulta = new URL(window.location.href).searchParams;
  restaurarFormulario(consulta);
  cargarResultados(consulta, { cambiarHistorial: false });
});
