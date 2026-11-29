package com.utp.trazalab.trazabilidad.model;

import com.utp.trazalab.usuarios.model.Usuario;
import com.utp.trazalab.trazabilidad.repository.converter.EstadoIncidenciaConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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

@Entity
@Table(name = "incidencia")
public class Incidencia {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "incidencia_id")
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "computadora_id", nullable = false)
    private Computadora computadora;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @Column(nullable = false, columnDefinition = "text")
    private String descripcion;

    @Column(name = "fecha_registro", nullable = false, columnDefinition = "TIMESTAMP")
    private Instant fechaRegistro;

    @Convert(converter = EstadoIncidenciaConverter.class)
    @Column(nullable = false, length = 15)
    private EstadoIncidencia estado;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tipo_falla_reportada_id")
    private TipoFalla clasificacionReportada;

    @Column(name = "detalle_clasificacion_personalizada", length = 160)
    private String detalleClasificacionPersonalizada;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private CausaIncidencia causa = CausaIncidencia.POR_DETERMINAR;

    @Enumerated(EnumType.STRING)
    @Column(name = "resultado_diagnostico", nullable = false, length = 25)
    private ResultadoDiagnostico resultadoDiagnostico = ResultadoDiagnostico.EN_REVISION;

    @Column(name = "evidencia_diagnostico", columnDefinition = "text")
    private String evidenciaDiagnostico;

    @Column(name = "accion_diagnostico", columnDefinition = "text")
    private String accionDiagnostico;

    @Column(name = "fecha_diagnostico", columnDefinition = "TIMESTAMP WITH TIME ZONE")
    private Instant fechaDiagnostico;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "diagnosticada_por_id")
    private Usuario diagnosticadaPor;

    @Column(name = "motivo_archivo", columnDefinition = "text")
    private String motivoArchivo;

    @Column(name = "fecha_archivo", columnDefinition = "TIMESTAMP WITH TIME ZONE")
    private Instant fechaArchivo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "archivada_por_id")
    private Usuario archivadaPor;

    protected Incidencia() {
    }

    public Incidencia(Computadora computadora, Usuario usuario, String descripcion, Instant fechaRegistro, EstadoIncidencia estado) {
        this(computadora, usuario, descripcion, fechaRegistro, estado, null);
    }

    public Incidencia(Computadora computadora, Usuario usuario, String descripcion, Instant fechaRegistro, EstadoIncidencia estado, TipoFalla clasificacionReportada) {
        this(computadora, usuario, descripcion, fechaRegistro, estado, clasificacionReportada, null);
    }

    public Incidencia(Computadora computadora, Usuario usuario, String descripcion, Instant fechaRegistro, EstadoIncidencia estado, TipoFalla clasificacionReportada, String detalleClasificacionPersonalizada) {
        this.computadora = computadora;
        this.usuario = usuario;
        this.descripcion = descripcion;
        this.fechaRegistro = fechaRegistro;
        this.estado = estado;
        this.clasificacionReportada = clasificacionReportada;
        this.detalleClasificacionPersonalizada = detalleClasificacionPersonalizada;
    }

    public Integer getId() {
        return id;
    }

    public Computadora getComputadora() {
        return computadora;
    }

    public Usuario getUsuario() {
        return usuario;
    }

    public String getDescripcion() {
        return descripcion;
    }

    public Instant getFechaRegistro() {
        return fechaRegistro;
    }

    public EstadoIncidencia getEstado() {
        return estado;
    }

    public TipoFalla getClasificacionReportada() {
        return clasificacionReportada;
    }

    public String getDetalleClasificacionPersonalizada() {
        return detalleClasificacionPersonalizada;
    }

    public CausaIncidencia getCausa() {
        return causa;
    }

    public ResultadoDiagnostico getResultadoDiagnostico() {
        return resultadoDiagnostico;
    }

    public String getEvidenciaDiagnostico() {
        return evidenciaDiagnostico;
    }

    public String getAccionDiagnostico() {
        return accionDiagnostico;
    }

    public Usuario getDiagnosticadaPor() {
        return diagnosticadaPor;
    }

    public Instant getFechaDiagnostico() {
        return fechaDiagnostico;
    }

    public boolean isArchivada() {
        return fechaArchivo != null;
    }

    public String getMotivoArchivo() {
        return motivoArchivo;
    }

    public Usuario getArchivadaPor() {
        return archivadaPor;
    }

    public Instant getFechaArchivo() {
        return fechaArchivo;
    }

    public void revisar(String descripcion, EstadoIncidencia estado, TipoFalla clasificacionReportada, String detalleClasificacionPersonalizada) {
        this.descripcion = descripcion;
        this.estado = estado;
        this.clasificacionReportada = clasificacionReportada;
        this.detalleClasificacionPersonalizada = detalleClasificacionPersonalizada;
    }

    public void diagnosticar(CausaIncidencia causa, ResultadoDiagnostico resultado, String evidencia, String accion, Usuario responsable, Instant fecha) {
        this.causa = causa;
        this.resultadoDiagnostico = resultado;
        this.evidenciaDiagnostico = evidencia;
        this.accionDiagnostico = accion;
        this.diagnosticadaPor = responsable;
        this.fechaDiagnostico = fecha;

        if (resultado == ResultadoDiagnostico.SIN_FALLA_COMPROBADA) {
            cerrar();
        } else if (estado == EstadoIncidencia.REGISTRADA) {
            estado = EstadoIncidencia.ATENDIDA;
        }
    }

    public void cerrar() {
        estado = EstadoIncidencia.CERRADA;
    }

    public void archivar(String motivo, Usuario responsable, Instant fecha) {
        motivoArchivo = motivo;
        archivadaPor = responsable;
        fechaArchivo = fecha;
    }
}
