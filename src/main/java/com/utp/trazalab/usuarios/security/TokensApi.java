package com.utp.trazalab.usuarios.security;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@ConditionalOnWebApplication
public class TokensApi {
    private static final Logger REGISTRO = LoggerFactory.getLogger(TokensApi.class);
    private static final String TIPO = "at+jwt";
    private static final String AUDIENCIA = "trazalab-api";
    private static final Duration DURACION = Duration.ofMinutes(5);

    private final SesionesAutenticadas sesiones;
    private final NimbusJwtEncoder emisor;
    private final JwtDecoder verificador;
    private final String identificadorClave;
    private final String origen;
    private final boolean firmaEfimeraLocal;

    TokensApi(SesionesAutenticadas sesiones, ConfiguracionAutenticacion.RelyingParty configuracion,
            @Value("${trazalab.security.jwt.private-key:}") String clavePrivada,
            @Value("${trazalab.security.jwt.trusted-keys:}") String directorioClaves, ResourceLoader recursos, Environment entorno) throws Exception {
        this.sesiones = sesiones;
        this.origen = configuracion.origen();
        KeyFactory rsa = KeyFactory.getInstance("RSA");
        RSAKey firma = null;
        boolean usaFirmaEfimeraLocal = false;

        if (!clavePrivada.isBlank()) {
            try (var archivo = recursos.getResource(clavePrivada).getInputStream()) {
                byte[] der = leerPem(new String(archivo.readAllBytes(), StandardCharsets.US_ASCII), "PRIVATE KEY");
                RSAPrivateCrtKey privada = (RSAPrivateCrtKey) rsa.generatePrivate(new PKCS8EncodedKeySpec(der));
                RSAPublicKey publica = (RSAPublicKey) rsa.generatePublic(new RSAPublicKeySpec(privada.getModulus(), privada.getPublicExponent()));
                firma = clavePublica(publica).privateKey(privada).build();
            }
        } else if (entorno.matchesProfiles("production")) {
            throw new IllegalArgumentException("Configura la clave privada JWT de producción.");
        } else if (entorno.matchesProfiles("local")) {
            KeyPairGenerator generador = KeyPairGenerator.getInstance("RSA");
            generador.initialize(3072);
            var par = generador.generateKeyPair();
            RSAPrivateCrtKey privada = (RSAPrivateCrtKey) par.getPrivate();
            RSAPublicKey publica = (RSAPublicKey) par.getPublic();
            firma = clavePublica(publica).privateKey(privada).build();
            usaFirmaEfimeraLocal = true;
            REGISTRO.warn("JWT usa una clave efímera del perfil local; los tokens dejarán de funcionar al reiniciar TrazaLab.");
        } else {
            throw new IllegalArgumentException("Configura la clave privada JWT para el perfil activo.");
        }

        this.identificadorClave = firma == null ? null : firma.getKeyID();
        this.emisor = firma == null ? null : new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(firma)));
        this.firmaEfimeraLocal = usaFirmaEfimeraLocal;
        List<JWK> confiables = new ArrayList<>();

        if (firma != null) {
            confiables.add(firma.toPublicJWK());
        }
        if (!directorioClaves.isBlank()) {
            try (var archivos = Files.list(Path.of(directorioClaves))) {
                for (Path archivo : archivos.filter(path -> path.getFileName().toString().endsWith(".pem")).toList()) {
                    byte[] der = leerPem(Files.readString(archivo, StandardCharsets.US_ASCII), "PUBLIC KEY");
                    RSAPublicKey publica = (RSAPublicKey) rsa.generatePublic(new X509EncodedKeySpec(der));
                    RSAKey clave = clavePublica(publica).build();
                    if (confiables.stream().noneMatch(actual -> actual.getKeyID().equals(clave.getKeyID()))) {
                        confiables.add(clave);
                    }
                }
            }
        }

        Set<String> identificadores = confiables.stream().map(JWK::getKeyID).collect(Collectors.toUnmodifiableSet());
        var decoder = NimbusJwtDecoder.withJwkSource(new ImmutableJWKSet<>(new JWKSet(confiables)))
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .jwtProcessorCustomizer(procesador -> procesador.setJWSTypeVerifier(
                        new DefaultJOSEObjectTypeVerifier<>(new JOSEObjectType(TIPO))))
                .build();
        var validarEmisor = new JwtIssuerValidator(origen);
        decoder.setJwtValidator(jwt -> validarEmisor.validate(jwt).hasErrors() || !metadatosValidos(jwt, identificadores)
                ? OAuth2TokenValidatorResult.failure(errorToken()) : OAuth2TokenValidatorResult.success());
        this.verificador = decoder;
    }

    @Transactional
    public TokenEmitido emitir(IdentidadSesion identidad, String navegadorId) {
        sesiones.bloquear(identidad, navegadorId).exigirReciente();
        if (emisor == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "La emisión de tokens no está configurada.");
        }
        Instant ahora = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(origen).audience(List.of(AUDIENCIA))
                .subject(Integer.toString(identidad.usuarioId())).claim("sid", identidad.sesionId().toString())
                .issuedAt(ahora).notBefore(ahora).expiresAt(ahora.plus(DURACION)).id(UUID.randomUUID().toString()).build();
        JwsHeader encabezado = JwsHeader.with(SignatureAlgorithm.RS256).keyId(identificadorClave).type(TIPO).build();
        String token = emisor.encode(JwtEncoderParameters.from(encabezado, claims)).getTokenValue();
        return new TokenEmitido(token, "Bearer", (int) DURACION.toSeconds());
    }

    JwtDecoder verificador() {
        return verificador;
    }

    boolean firmaEfimeraLocal() {
        return firmaEfimeraLocal;
    }

    JwtAuthenticationToken autenticar(Jwt jwt) {
        SesionesAutenticadas.Estado estado;
        try {
            estado = sesiones.api(UUID.fromString(jwt.getClaimAsString("sid")), Integer.parseInt(jwt.getSubject()))
                    .orElseThrow(() -> new OAuth2AuthenticationException(errorToken()));
        } catch (IllegalArgumentException excepcion) {
            throw new OAuth2AuthenticationException(errorToken());
        }
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(estado.autoridad())), estado.identidad().correo());
    }

    private static boolean metadatosValidos(Jwt jwt, Set<String> identificadores) {
        Instant ahora = Instant.now();
        Instant emitido = jwt.getIssuedAt();
        Instant validoDesde = jwt.getNotBefore();
        Instant vence = jwt.getExpiresAt();
        Object kid = jwt.getHeaders().get("kid");
        return "RS256".equals(jwt.getHeaders().get("alg")) && TIPO.equals(jwt.getHeaders().get("typ"))
                && kid instanceof String id && identificadores.contains(id)
                && List.of(AUDIENCIA).equals(jwt.getAudience())
                && emitido != null && emitido.equals(validoDesde) && !emitido.isAfter(ahora)
                && vence != null && vence.isAfter(ahora) && vence.isAfter(emitido) && !vence.isAfter(emitido.plus(DURACION))
                && jwt.getSubject() != null && jwt.getClaimAsString("sid") != null;
    }

    private static RSAKey.Builder clavePublica(RSAPublicKey clave) throws Exception {
        if (clave.getModulus().bitLength() < 2048) {
            throw new IllegalArgumentException("Cada clave JWT RSA debe tener al menos 2048 bits.");
        }
        return new RSAKey.Builder(clave).keyIDFromThumbprint();
    }

    private static byte[] leerPem(String contenido, String tipo) throws IOException {
        String inicio = "-----BEGIN " + tipo + "-----";
        String fin = "-----END " + tipo + "-----";
        String pem = contenido.strip();
        if (!pem.startsWith(inicio) || !pem.endsWith(fin)) {
            throw new IOException("Se esperaba una clave PEM de tipo " + tipo + ".");
        }
        return Base64.getDecoder().decode(pem.substring(inicio.length(), pem.length() - fin.length()).replaceAll("\\s+", ""));
    }

    private static OAuth2Error errorToken() {
        return new OAuth2Error("invalid_token", "Token inválido o sesión no disponible.", null);
    }

    public record TokenEmitido(String token, String tipo, int expiraEn) {
    }
}
