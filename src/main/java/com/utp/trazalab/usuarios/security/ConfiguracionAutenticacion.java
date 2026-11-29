package com.utp.trazalab.usuarios.security;

import java.net.URI;
import java.time.Duration;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.jackson.WebauthnJacksonModule;
import org.springframework.security.web.webauthn.management.JdbcPublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.JdbcUserCredentialRepository;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;

@Configuration
@EnableScheduling
public class ConfiguracionAutenticacion {
    static final Duration PLAZO_DESAFIO = Duration.ofMinutes(2);

    @Bean
    PasswordEncoder codificadorContrasenas() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    RelyingParty configuracionRelyingParty(
            @Value("${trazalab.security.webauthn.origin:}") String origenConfigurado,
            @Value("${trazalab.security.webauthn.rp-id:}") String dominioConfigurado,
            Environment entorno) {
        boolean produccion = entorno.matchesProfiles("production");
        String origen = origenConfigurado.isBlank() && !produccion ? "http://localhost:8080" : origenConfigurado;
        String dominio = dominioConfigurado.isBlank() && !produccion ? "localhost" : dominioConfigurado;
        URI uri = URI.create(origen);
        String host = uri.getHost();

        if (host == null || uri.getUserInfo() != null || !uri.getRawPath().isEmpty() || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !("https".equals(uri.getScheme()) || !produccion && "http".equals(uri.getScheme()) && "localhost".equals(host))
                || !(host.equals(dominio) || host.endsWith("." + dominio))) {
            throw new IllegalArgumentException("Configura un origen WebAuthn válido y un RP ID del mismo dominio.");
        }
        return new RelyingParty(origen, dominio);
    }

    @Bean
    JdbcPublicKeyCredentialUserEntityRepository identidadesWebAuthn(JdbcTemplate jdbc) {
        return new JdbcPublicKeyCredentialUserEntityRepository(jdbc);
    }

    @Bean
    JdbcUserCredentialRepository credencialesWebAuthn(JdbcTemplate jdbc) {
        return new JdbcUserCredentialRepository(jdbc);
    }

    @Bean
    WebauthnJacksonModule jacksonWebAuthn() {
        return new WebauthnJacksonModule();
    }

    @Bean
    Webauthn4JRelyingPartyOperations operacionesWebAuthn(JdbcPublicKeyCredentialUserEntityRepository usuarios, JdbcUserCredentialRepository llaves, RelyingParty configuracion) {
        PublicKeyCredentialRpEntity rp = PublicKeyCredentialRpEntity.builder().id(configuracion.dominio()).name("TrazaLab UTP").build();
        var operaciones = new Webauthn4JRelyingPartyOperations(usuarios, llaves, rp, Set.of(configuracion.origen()));
        operaciones.setCustomizeCreationOptions(opciones -> opciones.timeout(PLAZO_DESAFIO)
                .authenticatorSelection(AuthenticatorSelectionCriteria.builder()
                        .residentKey(ResidentKeyRequirement.PREFERRED)
                        .userVerification(UserVerificationRequirement.REQUIRED).build()));
        operaciones.setCustomizeRequestOptions(opciones -> opciones.timeout(PLAZO_DESAFIO)
                .userVerification(UserVerificationRequirement.REQUIRED));
        return operaciones;
    }

    record RelyingParty(String origen, String dominio) {
    }
}
