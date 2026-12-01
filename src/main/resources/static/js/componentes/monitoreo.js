const etiquetasConectividad = {
  EN_LINEA: "En línea",
  SIN_COMUNICACION: "Sin comunicación",
  DESCONOCIDA: "Desconocida"
};

const etiquetasEnergia = {
  ENCENDIDA: "Encendida",
  APAGADO_NOTIFICADO: "Apagado notificado por Windows",
  DESCONOCIDA: "Desconocida"
};

const etiquetasEventos = {
  INICIO: "Inicio de Windows",
  ARRANQUE: "Inicio de Windows",
  APAGADO: "Apagado notificado por Windows",
  APAGADO_ORDENADO: "Apagado notificado por Windows",
  CIERRE_INESPERADO: "Cierre inesperado informado por Windows",
  APAGADO_INESPERADO: "Cierre inesperado informado por Windows",
  PNP_CONECTADO: "Componente conectado",
  PNP_DESCONECTADO: "Componente retirado",
  INVENTARIO: "Inventario actualizado",
  WINDOWS: "Evento de Windows"
};

const formatoFecha = new Intl.DateTimeFormat("es-PE", { dateStyle: "short", timeStyle: "medium", timeZone: "America/Lima" });

function etiqueta(etiquetas, clave, alternativa = "Desconocida") {
  return Object.hasOwn(etiquetas, clave) ? etiquetas[clave] : alternativa;
}

function presentarFecha(valor) {
  const fecha = valor ? new Date(valor) : null;
  return fecha && Number.isFinite(fecha.getTime()) ? formatoFecha.format(fecha) : "Sin registro";
}

export function actualizarHoraMonitoreo(contenedor, momento) {
  if (!contenedor || typeof momento !== "string" || !Number.isFinite(Date.parse(momento))) {
    return;
  }

  const anterior = contenedor.querySelector("time");
  if (anterior && Date.parse(anterior.dateTime) >= Date.parse(momento)) {
    return;
  }

  const hora = anterior || document.createElement("time");
  hora.dateTime = momento;
  hora.textContent = presentarFecha(momento);
  if (!anterior) {
    contenedor.replaceChildren(hora);
  }
  contenedor.hidden = false;
}

export function iniciarFlujoMonitoreo(ruta, actualizar, registrarSenal) {
  let destino;
  let fuente;
  let reintento;

  function cerrar() {
    clearTimeout(reintento);
    reintento = null;
    fuente?.close();
    fuente = null;
  }

  function conectar() {
    if (!destino || document.hidden || fuente || !window.EventSource) {
      return;
    }

    const nuevaFuente = new EventSource(destino);
    fuente = nuevaFuente;
    const recibir = () => {
      if (fuente === nuevaFuente && !document.hidden) {
        actualizar();
      }
    };
    nuevaFuente.addEventListener("sincronizar", recibir);
    nuevaFuente.addEventListener("cambio", recibir);
    nuevaFuente.addEventListener("senal", (evento) => {
      if (fuente !== nuevaFuente || document.hidden || !registrarSenal) {
        return;
      }
      try {
        registrarSenal(JSON.parse(evento.data));
      } catch {
        actualizar();
      }
    });
    nuevaFuente.addEventListener("error", () => {
      if (fuente === nuevaFuente && nuevaFuente.readyState === EventSource.CLOSED) {
        cerrar();
        reintento = setTimeout(conectar, 5000);
      }
    });
  }

  document.addEventListener("visibilitychange", () => {
    if (document.hidden) {
      cerrar();
    } else {
      conectar();
    }
  });
  window.addEventListener("pagehide", cerrar);
  window.addEventListener("pageshow", conectar);

  return (filtro) => {
    const url = filtro ? new URL(ruta, window.location.origin) : null;
    if (url) {
      url.search = new URLSearchParams(filtro).toString();
    }
    if (url?.href === destino) {
      return;
    }
    cerrar();
    destino = url?.href;
    conectar();
  };
}

function textoComponente(componente) {
  return [componente.tipo, componente.nombre || componente.modelo, componente.fabricante, componente.numeroSerie]
    .filter((valor) => typeof valor === "string" && valor.trim())
    .join(" · ");
}

function textoEvento(evento) {
  const tipo = etiqueta(etiquetasEventos, evento.tipo, evento.tipo || "Evento de Windows");
  return [presentarFecha(evento.observadoUtc), tipo, evento.datos?.descripcion, evento.fuente].filter(Boolean).join(" · ");
}

function mostrarLista(lista, elementos, texto, vacio) {
  if (!lista) {
    return;
  }
  const textos = elementos.map(texto).filter(Boolean);
  lista.replaceChildren(...(textos.length ? textos : [vacio]).map((valor) => {
    const fila = document.createElement("li");
    fila.textContent = valor;
    return fila;
  }));
}

export function iniciarPanelMonitoreo(panel) {
  if (!panel) {
    return () => {};
  }

  const aviso = panel.querySelector("[data-monitoreo-aviso]");
  const contenido = panel.querySelector("[data-monitoreo-datos]");
  const conectividad = panel.querySelector("[data-monitoreo-conectividad]");
  const energia = panel.querySelector("[data-monitoreo-energia]");
  const comunicacion = panel.querySelector("[data-monitoreo-comunicacion]");
  const mantenimiento = panel.querySelector("[data-monitoreo-mantenimiento]");
  const componentes = panel.querySelector("[data-monitoreo-componentes]");
  const eventos = panel.querySelector("[data-monitoreo-eventos]");
  const detalle = panel.dataset.detalleMonitor === "true";
  let codigoQr;
  let solicitud;
  let pendiente = false;
  const seleccionarFlujo = iniciarFlujoMonitoreo(panel.dataset.urlFlujo, consultar, (senales) => {
    senales.forEach((senal) => actualizarHoraMonitoreo(comunicacion, senal.ultimaComunicacion));
  });

  function mostrar(datos) {
    const estado = detalle ? datos.estado : datos;
    contenido.hidden = !estado.instalado;
    aviso.hidden = estado.instalado;
    if (!estado.instalado) {
      aviso.textContent = "Este equipo todavía no tiene un monitor vinculado.";
      return;
    }

    conectividad.textContent = etiqueta(etiquetasConectividad, estado.conectividad);
    energia.textContent = etiqueta(etiquetasEnergia, estado.energia);
    actualizarHoraMonitoreo(comunicacion, estado.ultimaComunicacion);
    mantenimiento.textContent = estado.mantenimientoActivo
      ? ["Activo", estado.mantenimientoAutor, estado.mantenimientoDesde && presentarFecha(estado.mantenimientoDesde)].filter(Boolean).join(" · ")
      : "Inactivo";

    if (detalle) {
      const inventario = datos.inventario?.componentes || datos.inventario;
      mostrarLista(componentes, Array.isArray(inventario) ? inventario : [], textoComponente, "Inventario aún no recibido.");
      mostrarLista(eventos, datos.eventos || [], textoEvento, "Aún no hay eventos registrados.");
    }
  }

  async function consultar() {
    if (!codigoQr || document.hidden) {
      return;
    }
    if (solicitud) {
      pendiente = true;
      return;
    }
    const actual = new AbortController();
    solicitud = actual;
    const base = new URL(panel.dataset.urlMonitoreo, window.location.origin);
    const url = new URL(`${encodeURIComponent(codigoQr)}/${detalle ? "detalle" : "resumen"}`, base);
    try {
      const respuesta = await fetch(url, { headers: { Accept: "application/json" }, signal: actual.signal });
      if (respuesta.redirected || respuesta.status === 401 || respuesta.status === 403) {
        if (solicitud === actual) {
          contenido.hidden = true;
          seleccionarFlujo(null);
          throw new Error("La sesión ya no permite consultar el monitor.");
        }
        return;
      }
      if (!respuesta.ok) {
        throw new Error("No se pudo consultar el monitor.");
      }
      const datos = await respuesta.json();
      if (solicitud === actual) {
        mostrar(datos);
      }
    } catch (error) {
      if (solicitud === actual && !actual.signal.aborted) {
        aviso.textContent = error instanceof TypeError ? "No se pudo comunicar con TrazaLab." : error.message;
        aviso.hidden = false;
      }
    } finally {
      if (solicitud === actual) {
        solicitud = null;
        if (pendiente) {
          pendiente = false;
          consultar();
        }
      }
    }
  }

  return (codigo) => {
    if (codigo === codigoQr) {
      return;
    }
    solicitud?.abort();
    solicitud = null;
    pendiente = false;
    codigoQr = codigo;
    comunicacion.textContent = "Sin registro";
    panel.hidden = !codigoQr;
    contenido.hidden = true;
    aviso.textContent = "Consultando el monitor…";
    aviso.hidden = false;
    seleccionarFlujo(codigoQr ? { codigoQr } : null);
    consultar();
  };
}

document.querySelectorAll("[data-monitoreo-panel][data-codigo-qr]").forEach((panel) => {
  iniciarPanelMonitoreo(panel)(panel.dataset.codigoQr);
});
