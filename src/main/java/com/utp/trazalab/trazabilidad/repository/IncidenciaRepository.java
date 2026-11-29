package com.utp.trazalab.trazabilidad.repository;

import com.utp.trazalab.trazabilidad.model.Incidencia;
import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import com.utp.trazalab.trazabilidad.model.EstadoIncidencia;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IncidenciaRepository extends JpaRepository<Incidencia, Integer> {
    @EntityGraph(attributePaths = {"usuario", "computadora"})
    @Query("""
            SELECT incidencia
            FROM Incidencia incidencia
            JOIN incidencia.computadora computadora
            WHERE (
                :equipo = ''
                OR LOCATE(LOWER(:equipo), LOWER(computadora.codigoQr)) > 0
                OR LOCATE(LOWER(:equipo), LOWER(computadora.numeroSerie)) > 0
                OR LOCATE(LOWER(:equipo), LOWER(computadora.marca)) > 0
                OR LOCATE(LOWER(:equipo), LOWER(computadora.modelo)) > 0
            ) AND (:estado IS NULL OR incidencia.estado = :estado)
              AND (:causa IS NULL OR incidencia.causa = :causa)
              AND ((:activas = TRUE AND incidencia.fechaArchivo IS NULL)
                   OR (:archivadas = TRUE AND incidencia.fechaArchivo IS NOT NULL))
            ORDER BY incidencia.fechaRegistro DESC, incidencia.id DESC
            """)
    Page<Incidencia> buscar(@Param("equipo") String equipo, @Param("estado") EstadoIncidencia estado, @Param("causa") CausaIncidencia causa, @Param("activas") boolean activas, @Param("archivadas") boolean archivadas, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT incidencia FROM Incidencia incidencia WHERE incidencia.id = :id")
    Optional<Incidencia> buscarParaModificar(@Param("id") Integer id);

    @EntityGraph(attributePaths = {"usuario", "computadora"})
    Page<Incidencia> findAllByComputadora_IdOrderByFechaRegistroAscIdAsc(Integer computadoraId, Pageable pageable);

    @EntityGraph(attributePaths = {"usuario", "computadora"})
    Page<Incidencia> findAllByComputadora_IdOrderByFechaRegistroDescIdDesc(Integer computadoraId, Pageable pageable);

    @EntityGraph(attributePaths = {"usuario", "computadora"})
    List<Incidencia> findTop5ByComputadora_IdOrderByFechaRegistroDescIdDesc(Integer computadoraId);

}
