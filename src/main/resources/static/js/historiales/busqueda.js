import { inicializarPanelFiltros } from "../componentes/panel-filtros.js";

const formulario = document.querySelector("[data-historial-busqueda]");
const campoEquipo = formulario.elements.equipo;
const filtros = formulario.querySelector("[data-historial-filtros]");
const criterios = Array.from(filtros.querySelectorAll("[data-historial-criterio]")).map((grupo) => ({
  nombre: grupo.dataset.historialCriterio,
  predeterminado: grupo.dataset.valorPredeterminado,
  opciones: Array.from(grupo.querySelectorAll("input[type='radio'], option"))
}));
const conteoFiltros = formulario.querySelector("[data-conteo-filtros]");
const contenedor = document.querySelector("[data-historial-contenedor]");
const conteo = document.querySelector("[data-historial-conteo]");
const error = document.querySelector("[data-historial-error]");
const aviso = error.querySelector("[data-historial-aviso]");
const reintentar = error.querySelector("[data-historial-reintentar]");
const errorFiltro = document.querySelector("[data-historial-error-filtro]");
let temporizador;
let solicitudActual;
let ultimaConsulta;

inicializarPanelFiltros(formulario.querySelector(".filtro-equipos"));

function actualizarConteoFiltros() {
  const configurados = criterios.filter(({ nombre, predeterminado }) => formulario.elements[nombre].value !== predeterminado);
  conteoFiltros.textContent = String(configurados.length);
}

function prepararConsulta(pagina = "0") {
  const consulta = new URLSearchParams();
  const equipo = campoEquipo.value.trim();
  if (equipo) {
    consulta.set("equipo", equipo);
  }
  criterios.forEach(({ nombre, predeterminado }) => {
    const valor = formulario.elements[nombre].value;
    if (valor !== predeterminado) {
      consulta.set(nombre, valor);
    }
  });
  if (pagina !== "0") {
    consulta.set("pagina", pagina);
  }
  return consulta;
}

function coincidenCriterios(primera, segunda) {
  return (primera.get("equipo") ?? "") === (segunda.get("equipo") ?? "")
    && criterios.every(({ nombre, predeterminado }) => (primera.get(nombre) ?? predeterminado) === (segunda.get(nombre) ?? predeterminado));
}

function cancelarConsulta() {
  clearTimeout(temporizador);
  solicitudActual?.abort();
}

function actualizarUrl(consulta, pagina, modoHistorial) {
  const url = new URL(formulario.action);
  url.search = consulta.toString();
  if (pagina === "0") {
    url.searchParams.delete("pagina");
  } else {
    url.searchParams.set("pagina", pagina);
  }
  if (url.href !== window.location.href) {
    window.history[modoHistorial](null, "", url);
  }
}

async function cargarResultados(consulta, modoHistorial = "pushState") {
  cancelarConsulta();
  ultimaConsulta = { consulta, modoHistorial };
  const solicitud = new AbortController();
  solicitudActual = solicitud;
  error.hidden = true;
  aviso.textContent = "";
  contenedor.setAttribute("aria-busy", "true");

  try {
    const url = new URL(formulario.dataset.historialBusqueda, window.location.origin);
    url.search = consulta.toString();
    const respuesta = await fetch(url, { signal: solicitud.signal });
    if (!respuesta.ok || respuesta.redirected) {
      throw new Error("La consulta del historial falló");
    }

    const html = await respuesta.text();
    if (solicitud.signal.aborted) {
      return;
    }
    const documento = new DOMParser().parseFromString(html, "text/html");
    const resultados = documento.querySelector("[data-historial-resultados]");
    if (!resultados) {
      throw new Error("La respuesta no contiene el historial");
    }

    const enfocarPagina = Boolean(document.activeElement?.closest("[data-historial-pagina], [data-pagina-actual]"));
    contenedor.replaceChildren(resultados);
    const total = resultados.dataset.total;
    conteo.textContent = `${total} ${total === "1" ? "registro" : "registros"}`;
    if (enfocarPagina) {
      (resultados.querySelector("[data-pagina-actual]") ?? campoEquipo).focus();
    }
    if (errorFiltro) {
      errorFiltro.hidden = true;
    }
    actualizarUrl(consulta, resultados.dataset.pagina, modoHistorial);
  } catch (fallo) {
    if (!solicitud.signal.aborted) {
      error.hidden = false;
      aviso.textContent = "No se actualizó el historial. Se muestran los resultados anteriores.";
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
  temporizador = setTimeout(() => cargarResultados(prepararConsulta()), 300);
}

campoEquipo.addEventListener("input", (evento) => {
  if (evento.isComposing) {
    cancelarConsulta();
  } else {
    programarBusqueda();
  }
});
campoEquipo.addEventListener("compositionstart", cancelarConsulta);
campoEquipo.addEventListener("compositionend", programarBusqueda);

filtros.addEventListener("change", () => {
  actualizarConteoFiltros();
  cargarResultados(prepararConsulta());
});
formulario.addEventListener("submit", (evento) => {
  evento.preventDefault();
  cargarResultados(prepararConsulta());
});

contenedor.addEventListener("click", (evento) => {
  const enlace = evento.target.closest("[data-historial-pagina]");
  if (!enlace || evento.defaultPrevented || evento.button !== 0 || evento.metaKey || evento.ctrlKey || evento.shiftKey || evento.altKey) {
    return;
  }

  evento.preventDefault();
  const destino = new URL(enlace.href).searchParams;
  const actuales = prepararConsulta();
  cargarResultados(coincidenCriterios(destino, actuales) ? prepararConsulta(destino.get("pagina") ?? "0") : actuales);
});

reintentar.addEventListener("click", () => {
  campoEquipo.focus();
  const { consulta, modoHistorial } = ultimaConsulta;
  const actuales = prepararConsulta();
  if (coincidenCriterios(consulta, actuales)) {
    cargarResultados(consulta, modoHistorial);
  } else {
    cargarResultados(actuales);
  }
});

window.addEventListener("popstate", () => {
  const consulta = new URL(window.location.href).searchParams;
  campoEquipo.value = consulta.get("equipo")?.trim() ?? "";
  criterios.forEach(({ nombre, predeterminado, opciones }) => {
    const filtro = consulta.get(nombre)?.trim().toLowerCase();
    const opcion = opciones.find((candidata) => candidata.value.toLowerCase() === filtro)
      ?? opciones.find((candidata) => candidata.value === predeterminado);
    if (opcion instanceof HTMLOptionElement) {
      opcion.selected = true;
    } else {
      opcion.checked = true;
    }
  });
  actualizarConteoFiltros();
  cargarResultados(prepararConsulta(consulta.get("pagina") ?? "0"), "replaceState");
});
