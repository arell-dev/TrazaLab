package com.utp.trazalab.trazabilidad.service;

import com.utp.trazalab.trazabilidad.dto.SugerenciaDiagnosticoDto;
import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class AsistenteDiagnostico {
    private record Regla(Pattern patron, CausaIncidencia causa, String comprobacion) {
    }

    private static final List<Regla> REGLAS = List.of(
            new Regla(Pattern.compile("\\b(?:desconect\\w* (?:a proposito|intencionalmente)|(?:usuario|estudiante|alguien) (?:lo )?desconect\\w*)\\b"),
                    CausaIncidencia.ACCION_HUMANA, "Comprueba si hubo una desconexión manual y si el equipo funcionó al reconectarlo."),
            new Regla(Pattern.compile("\\b(?:polvo acumulado|ventilacion obstruida|limpieza pendiente|mantenimiento vencido)\\b"),
                    CausaIncidencia.FALTA_MANTENIMIENTO, "Consulta la fecha del último mantenimiento y revisa limpieza, ventilación y temperatura."),
            new Regla(Pattern.compile("\\b(?:desactivad[oa] en (?:la configuracion|windows)|deshabilitad[oa] en windows|controlador (?:deshabilitado|incompatible)|configuracion (?:es )?incorrecta)\\b"),
                    CausaIncidencia.SISTEMA_CONFIGURACION, "Verifica la configuración y el controlador. Registra el ajuste que restablece el servicio."),
            new Regla(Pattern.compile("\\b(?:errores? de (?:smart|memtest)|componente (?:danado|quemado))\\b"),
                    CausaIncidencia.COMPONENTE, "Repite la prueba del componente y registra el resultado o el código de error."),
            new Regla(Pattern.compile("\\b(?:pantallazos? azules?|pantallas? azules?|bsod)\\b"),
                    CausaIncidencia.POR_DETERMINAR, "Registra el código de detención, revisa los eventos del sistema y prueba memoria y almacenamiento."),
            new Regla(Pattern.compile("\\b(?:teclado|mouse|periferico|cable)\\b"),
                    CausaIncidencia.POR_DETERMINAR, "Revisa la conexión, prueba otro puerto y comprueba la configuración del periférico."));
    private static final Pattern NEGACION = Pattern.compile(
            "\\b(?:sin|ausencia de|se descarto|no(?: (?:(?:se|ha|habia|fue) )*(?:observ\\w*|detect\\w*|encontr\\w*|hay|habia|present\\w*|confirm\\w*|identific\\w*|evidenci\\w*|hubo|estab\\w*|exist\\w*))?)"
                    + "(?: (?:que|lo|la|el|una?|ningun[oa]?|rastro|evidencia|indicios?|de)){0,4}\\s+$");

    private AsistenteDiagnostico() {
    }

    static SugerenciaDiagnosticoDto sugerir(String descripcion) {
        String texto = Normalizer.normalize(descripcion, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
        List<Regla> coincidencias = REGLAS.stream()
                .filter(regla -> regla.patron().matcher(texto).results()
                        .anyMatch(coincidencia -> !NEGACION.matcher(texto.substring(0, coincidencia.start())).find()))
                .toList();
        List<CausaIncidencia> indicios = coincidencias.stream()
                .map(Regla::causa)
                .filter(causa -> causa != CausaIncidencia.POR_DETERMINAR)
                .distinct()
                .toList();
        CausaIncidencia causa = indicios.size() == 1 ? indicios.getFirst() : CausaIncidencia.POR_DETERMINAR;
        List<String> comprobaciones = coincidencias.isEmpty()
                ? List.of("Reproduce el síntoma y registra qué observaste, qué probaste y cuál fue el resultado.")
                : coincidencias.stream().map(Regla::comprobacion).toList();
        return new SugerenciaDiagnosticoDto(causa, comprobaciones);
    }
}
