package com.utp.trazalab.monitor;

import java.time.Instant;

public record MonitoreoSenal(int computadoraId, int ubicacionId, Instant ultimaComunicacion) {
}
