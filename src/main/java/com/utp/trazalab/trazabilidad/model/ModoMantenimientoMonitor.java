package com.utp.trazalab.trazabilidad.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Subselect;

@Entity
@Immutable
@Subselect("SELECT modo_id, computadora_id FROM monitor_modo_mantenimiento WHERE fin IS NULL")
public class ModoMantenimientoMonitor {
    @Id
    @Column(name = "modo_id")
    private UUID id;

    @Column(name = "computadora_id", nullable = false)
    private int computadoraId;

    protected ModoMantenimientoMonitor() {
    }
}
