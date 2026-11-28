export async function consultarHttps(url, solicitar = fetch) {
  const inicio = performance.now();
  const informe = { ruta: new URL(url).pathname, codigoHttp: null, duracionMs: 0, respuesta: null, motivo: null };
  const signal = AbortSignal.timeout(5000);

  try {
    const respuesta = await solicitar(url, { cache: 'no-store', redirect: 'manual', signal });
    informe.codigoHttp = respuesta.status;

    const codigoEsperado = respuesta.status === 200 || respuesta.status === 503;
    if (!codigoEsperado || !respuesta.headers.get('content-type')?.includes('application/json')) {
      await respuesta.body?.cancel();
      informe.motivo = respuesta.ok ? 'La respuesta no es JSON de salud.' : `El servidor respondió HTTP ${respuesta.status}.`;
      return { informe };
    }

    const lector = respuesta.body?.getReader();
    if (!lector) {
      informe.motivo = 'La respuesta no contiene un cuerpo.';
      return { informe };
    }

    const decodificador = new TextDecoder();
    let texto = '';
    let total = 0;
    while (true) {
      const bloque = await lector.read();
      if (bloque.done) {
        break;
      }

      total += bloque.value.byteLength;
      if (total > 8192) {
        await lector.cancel();
        informe.motivo = 'La respuesta excede el tamaño esperado.';
        return { informe };
      }

      texto += decodificador.decode(bloque.value, { stream: true });
    }

    const cuerpo = JSON.parse(texto + decodificador.decode());
    const estadoEsperado = respuesta.ok ? 'disponible' : 'no disponible';
    if (cuerpo?.estado !== estadoEsperado) {
      informe.motivo = 'La respuesta no coincide con el contrato de salud.';
      return { informe };
    }

    informe.respuesta = { estado: cuerpo.estado };
    if (!respuesta.ok) {
      informe.motivo = 'TrazaLab informó que el servicio no está disponible.';
    }

    return { informe, cabeceras: respuesta.headers };
  } catch (error) {
    informe.motivo = signal.aborted || error.name === 'TimeoutError'
      ? 'Se agotaron los 5 segundos de espera HTTPS.'
      : error instanceof SyntaxError ? 'El cuerpo contiene JSON inválido.' : 'No se pudo completar la conexión HTTPS.';
    return { informe };
  } finally {
    informe.duracionMs = Math.round(performance.now() - inicio);
  }
}
