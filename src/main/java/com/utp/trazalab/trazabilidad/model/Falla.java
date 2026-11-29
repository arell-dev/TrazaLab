package com.utp.trazalab.trazabilidad.model;

import com.utp.trazalab.usuarios.model.Usuario;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDateTime;

@Entity
@Table(name = "falla")
public class Falla {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "falla_id")
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "incidencia_id", nullable = false)
    private Incidencia incidencia;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tipo_falla_id", nullable = false)
    private TipoFalla tipo;

    @Column(name = "descripcion_tecnica", nullable = false, columnDefinition = "text")
    private String descripcionTecnica;

    @Column(name = "fecha_registro", nullable = false)
    private LocalDateTime fechaRegistro;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_verificacion", nullable = false, length = 15)
    private EstadoVerificacionFalla estadoVerificacion = EstadoVerificacionFalla.POR_VERIFICAR;

    @Column(name = "evidencia_verificacion", columnDefinition = "text")
    private String evidenciaVerificacion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "verificada_por_id")
    private Usuario verificadaPor;

    @Column(name = "fecha_verificacion", columnDefinition = "TIMESTAMP WITH TIME ZONE")
    private Instant fechaVerificacion;

    protected Falla() {
    }

    public Falla(Incidencia incidencia, TipoFalla tipo, String descripcionTecnica, LocalDateTime fechaRegistro) {
        this.incidencia = incidencia;
        this.tipo = tipo;
        this.descripcionTecnica = descripcionTecnica;
        this.fechaRegistro = fechaRegistro;
    }

    public Integer getId() {
        return id;
    }

    public TipoFalla getTipo() {
        return tipo;
    }

    public Incidencia getIncidencia() {
        return incidencia;
    }

    public String getDescripcionTecnica() {
        return descripcionTecnica;
    }

    public EstadoVerificacionFalla getEstadoVerificacion() {
        return estadoVerificacion;
    }

    public String getEvidenciaVerificacion() {
        return evidenciaVerificacion;
    }

    public Usuario getVerificadaPor() {
        return verificadaPor;
    }

    public Instant getFechaVerificacion() {
        return fechaVerificacion;
    }

    public void verificar(EstadoVerificacionFalla estado, String evidencia, Usuario responsable, Instant fecha) {
        estadoVerificacion = estado;
        evidenciaVerificacion = evidencia;
        verificadaPor = responsable;
        fechaVerificacion = fecha;
    }
}
