package com.utp.trazalab.trazabilidad.repository;

import com.utp.trazalab.trazabilidad.model.Falla;
import com.utp.trazalab.trazabilidad.model.EstadoVerificacionFalla;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FallaRepository extends JpaRepository<Falla, Integer> {
    @EntityGraph(attributePaths = {"tipo", "verificadaPor"})
    List<Falla> findAllByIncidencia_IdOrderByIdDesc(Integer incidenciaId);

    boolean existsByIncidencia_IdAndEstadoVerificacion(Integer incidenciaId, EstadoVerificacionFalla estadoVerificacion);

    boolean existsByIncidencia_IdAndTipo_IdAndEstadoVerificacionAndEvidenciaVerificacion(Integer incidenciaId, Integer tipoId, EstadoVerificacionFalla estadoVerificacion, String evidencia);
}
