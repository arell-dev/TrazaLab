package com.utp.trazalab.trazabilidad.service;

import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsistenteDiagnosticoTest {
    @Test
    void sugiereCausasCuandoElReporteIncluyeIndiciosConcretos() {
        assertEquals(CausaIncidencia.ACCION_HUMANA, AsistenteDiagnostico.sugerir("Cable desconectado A PROPÓSITO.").causa());
        assertEquals(CausaIncidencia.FALTA_MANTENIMIENTO, AsistenteDiagnostico.sugerir("Se observó polvo acumulado.").causa());
        assertEquals(CausaIncidencia.SISTEMA_CONFIGURACION, AsistenteDiagnostico.sugerir("Teclado desactivado en la configuración.").causa());
        assertEquals(CausaIncidencia.COMPONENTE, AsistenteDiagnostico.sugerir("Prueba con errores de Memtest.").causa());
    }

    @Test
    void conservaLaIncertidumbreAnteSintomasNegacionesOIndiciosEnConflicto() {
        var pantallazo = AsistenteDiagnostico.sugerir("Presenta pantallazos azules continuos.");
        assertEquals(CausaIncidencia.POR_DETERMINAR, pantallazo.causa());
        assertTrue(pantallazo.comprobaciones().stream().anyMatch(comprobacion -> comprobacion.contains("código de detención")));
        assertEquals(CausaIncidencia.POR_DETERMINAR, AsistenteDiagnostico.sugerir("No se observó polvo acumulado.").causa());

        var indiciosDistintos = AsistenteDiagnostico.sugerir("Polvo acumulado y teclado desactivado en Windows.");
        assertEquals(CausaIncidencia.POR_DETERMINAR, indiciosDistintos.causa());
        assertTrue(indiciosDistintos.comprobaciones().size() >= 2);
    }
}
