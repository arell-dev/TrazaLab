package com.utp.trazalab.usuarios.security;

import com.utp.trazalab.trazabilidad.service.DisponibilidadService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;
import static com.utp.trazalab.usuarios.security.DesafiosWebAuthn.Operacion.AUTENTICACION;
import static com.utp.trazalab.usuarios.security.DesafiosWebAuthn.Operacion.REGISTRO;

@Controller
@ConditionalOnWebApplication
class SeguridadController {
    private static final Logger REGISTRO_SEGURIDAD = LoggerFactory.getLogger(SeguridadController.class);

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.of("America/Lima"));

    private final SesionesAutenticadas sesiones;
    private final DesafiosWebAuthn desafios;
    private final LlavesSeguridad llaves;
    private final Activaciones activaciones;
    private final TokensApi tokens;
    private final CsrfTokenRepository csrf;
    private final NavegadoresConfiables navegadores;
    private final MonitorCredenciales monitor;
    private final DisponibilidadService disponibilidad;

    SeguridadController(SesionesAutenticadas sesiones, DesafiosWebAuthn desafios, LlavesSeguridad llaves, Activaciones activaciones, TokensApi tokens, CsrfTokenRepository csrf, NavegadoresConfiables navegadores, MonitorCredenciales monitor, DisponibilidadService disponibilidad) {
        this.sesiones = sesiones;
        this.desafios = desafios;
        this.llaves = llaves;
        this.activaciones = activaciones;
        this.tokens = tokens;
        this.csrf = csrf;
        this.navegadores = navegadores;
        this.monitor = monitor;
        this.disponibilidad = disponibilidad;
    }

    @GetMapping("/usuarios/verificar")
    String verificar(Authentication autenticacion, Model modelo) {
        modelo.addAttribute("requiereActivacion", !activaciones.tieneLlaves(identidad(autenticacion).usuarioId()));
        return "usuarios/verificar";
    }

    @GetMapping("/usuarios/seguridad")
    String seguridad(Authentication autenticacion, HttpServletRequest solicitud, Model modelo) {
        IdentidadSesion identidad = identidad(autenticacion);
        modelo.addAttribute("llaves", llaves.listar(identidad).stream().map(credencial -> new LlaveVisible(
                credencial.getCredentialId().toBase64UrlString(), credencial.getLabel(), FECHA.format(credencial.getLastUsed()))).toList());
        modelo.addAttribute("verificacionReciente", sesiones.web(identidad, navegadorId(solicitud))
                .map(SesionesAutenticadas.Estado::reciente).orElse(false));
        modelo.addAttribute("apiFirmaEfimeraLocal", tokens.firmaEfimeraLocal());
        modelo.addAttribute("sesiones", sesiones.listar(identidad).stream().map(sesion ->
                new SesionVisible(sesion.id(), FECHA.format(sesion.ultimoAcceso()), sesion.navegador(), sesion.actual())).toList());
        boolean accesoMonitor = Permiso.MANTENIMIENTO.permite(autenticacion);
        boolean administraMonitor = Permiso.ADMINISTRAR_MONITOR.permite(autenticacion);
        modelo.addAttribute("accesoMonitor", accesoMonitor);
        modelo.addAttribute("administraMonitor", administraMonitor);
        if (administraMonitor) {
            modelo.addAllAttributes(disponibilidad.consultarOpcionesUbicacion());
        }
        if (accesoMonitor) {
            modelo.addAttribute("sesionesMonitor", monitor.sesiones(identidad.usuarioId()).stream().map(sesion ->
                    new SesionMonitorVisible(sesion.id(), sesion.codigoQr(), FECHA.format(sesion.ultimoAcceso()))).toList());
        }
        return "usuarios/seguridad";
    }

    @ResponseBody
    @PostMapping("/usuarios/seguridad/webauthn/autenticacion/opciones")
    PublicKeyCredentialRequestOptions opcionesAutenticacion(Authentication autenticacion, HttpServletRequest solicitud) {
        return llaves.prepararAutenticacion(identidad(autenticacion), navegadorId(solicitud));
    }

    @ResponseBody
    @PostMapping("/usuarios/seguridad/webauthn/autenticacion/verificar")
    Map<String, Boolean> autenticar(@RequestBody PublicKeyCredential<AuthenticatorAssertionResponse> credencial, Authentication autenticacion, HttpServletRequest solicitud, HttpServletResponse respuesta) {
        IdentidadSesion identidad = identidad(autenticacion);
        String navegadorId = navegadorId(solicitud);
        var desafio = desafios.consumir(identidad, AUTENTICACION, PublicKeyCredentialRequestOptions.class);
        String tokenNavegador = tokenNavegador(solicitud);
        var sesion = llaves.verificarAutenticacion(identidad, navegadorId, desafio, credencial,
                () -> rotarNavegador(solicitud, navegadorId), tokenNavegador);
        navegadores.establecerCookie(solicitud, respuesta, tokenNavegador);
        publicarFactor(sesion, solicitud, respuesta);
        return Map.of("sesionIniciada", !sesion.completa());
    }

    @ResponseBody
    @PostMapping("/usuarios/seguridad/webauthn/registro/opciones")
    PublicKeyCredentialCreationOptions opcionesRegistro(@RequestBody RegistroOpciones datos, Authentication autenticacion, HttpServletRequest solicitud) {
        IdentidadSesion identidad = identidad(autenticacion);
        String navegadorId = navegadorId(solicitud);
        UUID codigoId = null;
        if (SecurityConfig.tieneSegundoFactorPendiente(autenticacion)) {
            codigoId = activaciones.verificar(identidad, navegadorId, datos.codigo())
                    .orElseThrow(() -> new AccessDeniedException("El código de activación es inválido o caducó."));
        }
        return llaves.prepararRegistro(identidad, navegadorId, codigoId);
    }

    @ResponseBody
    @PostMapping("/usuarios/seguridad/webauthn/registro/verificar")
    Map<String, Boolean> registrar(@RequestBody RegistroLlave datos, Authentication autenticacion, HttpServletRequest solicitud, HttpServletResponse respuesta) {
        IdentidadSesion identidad = identidad(autenticacion);
        String navegadorId = navegadorId(solicitud);
        var desafio = desafios.consumir(identidad, REGISTRO, PublicKeyCredentialCreationOptions.class);
        String tokenNavegador = tokenNavegador(solicitud);
        var sesion = llaves.verificarRegistro(identidad, navegadorId, desafio, datos.credencial(), datos.etiqueta(),
                () -> rotarNavegador(solicitud, navegadorId), tokenNavegador);
        navegadores.establecerCookie(solicitud, respuesta, tokenNavegador);
        if (!sesion.completa()) {
            publicarFactor(sesion, solicitud, respuesta);
        }
        REGISTRO_SEGURIDAD.info("Llave registrada para usuario_id={}", identidad.usuarioId());
        return Map.of("sesionIniciada", !sesion.completa());
    }

    @ResponseBody
    @PostMapping("/usuarios/seguridad/llaves/retirar")
    ResponseEntity<Void> retirar(@RequestBody RetiroLlave datos, Authentication autenticacion, HttpServletRequest solicitud) {
        llaves.retirar(identidad(autenticacion), navegadorId(solicitud), datos.id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/usuarios/seguridad/sesiones/{id}/revocar")
    @ResponseBody
    Map<String, Boolean> revocar(@PathVariable UUID id, Authentication autenticacion, HttpServletRequest solicitud) {
        IdentidadSesion identidad = identidad(autenticacion);
        sesiones.revocar(identidad.usuarioId(), id);
        REGISTRO_SEGURIDAD.info("Revocación solicitada por usuario_id={}", identidad.usuarioId());
        if (id.equals(identidad.sesionId())) {
            solicitud.getSession(false).invalidate();
            return Map.of("sesionActual", true);
        }
        return Map.of("sesionActual", false);
    }

    @ResponseBody
    @PostMapping("/usuarios/seguridad/tokens")
    TokensApi.TokenEmitido emitir(Authentication autenticacion, HttpServletRequest solicitud) {
        return tokens.emitir(identidad(autenticacion), navegadorId(solicitud));
    }

    @PostMapping("/usuarios/seguridad/monitor/codigo")
    @ResponseBody
    ResponseEntity<MonitorCredenciales.CodigoEmitido> codigoMonitor(Authentication autenticacion, HttpServletRequest solicitud) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(monitor.emitirCodigo(identidad(autenticacion), navegadorId(solicitud)));
    }

    @PostMapping("/usuarios/seguridad/monitor/instalaciones")
    @ResponseBody
    ResponseEntity<MonitorCredenciales.CodigoEmitido> aprovisionarMonitor(@RequestBody CodigoQr datos, Authentication autenticacion, HttpServletRequest solicitud) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(monitor.emitirAprovisionamiento(identidad(autenticacion), navegadorId(solicitud), datos.codigoQr()));
    }

    @PostMapping("/usuarios/seguridad/monitor/altas")
    @ResponseBody
    ResponseEntity<MonitorCredenciales.CodigoEmitido> autorizarAltaMonitor(@Valid @RequestBody UbicacionAlta datos, Authentication autenticacion, HttpServletRequest solicitud) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(monitor.emitirAutorizacionAlta(
                identidad(autenticacion), navegadorId(solicitud), datos.ubicacionId()));
    }

    @PostMapping("/usuarios/seguridad/monitor/instalaciones/revocar")
    @ResponseBody
    ResponseEntity<Void> revocarInstalacionMonitor(@RequestBody CodigoQr datos, Authentication autenticacion, HttpServletRequest solicitud) {
        monitor.revocarInstalacion(identidad(autenticacion), navegadorId(solicitud), datos.codigoQr());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/usuarios/seguridad/monitor/sesiones/{id}/revocar")
    @ResponseBody
    ResponseEntity<Void> revocarSesionMonitor(@PathVariable UUID id, Authentication autenticacion) {
        monitor.revocarSesion(identidad(autenticacion).usuarioId(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/usuarios/seguridad/monitor/codigos/{id}")
    @ResponseBody
    ResponseEntity<MonitorCredenciales.EstadoCodigo> estadoCodigoMonitor(@PathVariable UUID id, Authentication autenticacion, HttpServletRequest solicitud) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(monitor.estadoCodigo(id, identidad(autenticacion), navegadorId(solicitud)));
    }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseBody
    ProblemDetail denegado(AccessDeniedException excepcion) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, excepcion.getMessage());
        if (excepcion instanceof ReautenticacionRequerida) {
            problema.setType(URI.create("urn:trazalab:error:reautenticacion-requerida"));
            problema.setProperty("codigo", "REAUTENTICACION_REQUERIDA");
        }
        return problema;
    }

    private void publicarFactor(SesionesAutenticadas.Estado anterior, HttpServletRequest solicitud, HttpServletResponse respuesta) {
        AccesoWeb.guardarContexto(solicitud, respuesta, AccesoWeb.autenticar(anterior.identidad(), anterior.autoridad()));
        if (!anterior.completa()) {
            csrf.saveToken(null, solicitud, respuesta);
        }
        REGISTRO_SEGURIDAD.info("WebAuthn verificado para usuario_id={}", anterior.identidad().usuarioId());
    }

    record UbicacionAlta(@NotNull Integer ubicacionId) {
    }

    private String rotarNavegador(HttpServletRequest solicitud, String anterior) {
        if (!anterior.equals(navegadorId(solicitud))) {
            throw SesionesAutenticadas.sinSesion();
        }
        try {
            return solicitud.changeSessionId();
        } catch (IllegalStateException excepcion) {
            throw SesionesAutenticadas.sinSesion();
        }
    }

    private IdentidadSesion identidad(Authentication autenticacion) {
        if (autenticacion == null || !(autenticacion.getPrincipal() instanceof IdentidadSesion identidad)) {
            throw SesionesAutenticadas.sinSesion();
        }
        return identidad;
    }

    private String navegadorId(HttpServletRequest solicitud) {
        var sesion = solicitud.getSession(false);
        if (sesion == null) {
            throw SesionesAutenticadas.sinSesion();
        }
        return sesion.getId();
    }

    private String tokenNavegador(HttpServletRequest solicitud) {
        String token = navegadores.obtener(solicitud);
        return token == null ? navegadores.nuevo() : token;
    }

    record RegistroOpciones(String codigo) {
    }

    record RegistroLlave(PublicKeyCredential<AuthenticatorAttestationResponse> credencial, String etiqueta) {
    }

    record RetiroLlave(String id) {
    }

    record CodigoQr(String codigoQr) {
    }

    public record SesionVisible(UUID id, String ultimoAcceso, String navegador, boolean actual) {
    }

    public record LlaveVisible(String id, String etiqueta, String ultimoUso) {
    }

    public record SesionMonitorVisible(UUID id, String codigoQr, String ultimoAcceso) {
    }
}
