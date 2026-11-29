const crearElementoTexto = (nombre, clases, texto) => {
  const elemento = document.createElement(nombre);
  elemento.className = clases;
  elemento.textContent = texto;

  return elemento;
};

const formatearFechaIncidencia = (fechaRegistro) => {
  const fecha = new Date(fechaRegistro);

  if (Number.isNaN(fecha.getTime())) {
    return "Fecha no disponible";
  }

  return new Intl.DateTimeFormat("es-PE", {
    dateStyle: "medium",
    timeStyle: "short"
  }).format(fecha);
};

const etiquetasEstadoIncidencia = {
  registrada: "Registrada",
  atendida: "Atendida",
  cerrada: "Cerrada",
  archivada: "Archivada"
};

const etiquetasCausaIncidencia = {
  ACCION_HUMANA: "Acción humana",
  FALTA_MANTENIMIENTO: "Falta de mantenimiento",
  SISTEMA_CONFIGURACION: "Sistema o configuración",
  COMPONENTE: "Componente",
  POR_DETERMINAR: "Por determinar"
};

const crearIconoIncidencia = (estadoClave) => {
  const icono = document.createElement("span");
  icono.className = "registro-item__icono";
  icono.dataset.registroColor = estadoClave;
  icono.setAttribute("aria-hidden", "true");

  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24");

  const uso = document.createElementNS("http://www.w3.org/2000/svg", "use");
  uso.setAttribute("href", "/images/iconos-tecnicos.svg#incidencia");
  svg.append(uso);
  icono.append(svg);

  return icono;
};

const renderizarHistorialEquipo = (lista, mensajeVacio, { incidencias, errorHistorial }) => {
  lista.replaceChildren();
  const registros = Array.isArray(incidencias) ? incidencias : [];
  mensajeVacio.hidden = !errorHistorial && (!Array.isArray(incidencias) || registros.length > 0);
  mensajeVacio.textContent = errorHistorial
    ? "No se pudieron consultar las incidencias recientes."
    : "No hay incidencias anteriores registradas para este equipo.";

  registros.forEach((incidencia) => {
    const elemento = document.createElement("li");
    elemento.className = "registro-item registro-con-enlace";

    const estadoClave = incidencia.archivada
      ? "archivada"
      : String(incidencia.estado || "registrada").toLowerCase();
    const estado = crearElementoTexto(
      "span",
      "registro-item__estado",
      etiquetasEstadoIncidencia[estadoClave] || "Estado no disponible"
    );
    estado.dataset.registroColor = estadoClave;

    const encabezado = document.createElement("div");
    encabezado.className = "registro-item__cabecera";
    encabezado.append(estado);

    const causa = etiquetasCausaIncidencia[incidencia.causa] || "Por determinar";
    encabezado.append(crearElementoTexto("span", "registro-item__causa", causa));

    const contenido = document.createElement("div");
    contenido.className = "registro-item__contenido";
    contenido.append(encabezado);
    contenido.append(crearElementoTexto(
      "p",
      "registro-item__descripcion",
      incidencia.descripcion || "Sin descripción"
    ));

    const metadatos = document.createElement("div");
    metadatos.className = "registro-item__meta";
    const fecha = crearElementoTexto("time", "registro-item__fecha", formatearFechaIncidencia(incidencia.fechaRegistro));
    fecha.dateTime = incidencia.fechaRegistro || "";
    metadatos.append(fecha);
    contenido.append(metadatos);

    const detalle = crearElementoTexto("a", "btn btn-outline-secondary btn-sm registro-item__detalle", "Ver detalle");
    detalle.href = `/incidencias/${encodeURIComponent(incidencia.id)}`;
    detalle.setAttribute("aria-label", `Ver detalle de incidencia #${incidencia.id}`);

    elemento.append(crearIconoIncidencia(estadoClave), contenido, detalle);
    lista.append(elemento);
  });
};

export const mostrarEquipoVerificado = (formulario, equipo) => {
  const estado = formulario.querySelector("[data-equipo-estado]");
  const nombreEstado = equipo.estado || "Estado no disponible";
  const fabricanteModelo = [equipo.marca, equipo.modelo]
    .filter((valor) => typeof valor === "string" && valor.trim())
    .join(" ");

  formulario.querySelector("[data-equipo-titulo]").textContent = `Equipo ${equipo.codigoQr}`;
  estado.textContent = nombreEstado;
  estado.className = nombreEstado === "operativa"
    ? "badge rounded-pill text-bg-success"
    : "badge rounded-pill text-bg-warning";
  estado.hidden = !equipo.estado;
  formulario.querySelector("[data-equipo-serie]").textContent = equipo.numeroSerie || "No registrado";
  formulario.querySelector("[data-equipo-modelo]").textContent = fabricanteModelo || "No registrado";
  formulario.querySelector("[data-equipo-ubicacion]").textContent = equipo.ubicacion || "No registrada";
  const historial = formulario.querySelector("[data-equipo-historial]");
  const historialVacio = formulario.querySelector("[data-historial-vacio]");
  if (historial && historialVacio) {
    renderizarHistorialEquipo(historial, historialVacio, equipo);
  }
};
