package com.utp.trazalab.usuarios.security;

import com.utp.trazalab.monitor.MonitorPrincipal;
import com.utp.trazalab.operacion.ControlActividad;
import com.utp.trazalab.operacion.FiltroActividad;
import com.utp.trazalab.operacion.FiltroInicioSesion;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

import static com.utp.trazalab.usuarios.security.Permiso.ADMINISTRAR_MONITOR;
import static com.utp.trazalab.usuarios.security.Permiso.CONSULTAR_EQUIPO;
import static com.utp.trazalab.usuarios.security.Permiso.CONSULTAR_HISTORIAL;
import static com.utp.trazalab.usuarios.security.Permiso.GESTIONAR_INCIDENCIA;
import static com.utp.trazalab.usuarios.security.Permiso.MANTENIMIENTO;
import static com.utp.trazalab.usuarios.security.Permiso.REGISTRAR_INCIDENCIA;
import static com.utp.trazalab.usuarios.security.Permiso.REPORTES;

@Configuration
@ConditionalOnWebApplication
public class SecurityConfig {
    static final String VERIFICACION = "/usuarios/verificar";
    static final String SEGURIDAD = "/usuarios/seguridad";
    private static final String BASE_WEBAUTHN = SEGURIDAD + "/webauthn";
    private static final String[] FACTORES = {
        BASE_WEBAUTHN + "/autenticacion/opciones", BASE_WEBAUTHN + "/autenticacion/verificar",
        BASE_WEBAUTHN + "/registro/opciones", BASE_WEBAUTHN + "/registro/verificar"
    };

    private static final String MONITOR = "/api/v1/monitor";

    @Bean
    @Order(0)
    SecurityFilterChain seguridadMonitor(HttpSecurity http, MonitorCredenciales credenciales, Environment entorno, ObjectProvider<ControlActividad> controlActividad) throws Exception {
        http.securityMatcher(MONITOR, MONITOR + "/**")
                .sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
                .requestCache(cache -> cache.disable())
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(permisos -> permisos
                        .requestMatchers(HttpMethod.POST, MONITOR + "/instalacion").permitAll()
                        .requestMatchers(HttpMethod.GET, MONITOR + "/identidad").hasAnyAuthority(MonitorPrincipal.INSTALACION, MonitorPrincipal.TECNICO)
                        .requestMatchers(HttpMethod.GET, MONITOR + "/sesion/identidad").hasAuthority(MonitorPrincipal.TECNICO)
                        .requestMatchers(HttpMethod.POST, MONITOR + "/senal", MONITOR + "/eventos", MONITOR + "/sesion",
                                MONITOR + "/sesion/renovar", MONITOR + "/sesion/cerrar").hasAuthority(MonitorPrincipal.INSTALACION)
                        .requestMatchers(HttpMethod.POST, MONITOR + "/conexion").hasAuthority(MonitorPrincipal.TECNICO)
                        .requestMatchers(HttpMethod.PUT, MONITOR + "/mantenimiento").hasAuthority(MonitorPrincipal.TECNICO)
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.opaqueToken(opaco -> opaco.introspector(credenciales::autenticar)))
                .addFilterBefore(new FiltroTransporteMonitor(entorno.matchesProfiles("production")), BearerTokenAuthenticationFilter.class);
        registrarActividad(http, controlActividad.getIfAvailable());
        return http.build();
    }

    @Bean
    @Order(1)
    SecurityFilterChain seguridadApi(HttpSecurity http, TokensApi tokens, ObjectProvider<ControlActividad> controlActividad) throws Exception {
        http.securityMatcher("/api/v1", "/api/v1/**")
                .sessionManagement(configuracion -> configuracion
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
                .requestCache(cache -> cache.disable())
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(permisos -> permisos
                        .requestMatchers(HttpMethod.GET, "/api/v1/computadoras/buscar", "/api/v1/computadoras/verificacion").hasAnyAuthority(CONSULTAR_EQUIPO.autoridades())
                        .requestMatchers(HttpMethod.GET, "/api/v1/computadoras/historial").hasAnyAuthority(CONSULTAR_HISTORIAL.autoridades())
                        .requestMatchers(HttpMethod.GET, "/api/v1/mantenimientos/equipo").hasAnyAuthority(MANTENIMIENTO.autoridades())
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(tokens.verificador()).jwtAuthenticationConverter(tokens::autenticar)));
        registrarActividad(http, controlActividad.getIfAvailable());
        return http.build();
    }

    @Bean
    SecurityFilterChain seguridadWeb(HttpSecurity http, SesionesAutenticadas sesiones, AccesoWeb acceso, LimiteLogin limites, CsrfTokenRepository csrfTokens, ObjectProvider<ControlActividad> controlActividad) throws Exception {
        http.authorizeHttpRequests(permisos -> permisos
                        .requestMatchers("/usuarios/login", "/login", "/css/**", "/js/**", "/images/**", "/webjars/**", "/favicon.ico").permitAll()
                        .requestMatchers("/error", "/health", "/db-health", "/api/health", "/api/temporizador").permitAll()
                        .requestMatchers(HttpMethod.GET, VERIFICACION).hasAuthority(UsuarioDetailsService.PENDIENTE)
                        .requestMatchers(HttpMethod.POST, FACTORES).hasAnyAuthority(autoridadesWebAuthn())
                        .requestMatchers(HttpMethod.GET, SEGURIDAD).hasAnyAuthority(CONSULTAR_EQUIPO.autoridades())
                        .requestMatchers(HttpMethod.GET, SEGURIDAD + "/monitor/codigos/*").hasAnyAuthority(MANTENIMIENTO.autoridades())
                        .requestMatchers(HttpMethod.POST, SEGURIDAD + "/tokens", SEGURIDAD + "/llaves/retirar", SEGURIDAD + "/sesiones/*/revocar").hasAnyAuthority(CONSULTAR_EQUIPO.autoridades())
                        .requestMatchers(HttpMethod.POST, SEGURIDAD + "/monitor/codigo", SEGURIDAD + "/monitor/sesiones/*/revocar").hasAnyAuthority(MANTENIMIENTO.autoridades())
                        .requestMatchers(HttpMethod.POST, SEGURIDAD + "/monitor/instalaciones", SEGURIDAD + "/monitor/instalaciones/revocar",
                                SEGURIDAD + "/monitor/altas").hasAnyAuthority(ADMINISTRAR_MONITOR.autoridades())
                        .requestMatchers("/usuarios/**").denyAll()
                        .requestMatchers(HttpMethod.GET, "/monitoreo/en-vivo", "/monitoreo/equipo/*/resumen").hasAnyAuthority(CONSULTAR_EQUIPO.autoridades())
                        .requestMatchers(HttpMethod.GET, "/monitoreo/equipo/*/detalle").hasAnyAuthority(CONSULTAR_HISTORIAL.autoridades())
                        .requestMatchers("/mantenimientos/**", "/api/mantenimientos/**").hasAnyAuthority(MANTENIMIENTO.autoridades())
                        .requestMatchers("/reportes/**").hasAnyAuthority(REPORTES.autoridades())
                        .requestMatchers("/api/computadoras/historial", "/equipos/**").hasAnyAuthority(CONSULTAR_HISTORIAL.autoridades())
                        .requestMatchers("/api/computadoras/verificacion", "/api/computadoras/buscar", "/", "/disponibilidad", "/disponibilidad/resultados").hasAnyAuthority(CONSULTAR_EQUIPO.autoridades())
                        .requestMatchers("/incidencias/*/editar", "/incidencias/*/diagnostico", "/incidencias/*/archivar", "/incidencias/*/fallas/*/descartar").hasAnyAuthority(GESTIONAR_INCIDENCIA.autoridades())
                        .requestMatchers("/incidencias/**").hasAnyAuthority(REGISTRAR_INCIDENCIA.autoridades())
                        .anyRequest().denyAll())
                .requestCache(cache -> cache.disable())
                .csrf(configuracion -> configuracion.csrfTokenRepository(csrfTokens))
                .exceptionHandling(excepciones -> excepciones.accessDeniedHandler((solicitud, respuesta, excepcion) -> {
                    var autenticacion = SecurityContextHolder.getContext().getAuthentication();
                    String ruta = FiltroSesionAutenticada.ruta(solicitud);
                    if (autenticacion != null && tieneSegundoFactorPendiente(autenticacion)
                            && "GET".equals(solicitud.getMethod()) && !ruta.startsWith("/api/") && !ruta.startsWith(SEGURIDAD + "/")) {
                        respuesta.sendRedirect(solicitud.getContextPath() + VERIFICACION);
                    } else {
                        respuesta.sendError(HttpServletResponse.SC_FORBIDDEN);
                    }
                }))
                .formLogin(formulario -> formulario.loginPage("/usuarios/login").loginProcessingUrl("/usuarios/login")
                        .successHandler(acceso::iniciar).failureHandler((solicitud, respuesta, excepcion) -> acceso.rechazar(solicitud, respuesta))
                        .permitAll())
                .logout(cierre -> cierre.addLogoutHandler((solicitud, respuesta, autenticacion) -> acceso.cerrar(autenticacion))
                        .logoutSuccessUrl("/usuarios/login?salio"));
        http.addFilterAfter((solicitud, respuesta, cadena) -> {
            CsrfToken token = (CsrfToken) solicitud.getAttribute(CsrfToken.class.getName());
            if (token != null) {
                token.getToken();
            }
            cadena.doFilter(solicitud, respuesta);
        }, CsrfFilter.class);
        ControlActividad actividad = controlActividad.getIfAvailable();
        if (actividad != null) {
            http.addFilterBefore(new FiltroInicioSesion(actividad), UsernamePasswordAuthenticationFilter.class);
        }
        http.addFilterBefore(new FiltroSesionAutenticada(sesiones, limites, acceso), UsernamePasswordAuthenticationFilter.class);
        registrarActividad(http, actividad);
        return http.build();
    }

    @Bean
    CsrfTokenRepository csrfTokens() {
        return new HttpSessionCsrfTokenRepository();
    }

    static boolean tieneSegundoFactorPendiente(org.springframework.security.core.Authentication autenticacion) {
        return autenticacion.getAuthorities().stream()
                .anyMatch(autoridad -> UsuarioDetailsService.PENDIENTE.equals(autoridad.getAuthority()));
    }

    private static String[] autoridadesWebAuthn() {
        String[] roles = CONSULTAR_EQUIPO.autoridades();
        String[] autoridades = java.util.Arrays.copyOf(roles, roles.length + 1);
        autoridades[roles.length] = UsuarioDetailsService.PENDIENTE;
        return autoridades;
    }

    private static void registrarActividad(HttpSecurity http, ControlActividad actividad) {
        if (actividad != null) {
            http.addFilterAfter(new FiltroActividad(actividad), AuthorizationFilter.class);
        }
    }
}
