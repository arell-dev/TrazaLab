package com.utp.trazalab.trazabilidad.dto;

import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import java.util.List;

public record SugerenciaDiagnosticoDto(CausaIncidencia causa, List<String> comprobaciones) {
}
