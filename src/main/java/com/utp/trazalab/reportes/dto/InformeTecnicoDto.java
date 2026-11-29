package com.utp.trazalab.reportes.dto;

import java.time.LocalDateTime;
import java.util.List;

public record InformeTecnicoDto(
        List<Barra> incidenciasPorEstado,
        List<Barra> causas,
        List<Barra> fallasPorCategoria,
        List<Barra> mantenimientosPorTipo,
        List<IncidenciaInforme> incidencias,
        List<MantenimientoInforme> mantenimientos,
        long fallasSinCorrectivo,
        List<FallaPendiente> pendientesCorrectivo,
        List<Preventivo> preventivos,
        List<EquipoPrioritario> equiposPrioritarios,
        List<String> recomendaciones,
        boolean detalleMantenimientos) {

    public long totalIncidencias() {
        return incidenciasPorEstado.stream().mapToLong(Barra::cantidad).sum();
    }

    public long incidenciasPendientes() {
        return incidenciasPorEstado.stream()
                .filter(estado -> "Registrada".equals(estado.etiqueta()) || "Atendida".equals(estado.etiqueta()))
                .mapToLong(Barra::cantidad).sum();
    }

    public long totalFallasConfirmadas() {
        return fallasPorCategoria.stream().mapToLong(Barra::cantidad).sum();
    }

    public long fallasConCorrectivo() {
        return totalFallasConfirmadas() - fallasSinCorrectivo;
    }

    public long totalMantenimientos() {
        return mantenimientosPorTipo.stream().mapToLong(Barra::cantidad).sum();
    }

    public record Barra(String etiqueta, long cantidad) {
    }

    public record IncidenciaInforme(Integer id, String codigoQr, LocalDateTime fecha, String estado, String descripcion, String causa, String resultado, String accion, boolean archivada) {
    }

    public record MantenimientoInforme(Integer id, String codigoQr, LocalDateTime fecha, String tipo, String trabajo, Integer incidenciaId, Integer fallaId, String componentes) {
    }

    public record FallaPendiente(Integer id, Integer incidenciaId, String codigoQr, String tipo, LocalDateTime fecha) {
    }

    public record Preventivo(String codigoQr, String aula, LocalDateTime ultimoPreventivo, Long dias) {
    }

    public record EquipoPrioritario(String codigoQr, String aula, long incidencias, long pendientes) {
    }
}
