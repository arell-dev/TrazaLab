package com.utp.trazalab.monitor;

import java.util.List;
import tools.jackson.databind.JsonNode;

public record DetalleMonitor(EstadoMonitor estado, JsonNode inventario, List<EventoMonitor> eventos) {
}
