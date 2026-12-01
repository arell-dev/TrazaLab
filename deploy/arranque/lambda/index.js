import { EC2Client, DescribeInstancesCommand, StartInstancesCommand } from '@aws-sdk/client-ec2';
import { CognitoIdentityProviderClient, AdminGetUserCommand, AdminListGroupsForUserCommand } from '@aws-sdk/client-cognito-identity-provider';
import { DynamoDBClient } from '@aws-sdk/client-dynamodb';
import { DynamoDBDocumentClient, GetCommand } from '@aws-sdk/lib-dynamodb';
import { CloudWatchLogsClient } from '@aws-sdk/client-cloudwatch-logs';
import { BackupClient } from '@aws-sdk/client-backup';
import { consultarProximoRespaldo } from './respaldo.js';
import { crearControlador } from './controlador.js';
import { crearCoordinador } from './coordinador.js';
import { crearHistorial } from './historial.js';
import { crearRegistros } from './registros.js';
import { consultarHttps } from './salud.js';

const instancia = process.env.INSTANCIA_ID;
const grupo = process.env.GRUPO_OPERADORES;
const pool = process.env.USER_POOL_ID;
const cliente = process.env.CLIENTE_ID;
const region = process.env.AWS_REGION;
const salud = process.env.SALUD_URL;
const cuenta = process.env.CUENTA_AWS;
const tablaCoordinador = process.env.COORDINADOR_TABLA;
const grupoHistorial = process.env.HISTORIAL_GRUPO;
const grupoRegistros = process.env.REGISTROS_GRUPO;
const planRespaldo = process.env.RESPALDO_PLAN_ID;

function validarConfiguracion() {
  if (grupoRegistros !== '/trazalab/panel/operaciones') {
    throw new Error('Grupo de registros inválido');
  }
  if (!/^i-[a-f0-9]{8,17}$/.test(instancia || '') || !/^[\w-]+$/.test(grupo || '') || !/^[\w-]+$/.test(pool || '') || !/^[a-z0-9]+$/.test(cliente || '') || !/^[0-9]{12}$/.test(cuenta || '') || !/^[A-Za-z0-9_.-]{3,255}$/.test(tablaCoordinador || '') || !/^\/aws\/lambda\/[A-Za-z0-9_-]+$/.test(grupoHistorial || '')) {
    throw new Error('Configuración incompleta');
  }

  const url = new URL(salud);
  if (url.protocol !== 'https:' || !url.hostname.endsWith('.cloudfront.net') || url.port || url.username || url.password || url.pathname !== '/api/health' || url.search || url.hash) {
    throw new Error('Dirección de salud inválida');
  }

  return url.href;
}

const urlSalud = validarConfiguracion();
const ec2 = new EC2Client({ region });
const cognito = new CognitoIdentityProviderClient({ region });
const dynamodb = DynamoDBDocumentClient.from(new DynamoDBClient({ region }));
const coordinador = crearCoordinador({ cliente: dynamodb, tabla: tablaCoordinador });
const logs = new CloudWatchLogsClient({ region });
const backup = new BackupClient({ region });
const historial = crearHistorial({ cliente: logs, grupo: grupoHistorial });
const registros = crearRegistros({ cliente: logs, grupo: grupoRegistros, instancia });

function convertirEnteroNoNegativo(valor) {
  if (!/^\d+$/.test(valor || '')) {
    return null;
  }

  const numero = Number(valor);
  return Number.isSafeInteger(numero) ? numero : null;
}

export const handler = crearControlador({
  configuracion: {
    instancia,
    grupo,
    cliente,
    cuenta,
    region,
    emisor: `https://cognito-idp.${region}.amazonaws.com/${pool}`,
    scope: 'trazalab/iniciar',
    salud: urlSalud
  },
  async consultarUsuario(username) {
    const usuario = await cognito.send(new AdminGetUserCommand({ UserPoolId: pool, Username: username }));
    const sub = usuario.UserAttributes?.find(atributo => atributo.Name === 'sub')?.Value;
    return { enabled: usuario.Enabled === true, sub };
  },
  async listarGrupos(username) {
    const grupos = [];
    let token;
    let paginas = 0;
    do {
      paginas += 1;

      if (paginas > 20) {
        throw new Error('Límite de grupos excedido');
      }

      const resultado = await cognito.send(new AdminListGroupsForUserCommand({ UserPoolId: pool, Username: username, NextToken: token, Limit: 60 }));
      grupos.push(...(resultado.Groups || []).map(item => item.GroupName));
      token = resultado.NextToken;

    } while (token);
    return grupos;
  },
  async consultarInstancia(id) {
    const resultado = await ec2.send(new DescribeInstancesCommand({ InstanceIds: [id] }));
    const instancias = (resultado.Reservations || []).flatMap(reserva => reserva.Instances || []);

    if (instancias.length !== 1 || instancias[0].InstanceId !== id) {
      throw new Error('Instancia no encontrada');
    }

    return instancias[0].State?.Name;
  },
  async iniciarInstancia(id) {
    await ec2.send(new StartInstancesCommand({ InstanceIds: [id] }));
  },
  async consultarDespliegue() {
    const respuesta = await dynamodb.send(new GetCommand({
      TableName: tablaCoordinador,
      Key: { pk: 'trazalab-ultimo-despliegue' },
      ConsistentRead: true
    }));

    const item = respuesta.Item;

    if (!item || typeof item.fecha !== 'string' || Number.isNaN(Date.parse(item.fecha)) || !/^v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$/.test(item.version || '') || !/^[a-f0-9]{40}$/.test(item.commit || '') || !/^sha256:[a-f0-9]{64}$/.test(item.digest || '') || !/^[a-f0-9-]{36}$/.test(item.comandoSsm || '')) {
      return null;
    }

    return { fecha: item.fecha, version: item.version, commit: item.commit, digest: item.digest, comandoSsm: item.comandoSsm };
  },
  async consultarRespaldo() {
    return consultarProximoRespaldo(backup, planRespaldo);
  },
  async consultarSalud(url) {
    return (await consultarHttps(url)).informe;
  },
  async consultarTemporizador(url) {
    const direccion = new URL(url);
    direccion.pathname = '/api/temporizador';
    const { informe, cabeceras } = await consultarHttps(direccion);
    const solicitudActiva = cabeceras?.get('x-trazalab-request-active');
    const drenando = cabeceras?.get('x-trazalab-draining');

    if (informe.respuesta?.estado !== 'disponible' || cabeceras?.get('x-trazalab-clock-valid') !== 'true' || !['true', 'false'].includes(solicitudActiva) || !['true', 'false'].includes(drenando)) {
      return null;
    }

    const inactividadNanos = convertirEnteroNoNegativo(cabeceras.get('x-trazalab-idle-nanos'));
    const umbralSegundos = convertirEnteroNoNegativo(cabeceras.get('x-trazalab-timeout-seconds'));

    if (inactividadNanos === null || umbralSegundos !== 1800) {
      return null;
    }

    return {
      segundosRestantes: Math.max(0, Math.ceil(umbralSegundos - inactividadNanos / 1000000000)),
      segundosInactivo: Math.floor(inactividadNanos / 1000000000),
      inactividadNanos,
      solicitudActiva: solicitudActiva === 'true',
      drenando: drenando === 'true',
      umbralSegundos
    };
  },
  coordinador,
  historial,
  registros
});
