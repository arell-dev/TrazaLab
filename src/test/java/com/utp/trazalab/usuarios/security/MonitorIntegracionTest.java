package com.utp.trazalab.usuarios.security;

import com.utp.trazalab.monitor.MonitoreoCambio;
import com.utp.trazalab.monitor.MonitoreoSenal;
import com.utp.trazalab.monitor.MonitoreoService;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "logging.file.name=")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@RecordApplicationEvents
class MonitorIntegracionTest {
    private static final String BASE = "/api/v1/monitor";

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MonitorCredenciales credenciales;
    @Autowired private TokensApi tokens;
    @Autowired private MonitoreoService monitor;
    @Autowired private MockMvc mvc;
    @Autowired private JsonMapper json;
    @Autowired private ApplicationEvents cambios;
    @Autowired private PasswordEncoder contrasenas;

    @DynamicPropertySource
    static void base(DynamicPropertyRegistry propiedades) {
        propiedades.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        propiedades.add("spring.datasource.username", POSTGRES::getUsername);
        propiedades.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void limitaLaInstalacionYConservaLaTelemetriaSinTocarElHistorialTecnico() throws Exception {
        Equipo equipo = equipo("MONITOR-OP");
        var admin = usuario("admin-monitor@prueba.local", "Administrador", true);
        String instalacion = instalar(admin, equipo);
        mvc.perform(get(BASE + "/identidad")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/identidad").header("Authorization", bearer(instalacion)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.codigoQr").value(equipo.qr()));
        mvc.perform(get(BASE + "/sesion/identidad").header("Authorization", bearer(instalacion))).andExpect(status().isForbidden());
        mvc.perform(put(BASE + "/mantenimiento").header("Authorization", bearer(instalacion))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activo\":true}"))
                .andExpect(status().isForbidden());

        confirmarSenal(instalacion);
        long cambiosAntes = cambios.stream(MonitoreoCambio.class).filter(cambio -> cambio.computadoraId() == equipo.id()).count();
        confirmarSenal(instalacion);
        assertEquals(cambiosAntes, cambios.stream(MonitoreoCambio.class).filter(cambio -> cambio.computadoraId() == equipo.id()).count());
        assertTrue(cambios.stream(MonitoreoSenal.class).anyMatch(senal -> senal.computadoraId() == equipo.id()));
        UUID apagado = UUID.randomUUID();
        enviarEvento(instalacion, apagado, "APAGADO", Instant.now().plusSeconds(1));
        enviarEvento(instalacion, apagado, "APAGADO", Instant.now().plusSeconds(1));
        enviarEvento(instalacion, UUID.randomUUID(), "INICIO", Instant.now().minusSeconds(5));
        assertEquals(2, monitor.detalle(equipo.id()).eventos().size());
        assertEquals("APAGADO_NOTIFICADO", monitor.estado(equipo.id()).energia());
        jdbc.update("UPDATE monitor_estado_equipo SET ultima_comunicacion = statement_timestamp() - INTERVAL '16 seconds' WHERE computadora_id = ?", equipo.id());
        monitor.vencerConexiones();
        assertEquals("SIN_COMUNICACION", monitor.estado(equipo.id()).conectividad());
        assertEquals("APAGADO_NOTIFICADO", monitor.estado(equipo.id()).energia());

        String tecnico = sesion(instalacion, admin, credenciales.generarCodigo(admin.identidad(), admin.navegador())).token();
        mvc.perform(get(BASE + "/sesion/identidad").header("Authorization", bearer(tecnico)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.codigoQr").value(equipo.qr()));
        mvc.perform(post(BASE + "/senal").header("Authorization", bearer(tecnico))).andExpect(status().isForbidden());
        var activar = put(BASE + "/mantenimiento").header("Authorization", bearer(tecnico)).contentType(MediaType.APPLICATION_JSON).content("{\"activo\":true}");
        mvc.perform(activar).andExpect(status().isOk()).andExpect(jsonPath("$.mantenimientoActivo").value(true));
        mvc.perform(activar).andExpect(status().isOk());
        assertEquals(1, numero("SELECT COUNT(*) FROM monitor_modo_mantenimiento WHERE computadora_id = ?", equipo));
        assertEquals(0, numero("SELECT COUNT(*) FROM mantenimiento WHERE computadora_id = ?", equipo));
        assertEquals(0, numero("SELECT COUNT(*) FROM incidencia WHERE computadora_id = ?", equipo));
        assertEquals("operativa", jdbc.queryForObject("SELECT estado FROM computadora WHERE computadora_id = ?", String.class, equipo.id()));

        mvc.perform(put(BASE + "/mantenimiento").header("Authorization", bearer(tecnico))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activo\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mantenimientoActivo").value(false));
        assertFalse(monitor.estado(equipo.id()).mantenimientoActivo());
        assertEquals(1, numero("SELECT COUNT(*) FROM monitor_modo_mantenimiento WHERE computadora_id = ? AND fin_usuario_id IS NOT NULL", equipo));

        credenciales.revocarInstalacion(admin.identidad(), admin.navegador(), equipo.qr());
        mvc.perform(get(BASE + "/identidad").header("Authorization", bearer(instalacion))).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/identidad").header("Authorization", bearer(tecnico))).andExpect(status().isUnauthorized());
    }

    @Test
    void exigePasskeyYRolParaElCodigoYDetectaReutilizacionDeRenovacion() throws Exception {
        var admin = usuario("admin-renovacion@prueba.local", "Administrador", true);
        var soporte = usuario("soporte-monitor@prueba.local", "Técnico de Soporte", true);
        var docente = usuario("docente-monitor@prueba.local", "Docente", true);
        var sinVerificar = usuario("no-verificado@prueba.local", "Técnico de Laboratorio", false);
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> credenciales.generarCodigo(docente.identidad(), docente.navegador()));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> credenciales.generarCodigo(sinVerificar.identidad(), sinVerificar.navegador()));
        String instalacion = instalar(admin, equipo("MONITOR-RENOVACION"));
        String otraInstalacion = instalar(admin, equipo("MONITOR-OTRO"));
        String codigoVencido = credenciales.generarCodigo(soporte.identidad(), soporte.navegador());
        jdbc.update("UPDATE monitor_codigo_cli SET vence = statement_timestamp() - INTERVAL '1 minute' WHERE usuario_id = ?", soporte.identidad().usuarioId());
        mvc.perform(post(BASE + "/sesion").header("Authorization", bearer(instalacion)).contentType(MediaType.APPLICATION_JSON)
                        .content(inicio(soporte, codigoVencido))).andExpect(status().isUnauthorized());

        String codigo = credenciales.generarCodigo(soporte.identidad(), soporte.navegador());
        var sesion = sesion(instalacion, soporte, codigo);
        mvc.perform(post(BASE + "/sesion").header("Authorization", bearer(instalacion)).contentType(MediaType.APPLICATION_JSON)
                        .content(inicio(soporte, codigo))).andExpect(status().isUnauthorized());
        String renovar = "{\"renovacion\":\"" + sesion.renovacion() + "\"}";
        mvc.perform(post(BASE + "/sesion/renovar").header("Authorization", bearer(otraInstalacion))
                        .contentType(MediaType.APPLICATION_JSON).content(renovar)).andExpect(status().isUnauthorized());
        MvcResult rotada = mvc.perform(post(BASE + "/sesion/renovar").header("Authorization", bearer(instalacion))
                        .contentType(MediaType.APPLICATION_JSON).content(renovar)).andExpect(status().isOk()).andReturn();
        String tokenNuevo = campo(rotada, "token");
        assertNotEquals(sesion.token(), tokenNuevo);
        mvc.perform(get(BASE + "/identidad").header("Authorization", bearer(sesion.token()))).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/identidad").header("Authorization", bearer(tokenNuevo))).andExpect(status().isOk());
        mvc.perform(post(BASE + "/sesion/renovar").header("Authorization", bearer(instalacion))
                        .contentType(MediaType.APPLICATION_JSON).content(renovar)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/identidad").header("Authorization", bearer(tokenNuevo))).andExpect(status().isUnauthorized());

        Sesion otra = sesion(instalacion, soporte, credenciales.generarCodigo(soporte.identidad(), soporte.navegador()));
        String revocacion = "{\"revocacion\":\"" + otra.revocacion() + "\"}";
        mvc.perform(post(BASE + "/sesion/renovar").header("Authorization", bearer(instalacion))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"renovacion\":\"" + otra.revocacion() + "\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/sesion/cerrar").header("Authorization", bearer(otraInstalacion))
                        .contentType(MediaType.APPLICATION_JSON).content(revocacion)).andExpect(status().isNoContent());
        mvc.perform(get(BASE + "/identidad").header("Authorization", bearer(otra.token()))).andExpect(status().isOk());
        mvc.perform(post(BASE + "/sesion/cerrar").header("Authorization", bearer(instalacion))
                        .contentType(MediaType.APPLICATION_JSON).content(revocacion)).andExpect(status().isNoContent());
        mvc.perform(get(BASE + "/identidad").header("Authorization", bearer(otra.token()))).andExpect(status().isUnauthorized());
    }

    @Test
    void reflejaVigenciaSustitucionYConsumoDeCodigosSinRevelarElCodigoEnElEstado() throws Exception {
        var admin = usuario("admin-codigos@prueba.local", "Administrador", true);
        var soporte = usuario("soporte-codigos@prueba.local", "Técnico de Soporte", true);
        Equipo equipo = equipo("MONITOR-ESTADOS-CODIGO");

        var codigoConsolaAnterior = credenciales.emitirCodigo(soporte.identidad(), soporte.navegador());
        var codigoConsola = credenciales.emitirCodigo(soporte.identidad(), soporte.navegador());
        assertEquals("REEMPLAZADO", credenciales.estadoCodigo(codigoConsolaAnterior.id(), soporte.identidad(), soporte.navegador()).estado());
        assertEquals("ACTIVO", credenciales.estadoCodigo(codigoConsola.id(), soporte.identidad(), soporte.navegador()).estado());

        String instalacion = instalar(admin, equipo);
        sesion(instalacion, soporte, codigoConsola.codigo());
        assertEquals("USADO", credenciales.estadoCodigo(codigoConsola.id(), soporte.identidad(), soporte.navegador()).estado());

        var instalacionAnterior = credenciales.emitirAprovisionamiento(admin.identidad(), admin.navegador(), equipo.qr());
        var aprovisionamiento = credenciales.emitirAprovisionamiento(admin.identidad(), admin.navegador(), equipo.qr());
        assertEquals("REEMPLAZADO", credenciales.estadoCodigo(instalacionAnterior.id(), admin.identidad(), admin.navegador()).estado());
        assertEquals("ACTIVO", credenciales.estadoCodigo(aprovisionamiento.id(), admin.identidad(), admin.navegador()).estado());

        credenciales.instalar(aprovisionamiento.codigo()).orElseThrow();
        assertEquals("USADO", credenciales.estadoCodigo(aprovisionamiento.id(), admin.identidad(), admin.navegador()).estado());

        var codigoVencido = credenciales.emitirCodigo(soporte.identidad(), soporte.navegador());
        jdbc.update("UPDATE monitor_codigo_estado SET vence = statement_timestamp() - INTERVAL '1 second' WHERE emision_id = ?", codigoVencido.id());
        var estadoVencido = credenciales.estadoCodigo(codigoVencido.id(), soporte.identidad(), soporte.navegador());
        assertEquals("EXPIRADO", estadoVencido.estado());
        assertTrue(estadoVencido.vence().isBefore(estadoVencido.servidorAhora()));
    }

    @Test
    void firmaTokensConUnaClaveEfimeraEnElPerfilLocal() {
        assertTrue(tokens.firmaEfimeraLocal());
    }

    @Test
    void autorizaUnAulaYLaPcEntregaSusDatosDuranteLaInstalacion() throws Exception {
        Cuenta admin = usuario("alta-monitor@prueba.local", "Administrador", true);
        int aula = jdbc.queryForObject("""
                SELECT u.ubicacion_id
                FROM ubicacion u JOIN sede s USING (sede_id)
                WHERE u.tipo = 'AULA' AND s.nombre = 'UTP Sede Piura'
                ORDER BY u.edificio, u.piso, u.nombre
                LIMIT 1
                """, Integer.class);
        int anterior = jdbc.queryForObject("""
                SELECT COALESCE(MAX(SUBSTRING(codigo_qr FROM '^PC-([0-9]+)$')::INTEGER), 0)
                FROM computadora
                """, Integer.class);

        MonitorCredenciales.CodigoEmitido autorizacion = credenciales.emitirAutorizacionAlta(admin.identidad(), admin.navegador(), aula);
        assertEquals("ACTIVO", credenciales.estadoCodigo(autorizacion.id(), admin.identidad(), admin.navegador()).estado());

        mvc.perform(post(BASE + "/instalacion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"" + autorizacion.codigo() + "\"}"))
                .andExpect(status().isBadRequest());
        assertEquals("ACTIVO", credenciales.estadoCodigo(autorizacion.id(), admin.identidad(), admin.navegador()).estado());

        String serie = "SERIE-ALTA-" + UUID.randomUUID();
        String solicitud = """
                {"codigo":"%s","numeroSerie":"%s","marca":"Dell Inc.","modelo":"OptiPlex 7010"}
                """.formatted(autorizacion.codigo(), serie);
        mvc.perform(post(BASE + "/instalacion").contentType(MediaType.APPLICATION_JSON).content(solicitud))
                .andExpect(status().isOk()).andExpect(jsonPath("$.equipo.codigoQr").value("PC-%03d".formatted(anterior + 1)));

        var equipoRegistrado = jdbc.queryForMap("SELECT codigo_qr, numero_serie, marca, modelo, ubicacion_id FROM computadora WHERE numero_serie = ?", serie);
        assertEquals("PC-%03d".formatted(anterior + 1), equipoRegistrado.get("codigo_qr"));
        assertEquals("Dell Inc.", equipoRegistrado.get("marca"));
        assertEquals("OptiPlex 7010", equipoRegistrado.get("modelo"));
        assertEquals(aula, equipoRegistrado.get("ubicacion_id"));

        mvc.perform(post(BASE + "/instalacion").contentType(MediaType.APPLICATION_JSON).content(solicitud))
                .andExpect(status().isUnauthorized());
        assertEquals("USADO", credenciales.estadoCodigo(autorizacion.id(), admin.identidad(), admin.navegador()).estado());
    }

    @Test
    void muestraElSelectorDeAulaCompartidoEnElAltaDeUnaPcNueva() throws Exception {
        String correo = "selector-alta-monitor@prueba.local";
        String clave = "clave-de-ensayo";
        jdbc.update("""
                INSERT INTO usuario (rol_id, nombres, apellidos, correo, password_hash)
                SELECT rol_id, 'Cuenta', 'Selector', ?, ? FROM rol WHERE nombre = 'Administrador'
                """, correo, contrasenas.encode(clave));
        var login = mvc.perform(post("/usuarios/login").with(csrf())
                        .param("username", correo).param("password", clave))
                .andExpect(redirectedUrl("/disponibilidad"))
                .andReturn();
        Cookie cookie = login.getResponse().getCookie("SESSION");
        assertNotNull(cookie);
        jdbc.update("""
                UPDATE sesion_autenticada SET verificada = statement_timestamp()
                WHERE usuario_id = (SELECT usuario_id FROM usuario WHERE correo = ?)
                """, correo);

        mvc.perform(get("/usuarios/seguridad").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("dialogo-ubicacion-alta-monitor")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("torre-alta-monitor")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Usar esta aula")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("serie-alta-monitor"))));

        int aula = jdbc.queryForObject("""
                SELECT u.ubicacion_id
                FROM ubicacion u JOIN sede s USING (sede_id)
                WHERE u.tipo = 'AULA' AND s.nombre = 'UTP Sede Piura'
                ORDER BY u.edificio, u.piso, u.nombre
                LIMIT 1
                """, Integer.class);
        mvc.perform(post("/usuarios/seguridad/monitor/altas").cookie(cookie).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ubicacionId\":" + aula + "}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.codigo").isNotEmpty());
    }

    private Equipo equipo(String qr) {
        int id = jdbc.queryForObject("""
                INSERT INTO computadora (codigo_qr, numero_serie, marca, modelo, ubicacion_id)
                SELECT ?, ?, 'Ensayo', 'Monitor', ubicacion_id FROM ubicacion ORDER BY ubicacion_id LIMIT 1
                RETURNING computadora_id
                """, Integer.class, qr, qr + "-SERIE");
        return new Equipo(id, qr);
    }

    private Cuenta usuario(String correo, String rol, boolean reciente) {
        int usuario = jdbc.queryForObject("""
                INSERT INTO usuario (rol_id, nombres, apellidos, correo, password_hash)
                SELECT rol_id, 'Cuenta', 'Monitoreo', ?, ? FROM rol WHERE nombre = ? RETURNING usuario_id
                """, Integer.class, correo, "$2a$10$LLLLLLLLLLLLLLLLLLLLLL6f83kviuuWFF0Lh6CL87ogXV6z3mD0", rol);
        UUID sesion = UUID.randomUUID();
        String navegador = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO sesion_autenticada (sesion_id, usuario_id, version_seguridad, navegador_id, inicio, ultimo_acceso, verificada, navegador, completa)
                VALUES (?, ?, 0, ?, statement_timestamp(), statement_timestamp(),
                    CASE WHEN ? THEN statement_timestamp() ELSE NULL END, 'Prueba', TRUE)
                """, sesion, usuario, navegador, reciente);
        return new Cuenta(new IdentidadSesion(sesion, usuario, correo), navegador);
    }

    private String instalar(Cuenta admin, Equipo equipo) throws Exception {
        String codigo = credenciales.generarAprovisionamiento(admin.identidad(), admin.navegador(), equipo.qr());
        var resultado = mvc.perform(post(BASE + "/instalacion").contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"" + codigo + "\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.equipo.codigoQr").value(equipo.qr())).andReturn();
        return campo(resultado, "token");
    }

    private Sesion sesion(String instalacion, Cuenta cuenta, String codigo) throws Exception {
        var resultado = mvc.perform(post(BASE + "/sesion").header("Authorization", bearer(instalacion)).contentType(MediaType.APPLICATION_JSON)
                        .content(inicio(cuenta, codigo))).andExpect(status().isOk()).andReturn();
        return new Sesion(campo(resultado, "token"), campo(resultado, "renovacion"), campo(resultado, "revocacion"));
    }

    private String inicio(Cuenta cuenta, String codigo) {
        return "{\"correo\":\"" + cuenta.identidad().correo() + "\",\"codigo\":\"" + codigo + "\"}";
    }

    private void confirmarSenal(String instalacion) throws Exception {
        mvc.perform(post(BASE + "/senal").header("Authorization", bearer(instalacion)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.conectividad").value("EN_LINEA"));
    }

    private void enviarEvento(String instalacion, UUID id, String tipo, Instant fecha) throws Exception {
        var lote = """
                {"eventos":[{"id":"%s","tipo":"%s","fuente":"Windows","observadoUtc":"%s","datos":{}}]}
                """.formatted(id, tipo, fecha);
        mvc.perform(post(BASE + "/eventos").header("Authorization", bearer(instalacion)).contentType(MediaType.APPLICATION_JSON).content(lote))
                .andExpect(status().isOk()).andExpect(jsonPath("$.confirmados[0]").value(id.toString()));
    }

    private int numero(String consulta, Equipo equipo) {
        return jdbc.queryForObject(consulta, Integer.class, equipo.id());
    }

    private String campo(MvcResult respuesta, String campo) throws Exception {
        return json.readTree(respuesta.getResponse().getContentAsByteArray()).get(campo).asString();
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private record Equipo(int id, String qr) {
    }

    private record Cuenta(IdentidadSesion identidad, String navegador) {
    }

    private record Sesion(String token, String renovacion, String revocacion) {
    }
}
