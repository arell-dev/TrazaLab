export function crearControlador({ configuracion, consultarUsuario, listarGrupos, consultarInstancia, iniciarInstancia, consultarSalud, consultarTemporizador, consultarDespliegue, consultarRespaldo, coordinador, historial, registros }) {
  async function registrar(tipo, fecha, identificador) {
    try {
      if (registros) {
        await registros.registrarEc2(tipo, fecha, identificador);
      } else {
        historial?.registrar(tipo, fecha, identificador);
      }
    } catch {
      console.warn('No se pudo registrar la transición de EC2.');
    }
  }

  function responder(codigo, contenido) {
    return {
      statusCode: codigo,
      headers: {
        'content-type': 'application/json; charset=utf-8',
        'cache-control': 'no-store',
        'x-content-type-options': 'nosniff'
      },
      body: JSON.stringify(typeof contenido === 'string' ? { estado: contenido } : contenido)
    };
  }

  async function autorizar(evento) {
    const claims = evento.requestContext?.authorizer?.jwt?.claims;
    if (!claims || claims.token_use !== 'access' || claims.iss !== configuracion.emisor || claims.client_id !== configuracion.cliente) {
      return false;
    }

    if (typeof claims.sub !== 'string' || typeof claims.username !== 'string' || typeof claims.scope !== 'string') {
      return false;
    }

    if (!claims.scope.split(' ').includes(configuracion.scope)) {
      return false;
    }
    const usuario = await consultarUsuario(claims.username);
    if (!usuario.enabled || usuario.sub !== claims.sub) {
      return false;
    }

    const grupos = await listarGrupos(claims.username);
    return grupos.includes(configuracion.grupo);
  }

  async function estadoActual(instancia) {
    if (instancia !== 'running') {
      const estados = { stopped: 'detenida', pending: 'iniciando', stopping: 'deteniendo' };
      return { estado: estados[instancia] ?? 'no disponible', instancia: instancia ?? null };
    }

    const consulta = await consultarSalud(configuracion.salud);
    const estado = consulta.respuesta?.estado === 'disponible' ? 'disponible' : 'comprobando';
    try {
      await registros?.registrarConsulta(consulta);
    } catch {
      console.warn('No se pudo registrar la consulta HTTPS.');
    }

    return { estado, instancia, consulta };
  }

  async function gestionarCambioEstado(evento) {
    const estado = evento.detail?.state;
    const instancia = evento.detail?.['instance-id'];

    if (evento.region !== configuracion.region || evento.account !== configuracion.cuenta || instancia !== configuracion.instancia) {
      return { procesado: false };
    }

    if (['pending', 'running', 'stopping', 'stopped'].includes(estado)) {
      await registrar(`ec2_${estado}`, evento.time, evento.id);
    }

    const estadoReal = await consultarInstancia(instancia);
    if (estadoReal !== estado) {
      return { procesado: false };
    }

    if (estado === 'running') {
      await coordinador.liberarTrasTransicion('arranque', instancia);
    } else if (estado === 'stopped') {
      await coordinador.liberarTrasTransicion('apagado', instancia);
    }

    return { procesado: true };
  }

  return async function controlador(evento) {
    if (evento.source === 'aws.ec2' && evento['detail-type'] === 'EC2 Instance State-change Notification') {
      return await gestionarCambioEstado(evento);
    }

    try {
      if (!await autorizar(evento)) {
        return responder(403, 'no autorizado');
      }

      if (evento.routeKey === 'GET /estado') {
        const instancia = await consultarInstancia(configuracion.instancia);
        return responder(200, await estadoActual(instancia));
      }

      if (evento.routeKey === 'GET /temporizador') {
        const temporizador = await consultarTemporizador?.(configuracion.salud);
        const lecturaValida = temporizador && temporizador.umbralSegundos === 1800
          && Number.isSafeInteger(temporizador.segundosRestantes) && temporizador.segundosRestantes >= 0 && temporizador.segundosRestantes <= temporizador.umbralSegundos
          && Number.isSafeInteger(temporizador.segundosInactivo) && temporizador.segundosInactivo >= 0
          && Number.isSafeInteger(temporizador.inactividadNanos) && temporizador.inactividadNanos >= 0
          && typeof temporizador.solicitudActiva === 'boolean' && typeof temporizador.drenando === 'boolean';

        if (!lecturaValida) {
          return responder(503, 'temporizador no disponible');
        }

        return responder(200, { estado: 'disponible', temporizador });
      }

      if (evento.routeKey === 'GET /historial') {
        const respuesta = responder(200, 'disponible');
        const [eventos, despliegue, respaldo] = await Promise.all([
          historial.consultar(),
          consultarDespliegue().catch(() => null),
          consultarRespaldo ? consultarRespaldo().catch(() => null) : null
        ]);
        respuesta.body = JSON.stringify({ eventos, despliegue, respaldo });
        return respuesta;
      }

      if (evento.routeKey === 'GET /registros') {
        const { dia, cursor } = evento.queryStringParameters || {};
        const pagina = await registros.consultar(dia, cursor);
        return pagina ? responder(200, pagina) : responder(400, 'fecha o cursor no válido');
      }

      if (evento.routeKey !== 'POST /iniciar') {
        return responder(404, 'no disponible');
      }

      const propietario = await coordinador.adquirir('arranque', configuracion.instancia);
      if (!propietario) {
        return responder(409, 'operación en curso');
      }

      let liberar = false;
      try {
        const estado = await consultarInstancia(configuracion.instancia);
        if (estado !== 'stopped') {
          if (estado === 'pending' || estado === 'running') {
            liberar = estado === 'running';
            return responder(202, await estadoActual(estado));
          }

          return responder(409, 'no disponible');
        }

        try {
          await iniciarInstancia(configuracion.instancia);
          await registrar('solicitud_aceptada');
        } catch (error) {
          await registrar('solicitud_incierta');
          const actual = await consultarInstancia(configuracion.instancia);
          if (actual === 'pending' || actual === 'running') {
            liberar = actual === 'running';
            return responder(202, 'iniciando');
          }

          if (actual === 'stopped') {
            liberar = true;
          }

          throw error;
        }

        return responder(202, 'iniciando');
      } finally {
        if (liberar) {
          await coordinador.liberar('arranque', propietario, configuracion.instancia);
        }
      }
    } catch {
      return responder(503, 'no disponible');
    }
  };
}
