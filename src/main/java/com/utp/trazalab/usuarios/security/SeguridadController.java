package com.utp.trazalab.usuarios.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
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

    SeguridadController(SesionesAutenticadas sesiones, DesafiosWebAuthn desafios, LlavesSeguridad llaves, Activaciones activaciones, TokensApi tokens, CsrfTokenRepository csrf, NavegadoresConfiables navegadores) {
        this.sesiones = sesiones;
        this.desafios = desafios;
        this.llaves = llaves;
        this.activaciones = activaciones;
        this.tokens = tokens;
        this.csrf = csrf;
        this.navegadores = navegadores;
    }

    @GetMapping("/usuarios/verificar")
    String verificar(Authentication autenticacion, Model modelo) {
        modelo.addAttribute("requiereActivacion", !activaciones.tieneLlaves(identidad(autenticacion).usuarioId()));
        return "usuarios/verificar";
    }

    @GetMapping("/usuarios/seguridad")
    String seguridad(Authentication autenticacion, Model modelo) {
        IdentidadSesion identidad = identidad(autenticacion);
        modelo.addAttribute("llaves", llaves.listar(identidad).stream().map(credencial -> new LlaveVisible(
                credencial.getCredentialId().toBase64UrlString(), credencial.getLabel(), FECHA.format(credencial.getLastUsed()))).toList());
        modelo.addAttribute("sesiones", sesiones.listar(identidad).stream().map(sesion ->
                new SesionVisible(sesion.id(), FECHA.format(sesion.ultimoAcceso()), sesion.navegador(), sesion.actual())).toList());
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
    String revocar(@PathVariable UUID id, Authentication autenticacion, HttpServletRequest solicitud) {
        IdentidadSesion identidad = identidad(autenticacion);
        sesiones.revocar(identidad.usuarioId(), id);
        REGISTRO_SEGURIDAD.info("Revocación solicitada por usuario_id={}", identidad.usuarioId());
        if (id.equals(identidad.sesionId())) {
            solicitud.getSession(false).invalidate();
            return "redirect:/usuarios/login?salio";
        }
        return "redirect:/usuarios/seguridad";
    }

    @ResponseBody
    @PostMapping("/usuarios/seguridad/tokens")
    TokensApi.TokenEmitido emitir(Authentication autenticacion, HttpServletRequest solicitud) {
        return tokens.emitir(identidad(autenticacion), navegadorId(solicitud));
    }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseBody
    ProblemDetail denegado(AccessDeniedException excepcion) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, excepcion.getMessage());
    }

    private void publicarFactor(SesionesAutenticadas.Estado anterior, HttpServletRequest solicitud, HttpServletResponse respuesta) {
        AccesoWeb.guardarContexto(solicitud, respuesta, AccesoWeb.autenticar(anterior.identidad(), anterior.autoridad()));
        if (!anterior.completa()) {
            csrf.saveToken(null, solicitud, respuesta);
        }
        REGISTRO_SEGURIDAD.info("WebAuthn verificado para usuario_id={}", anterior.identidad().usuarioId());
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

    public record SesionVisible(UUID id, String ultimoAcceso, String navegador, boolean actual) {
    }

    public record LlaveVisible(String id, String etiqueta, String ultimoUso) {
    }
}
