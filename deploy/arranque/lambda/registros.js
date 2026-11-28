import { FilterLogEventsCommand, PutLogEventsCommand } from '@aws-sdk/client-cloudwatch-logs';
import { MENSAJES } from './historial.js';

const DIA_MS = 86400000;
const fechaLima = new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Lima', year: 'numeric', month: '2-digit', day: '2-digit' });
const FUENTES = {
  'host/k3s': 'K3s',
  'host/arranque': 'Arranque',
  'host/apagado': 'Apagado'
};
const flujoSpring = /^host\/trazalab(?:__var_log_pods_default_trazalab-[a-z\d-]+_[a-f\d-]+_trazalab_\d+\.log)?$/;
const flujoPostgres = /^host\/postgres(?:__var_log_pods_default_trazalab-postgres-[a-z\d-]+_[a-f\d-]+_postgres_\d+\.log)?$/;
const MARCADOR = 'TRAZALAB_EVENTO ';
const UUID = /^[a-f\d]{8}(?:-[a-f\d]{4}){3}-[a-f\d]{12}$/;
const VERSION = /^v(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)$/;
const datoSensible = /(?:pass(?:word|wd)|contrase[ñn]a|secret|authorization|cookie|(?:access|refresh|id)[_ -]?token|BEGIN [\w ]*PRIVATE KEY|\b(?:AKIA|ASIA)[A-Z\d]{16}\b|\beyJ[\w-]+\.[\w-]+\.[\w-]+\b|[\w.+-]+@[\w.-]+|\b(?:statement|parameters|bind|jdbc):)/iu;

function diaEnLima(fecha) {
  return fechaLima.format(fecha);
}

function inicioDelDia(dia) {
  const inicio = Date.parse(`${dia}T00:00:00-05:00`);
  if (!/^\d{4}-\d\d-\d\d$/.test(dia ?? '') || !Number.isFinite(inicio) || diaEnLima(inicio) !== dia) {
    return null;
  }
  return inicio;
}

function textoSeguro(mensaje) {
  return mensaje.slice(0, 16384).split(/\r?\n/u).map(linea => datoSensible.test(linea)
    ? '[Línea omitida por contener datos sensibles]'
    : linea.replace(/[\x00-\x08\x0b-\x1f\x7f\u202a-\u202e\u2066-\u2069]/gu, '')).join('\n')
    + (mensaje.length > 16384 ? '\n[Registro recortado]' : '');
}

const lineaDespliegue = [
  /^(?:Desplegando v\d+\.\d+\.\d+ por digest|Despliegue de v\d+\.\d+\.\d+ verificado con los tres endpoints)\.$/u,
  /^deployment(?:\.apps)?\/(?:trazalab|trazalab-postgres) (?:successfully rolled out|image updated)$/u,
  /^Waiting for deployment "(?:trazalab|trazalab-postgres)" rollout to finish: \d+(?: (?:out of|of) \d+)? (?:new replicas have been updated|old replicas are pending termination|updated replicas are available)\.\.\.$/u,
  /^(?:Comprobando respaldo externo y restauración antes de actualizar|El volumen PostgreSQL no esta montado y retenido como se esperaba|El port-forward terminó antes de iniciar|No se pudo abrir el port-forward para verificar la aplicación|Otra operación de despliegue, respaldo o parada mantiene el bloqueo|El flujo SSM no posee el permiso externo de despliegue|Existe un despliegue interrumpido; requiere revisión y recuperación manual|Los manifiestos cambiaron: requieren revisión y aplicación antes del despliegue)\.$/u,
  /^error: (?:timed out waiting for the condition|deployment "(?:trazalab|trazalab-postgres)" exceeded its progress deadline)$/u,
  /^curl: \(\d+\) (?:The requested URL returned error: \d{3}|Operation timed out after \d+ milliseconds with \d+ bytes received)$/u
];

function salidaDespliegue(mensaje) {
  const lineas = mensaje.split(/\r?\n/u).map(linea => linea.trim()).filter(Boolean);
  const publicables = [];
  let omitidas = 0;
  for (const linea of lineas) {
    if (lineaDespliegue.some(patron => patron.test(linea))) {
      publicables.push(linea);
    } else if (/^Respaldo cifrado restaurado y verificado: s3:\/\/\S+ \(versión \S+, SHA-256 [a-f\d]{64}\)\.$/u.test(linea)) {
      publicables.push('Respaldo cifrado restaurado y verificado.');
    } else {
      omitidas += 1;
    }
  }
  if (omitidas) {
    publicables.push(`[${omitidas} líneas reservadas para la consola de SSM]`);
  }
  return textoSeguro(publicables.join('\n'));
}

function eventoDespliegue(mensaje) {
  if (!mensaje.startsWith(MARCADOR)) {
    return null;
  }

  const evento = JSON.parse(mensaje.slice(MARCADOR.length));
  if (!UUID.test(evento.comandoSsm) || !VERSION.test(evento.version) || !/^[a-f\d]{40}$/.test(evento.commit)) {
    return null;
  }

  const detalles = `${evento.version} (commit ${evento.commit}, comando ${evento.comandoSsm})`;
  if (evento.tipo === 'despliegue_solicitado') {
    return `SSM aceptó el despliegue ${detalles}`;
  }
  if (evento.tipo === 'despliegue_resultado' && ['Success', 'Failed', 'TimedOut', 'Cancelled', 'Cancelling', 'SinConfirmar'].includes(evento.estadoSsm)) {
    return `SSM informó ${evento.estadoSsm} para el despliegue ${detalles}`;
  }
  return null;
}

export function crearRegistros({ cliente, grupo, instancia, reloj = Date.now }) {
  const flujoSsm = /^([a-f\d-]{36})\/(i-[a-f\d]{8,17})\/desplegar\/(stdout|stderr)$/;

  function normalizar(evento) {
    const { eventId: id, timestamp, logStreamName: flujo, message: mensaje } = evento;
    if (!id || !Number.isSafeInteger(timestamp) || typeof mensaje !== 'string' || !mensaje.trim()) {
      return null;
    }

    const fecha = new Date(timestamp).toISOString();
    if (Object.hasOwn(FUENTES, flujo)) {
      return { id, fecha, origen: FUENTES[flujo], mensaje: textoSeguro(mensaje) };
    }

    const origen = flujoSpring.test(flujo) ? 'Spring Boot' : flujoPostgres.test(flujo) ? 'PostgreSQL' : null;
    if (origen) {
      const linea = mensaje.replace(/^\S+ (?:stdout|stderr) F /u, '');
      return { id, fecha, origen, mensaje: textoSeguro(linea) };
    }

    const ssm = flujo?.match(flujoSsm);
    if (ssm?.[2] === instancia && UUID.test(ssm[1])) {
      return { id, fecha, origen: `SSM ${ssm[3]}`, mensaje: salidaDespliegue(mensaje), comandoSsm: ssm[1] };
    }

    if (flujo === 'despliegues') {
      const detalle = eventoDespliegue(mensaje);
      return detalle ? { id, fecha, origen: 'Despliegue', mensaje: detalle } : null;
    }

    if (flujo === 'panel/ec2' || flujo === 'panel/https') {
      const dato = JSON.parse(mensaje);
      if (typeof dato.mensaje === 'string') {
        return { id: UUID.test(dato.id) ? dato.id : id, fecha, origen: flujo === 'panel/ec2' ? 'EC2' : 'HTTPS', mensaje: textoSeguro(dato.mensaje) };
      }
    }
    return null;
  }

  async function consultar(dia, cursor) {
    const startTime = inicioDelDia(dia);
    const hoy = inicioDelDia(diaEnLima(reloj()));
    if (startTime === null || startTime > hoy || startTime < hoy - 29 * DIA_MS) {
      return null;
    }

    let nextToken;
    if (cursor !== undefined) {
      if (typeof cursor !== 'string' || cursor.length > 4096 || !cursor.startsWith(`${dia}.`) || !/^[\w-]+$/.test(cursor.slice(11))) {
        return null;
      }
      nextToken = Buffer.from(cursor.slice(11), 'base64url').toString('utf8');
    }

    const signal = AbortSignal.timeout(4500);
    const registros = new Map();
    for (let pagina = 0; pagina < 3; pagina += 1) {
      let respuesta;
      try {
        respuesta = await cliente.send(new FilterLogEventsCommand({
          logGroupName: grupo,
          startTime,
          endTime: startTime + DIA_MS - 1,
          startFromHead: false,
          limit: 80,
          nextToken
        }), { abortSignal: signal });
      } catch (error) {
        if (cursor && error.name === 'InvalidParameterException') {
          return null;
        }
        throw error;
      }

      for (const evento of respuesta.events || []) {
        try {
          const entrada = normalizar(evento);
          if (entrada && !registros.has(entrada.id)) {
            registros.set(entrada.id, entrada);
          }
        } catch {
          continue;
        }
      }

      if (respuesta.nextToken === nextToken) {
        nextToken = undefined;
      } else {
        nextToken = respuesta.nextToken;
      }
      if (registros.size || !nextToken) {
        break;
      }
    }

    return { registros: [...registros.values()], cursor: nextToken ? `${dia}.${Buffer.from(nextToken).toString('base64url')}` : null };
  }

  async function escribir(flujo, dato, fecha) {
    const timestamp = Date.parse(fecha || '');
    await cliente.send(new PutLogEventsCommand({
      logGroupName: grupo,
      logStreamName: flujo,
      logEvents: [{ timestamp: Number.isFinite(timestamp) ? timestamp : reloj(), message: JSON.stringify(dato) }]
    }), { abortSignal: AbortSignal.timeout(1500) });
  }

  return {
    consultar,
    registrarEc2(tipo, fecha, id) {
      return escribir('panel/ec2', { id, mensaje: MENSAJES[tipo] }, fecha);
    },
    registrarConsulta(informe) {
      const respuesta = informe.respuesta ? ` ${JSON.stringify(informe.respuesta)}` : '';
      const motivo = informe.motivo ? ` - ${informe.motivo}` : '';
      const codigo = informe.codigoHttp === null ? 'sin respuesta HTTP' : `HTTP ${informe.codigoHttp}`;
      return escribir('panel/https', { mensaje: `GET ${informe.ruta} ${codigo} (${informe.duracionMs} ms)${respuesta}${motivo}` });
    }
  };
}
