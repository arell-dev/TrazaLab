package com.utp.trazalab.monitor;

import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

public record EventoMonitor(UUID id, String tipo, String fuente, Instant observadoUtc, Instant recibidoUtc, JsonNode datos) {
}
