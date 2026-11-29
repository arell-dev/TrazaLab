package com.utp.trazalab.trazabilidad.repository;

import com.utp.trazalab.trazabilidad.model.Mantenimiento;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MantenimientoRepository extends JpaRepository<Mantenimiento, Integer> {
    @EntityGraph(attributePaths = {"computadora", "usuario"})
    List<Mantenimiento> findTop50ByOrderByFechaDescIdDesc();

    @EntityGraph(attributePaths = {"computadora", "usuario"})
    List<Mantenimiento> findAllByIncidenciaIdOrderByFechaDescIdDesc(Integer incidenciaId);

    @EntityGraph(attributePaths = {"computadora", "usuario"})
    @Query("""
            SELECT mantenimiento
            FROM Mantenimiento mantenimiento
            JOIN mantenimiento.computadora computadora
            WHERE (
                :equipo = ''
                OR LOCATE(LOWER(:equipo), LOWER(computadora.codigoQr)) > 0
                OR LOCATE(LOWER(:equipo), LOWER(computadora.numeroSerie)) > 0
                OR LOCATE(LOWER(:equipo), LOWER(computadora.marca)) > 0
                OR LOCATE(LOWER(:equipo), LOWER(computadora.modelo)) > 0
            ) AND (:tipo = '' OR mantenimiento.tipo = :tipo)
            ORDER BY mantenimiento.fecha DESC, mantenimiento.id DESC
            """)
    Page<Mantenimiento> buscar(@Param("equipo") String equipo, @Param("tipo") String tipo, Pageable pageable);
}
