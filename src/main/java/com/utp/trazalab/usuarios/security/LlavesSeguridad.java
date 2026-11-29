package com.utp.trazalab.usuarios.security;

import com.webauthn4j.util.exception.WebAuthnException;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialType;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialCreationOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialRequestOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutableRelyingPartyRegistrationRequest;
import org.springframework.security.web.webauthn.management.JdbcPublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.JdbcUserCredentialRepository;
import org.springframework.security.web.webauthn.management.RelyingPartyAuthenticationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyPublicKey;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.utp.trazalab.usuarios.security.DesafiosWebAuthn.Operacion.AUTENTICACION;
import static com.utp.trazalab.usuarios.security.DesafiosWebAuthn.Operacion.REGISTRO;

@Service
class LlavesSeguridad {
    private static final Logger REGISTRO_SEGURIDAD = LoggerFactory.getLogger(LlavesSeguridad.class);
    private static final int LIMITE_LLAVES = 20;

    private final SesionesAutenticadas sesiones;
    private final DesafiosWebAuthn desafios;
    private final Activaciones activaciones;
    private final NavegadoresConfiables navegadores;
    private final JdbcPublicKeyCredentialUserEntityRepository usuariosWebAuthn;
    private final JdbcUserCredentialRepository llaves;
    private final WebAuthnRelyingPartyOperations webAuthn;

    LlavesSeguridad(SesionesAutenticadas sesiones, DesafiosWebAuthn desafios, Activaciones activaciones, NavegadoresConfiables navegadores, JdbcPublicKeyCredentialUserEntityRepository usuariosWebAuthn, JdbcUserCredentialRepository llaves, WebAuthnRelyingPartyOperations webAuthn) {
        this.sesiones = sesiones;
        this.desafios = desafios;
        this.activaciones = activaciones;
        this.navegadores = navegadores;
        this.usuariosWebAuthn = usuariosWebAuthn;
        this.llaves = llaves;
        this.webAuthn = webAuthn;
    }

    @Transactional
    PublicKeyCredentialRequestOptions prepararAutenticacion(IdentidadSesion identidad, String navegadorId) {
        sesiones.bloquear(identidad, navegadorId);
        var opciones = webAuthn.createCredentialRequestOptions(new ImmutablePublicKeyCredentialRequestOptionsRequest(cuentaWebAuthn(identidad)));
        if (opciones.getAllowCredentials().isEmpty()) {
            throw new AccessDeniedException("Tu cuenta requiere un código de activación.");
        }
        desafios.guardar(identidad, AUTENTICACION, opciones, null);
        return opciones;
    }

    @Transactional
    SesionesAutenticadas.Estado verificarAutenticacion(IdentidadSesion identidad, String navegadorId, DesafiosWebAuthn.Desafio<PublicKeyCredentialRequestOptions> desafio, PublicKeyCredential<AuthenticatorAssertionResponse> credencial, Supplier<String> rotarNavegador, String tokenNavegador) {
        SesionesAutenticadas.Estado sesion = sesiones.bloquear(identidad, navegadorId);
        try {
            var usuario = usuariosWebAuthn.findByUsername(Integer.toString(identidad.usuarioId()));
            if (usuario == null || !credencialValida(credencial)
                    || desafio.opciones().getAllowCredentials().stream().noneMatch(llave -> llave.getId().equals(credencial.getRawId()))
                    || credencial.getResponse().getUserHandle() != null && !usuario.getId().equals(credencial.getResponse().getUserHandle())) {
                throw new IllegalArgumentException();
            }
            var autenticado = webAuthn.authenticate(new RelyingPartyAuthenticationRequest(desafio.opciones(), credencial));
            if (!usuario.getId().equals(autenticado.getId())) {
                throw new IllegalArgumentException();
            }
        } catch (WebAuthnException | IllegalArgumentException excepcion) {
            throw rechazar(identidad);
        }
        confirmarFactor(sesion, navegadorId, rotarNavegador);
        navegadores.guardar(sesion, tokenNavegador);
        return sesion;
    }

    @Transactional
    PublicKeyCredentialCreationOptions prepararRegistro(IdentidadSesion identidad, String navegadorId, UUID codigo) {
        SesionesAutenticadas.Estado sesion = sesiones.bloquear(identidad, navegadorId);
        autorizarRegistro(sesion, codigo);
        String nombre = Integer.toString(identidad.usuarioId());
        if (usuariosWebAuthn.findByUsername(nombre) == null) {
            usuariosWebAuthn.save(ImmutablePublicKeyCredentialUserEntity.builder()
                    .id(Bytes.random()).name(nombre).displayName(identidad.correo()).build());
        }
        var opciones = webAuthn.createPublicKeyCredentialCreationOptions(
                new ImmutablePublicKeyCredentialCreationOptionsRequest(cuentaWebAuthn(identidad)));
        desafios.guardar(identidad, REGISTRO, opciones, codigo);
        return opciones;
    }

    @Transactional
    SesionesAutenticadas.Estado verificarRegistro(IdentidadSesion identidad, String navegadorId, DesafiosWebAuthn.Desafio<PublicKeyCredentialCreationOptions> desafio, PublicKeyCredential<AuthenticatorAttestationResponse> credencial, String etiqueta, Supplier<String> rotarNavegador, String tokenNavegador) {
        SesionesAutenticadas.Estado sesion = sesiones.bloquear(identidad, navegadorId);
        boolean primeraLlave = listar(identidad).isEmpty();
        autorizarRegistro(sesion, desafio.codigo());
        if (!sesion.completa() && !activaciones.consumir(sesion, desafio.codigo())) {
            throw new AccessDeniedException("El código de activación caducó o ya se usó.");
        }
        String nombre = etiqueta == null || etiqueta.isBlank() ? "Llave de seguridad" : etiqueta.strip();
        if (nombre.length() > 100 || !credencialValida(credencial)) {
            throw rechazar(identidad);
        }
        try {
            webAuthn.registerCredential(new ImmutableRelyingPartyRegistrationRequest(
                    desafio.opciones(), new RelyingPartyPublicKey(credencial, nombre)));
        } catch (WebAuthnException | IllegalArgumentException | DuplicateKeyException excepcion) {
            throw rechazar(identidad);
        }
        if (!sesion.completa() || primeraLlave) {
            confirmarFactor(sesion, navegadorId, rotarNavegador);
            navegadores.guardar(sesion, tokenNavegador);
        }
        return sesion;
    }

    private void confirmarFactor(SesionesAutenticadas.Estado sesion, String navegadorId, Supplier<String> rotarNavegador) {
        String navegadorNuevo = sesion.completa() ? navegadorId : rotarNavegador.get();
        sesiones.confirmar(sesion.identidad(), navegadorId, navegadorNuevo);
    }

    List<CredentialRecord> listar(IdentidadSesion identidad) {
        var usuario = usuariosWebAuthn.findByUsername(Integer.toString(identidad.usuarioId()));
        if (usuario == null) {
            return List.of();
        }
        return llaves.findByUserId(usuario.getId()).stream()
                .sorted(Comparator.comparing(CredentialRecord::getCreated)).toList();
    }

    @Transactional
    void retirar(IdentidadSesion identidad, String navegadorId, String id) {
        sesiones.bloquear(identidad, navegadorId).exigirReciente();
        List<CredentialRecord> registradas = listar(identidad);
        if (registradas.size() <= 1) {
            throw new AccessDeniedException("Conserva al menos una llave activa.");
        }
        CredentialRecord llave = registradas.stream().filter(credencial -> credencial.getCredentialId().toBase64UrlString().equals(id))
                .findFirst().orElseThrow(() -> new AccessDeniedException("La llave no está disponible."));
        llaves.delete(llave.getCredentialId());
        REGISTRO_SEGURIDAD.info("Llave retirada para usuario_id={}", identidad.usuarioId());
    }

    private void autorizarRegistro(SesionesAutenticadas.Estado sesion, UUID codigo) {
        List<CredentialRecord> registradas = listar(sesion.identidad());
        if (sesion.completa() && !registradas.isEmpty()) {
            sesion.exigirReciente();
        } else if (!sesion.completa() && (codigo == null || !registradas.isEmpty())) {
            throw new AccessDeniedException("Se requiere un código de activación vigente.");
        }
        if (registradas.size() >= LIMITE_LLAVES) {
            throw new AccessDeniedException("Se alcanzó el límite de llaves de la cuenta.");
        }
    }

    private UsernamePasswordAuthenticationToken cuentaWebAuthn(IdentidadSesion identidad) {
        return UsernamePasswordAuthenticationToken.authenticated(Integer.toString(identidad.usuarioId()), null, List.of());
    }

    private boolean credencialValida(PublicKeyCredential<?> credencial) {
        return credencial != null && PublicKeyCredentialType.PUBLIC_KEY.equals(credencial.getType())
                && credencial.getRawId() != null && credencial.getRawId().getBytes().length > 0
                && credencial.getRawId().getBytes().length <= 1023
                && Objects.equals(credencial.getRawId().toBase64UrlString(), credencial.getId())
                && credencial.getResponse() != null;
    }

    private AccessDeniedException rechazar(IdentidadSesion identidad) {
        REGISTRO_SEGURIDAD.info("Verificación WebAuthn rechazada para usuario_id={}", identidad.usuarioId());
        return new AccessDeniedException("La llave o passkey no pudo verificarse.");
    }
}
