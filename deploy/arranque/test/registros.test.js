import test from 'node:test';
import assert from 'node:assert/strict';
import { crearRegistros } from '../lambda/registros.js';
import { consultarHttps } from '../lambda/salud.js';

const ahora = Date.parse('2026-11-29T00:20:00.000Z');
const instancia = 'i-0123456789abcdef0';
const comando = '01234567-89ab-cdef-0123-456789abcdef';

test('consulta por día de Lima y continúa aunque CloudWatch devuelva una página vacía', async () => {
  const llamadas = [];
  const eventos = [
    { eventId: '1', timestamp: ahora, logStreamName: 'host/postgres__var_log_pods_default_trazalab-postgres-666d5b954f-c6m5g_db712e70-0b85-483c-b655-45cdf96819af_postgres_0.log', message: '2026-11-29T00:20:00.0Z stdout F database system is ready to accept connections' },
    { eventId: '2', timestamp: ahora, logStreamName: `${comando}/${instancia}/desplegar/stdout`, message: 'Desplegando v0.0.13 por digest.\nCommand was: SELECT correo FROM usuario;' },
    { eventId: '3', timestamp: ahora, logStreamName: `${comando}/${instancia}/otro/stdout`, message: 'dato ajeno' },
    { eventId: '4', timestamp: ahora, logStreamName: 'host/trazalab', message: 'Authorization: Bearer reservado' }
  ];
  const cliente = { send: async ({ input }) => {
    llamadas.push(input);
    return input.nextToken ? { events: eventos } : { events: [], nextToken: 'continuación' };
  } };
  const registros = crearRegistros({ cliente, grupo: 'grupo', instancia, reloj: () => ahora });

  assert.equal(await registros.consultar('2026-11-29'), null);
  assert.equal(await registros.consultar('2026-10-29'), null);
  assert.equal(await registros.consultar('2026-02-30'), null);
  assert.equal(await registros.consultar('2026-11-28', '2026-11-27.YQ'), null);
  assert.equal(llamadas.length, 0);

  const resultado = await registros.consultar('2026-11-28');
  assert.equal(llamadas[0].startTime, Date.parse('2026-11-28T05:00:00Z'));
  assert.equal(llamadas[0].endTime, Date.parse('2026-11-29T04:59:59.999Z'));
  assert.equal(llamadas[1].nextToken, 'continuación');
  assert.deepEqual(resultado.registros.map(registro => registro.origen), ['PostgreSQL', 'SSM stdout', 'Spring Boot']);
  assert.equal(resultado.registros[0].mensaje, 'database system is ready to accept connections');
  assert.match(resultado.registros[1].mensaje, /Desplegando v0.0.13 por digest/);
  assert.equal(resultado.registros[1].comandoSsm, comando);
  assert.doesNotMatch(JSON.stringify(resultado), /SELECT|reservado"|dato ajeno/);
  assert.equal(resultado.cursor, null);
});

test('la comprobación conserva el HTTP 503 válido y descarta información adicional del cuerpo', async () => {
  const solicitud = async () => new Response(JSON.stringify({ estado: 'no disponible', secreto: 'reservado' }), {
    status: 503,
    headers: { 'content-type': 'application/json' }
  });
  const { informe } = await consultarHttps('https://ejemplo.invalid/api/health', solicitud);
  assert.equal(informe.codigoHttp, 503);
  assert.ok(informe.duracionMs >= 0);
  assert.deepEqual(informe.respuesta, { estado: 'no disponible' });
  assert.ok(informe.motivo);
});

test('una página de error HTML conserva el código sin mostrar el cuerpo', async () => {
  const solicitud = async () => new Response('<html>reservado</html>', {
    status: 502,
    headers: { 'content-type': 'text/html' }
  });
  const { informe } = await consultarHttps('https://ejemplo.invalid/api/health', solicitud);
  assert.equal(informe.codigoHttp, 502);
  assert.equal(informe.respuesta, null);
  assert.doesNotMatch(JSON.stringify(informe), /reservado/);
});
