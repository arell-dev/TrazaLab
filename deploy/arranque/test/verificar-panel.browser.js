async (page) => {
  await page.unrouteAll({ behavior: 'wait' });
  await page.setViewportSize({ width: 1280, height: 900 });
  const assert = (condicion, mensaje) => {

    if (!condicion) {
      throw new Error(mensaje);
    }

  };

  let sesionVencida = false;
  let estadoServidor = 'estado-desconocido';
  let autorizado = true;
  let fallaRegistros = false;
  let proximoRespaldo = new Date(Date.now() + 3600000).toISOString();
  let diaConsultado;
  let temporizador = {
    umbralSegundos: 1800,
    segundosRestantes: 1751,
    inactividadNanos: 49000000000,
    solicitudActiva: false,
    drenando: false
  };
  const fecha = new Date().toISOString();
  const fechaAnterior = new Date(Date.now() - 86400000).toISOString();
  const commit = 'a'.repeat(40);

  await page.route('https://panel.test/**', async (ruta) => {
    const url = new URL(ruta.request().url());

    if (url.pathname === '/config.json') {
      await ruta.fulfill({ json: {
        userPoolId: 'us-east-2_Prueba',
        clientId: 'prueba',
        apiUrl: 'https://prueba.execute-api.us-east-2.amazonaws.com/',
        aplicacionUrl: 'https://prueba.cloudfront.net/usuarios/login',
        cognitoUrl: 'https://prueba.auth.us-east-2.amazoncognito.com/'
      } });

      return;
    }

    if (url.pathname.includes('/oidc-client-ts.js')) {
      const codigo = `
        export class InMemoryWebStorage {}
        export class WebStorageStateStore { constructor() {} }
        export class UserManager {
          constructor() {}
          async signinRedirectCallback() { return { expired: ${sesionVencida}, access_token: 'token-sintetico' }; }
          async removeUser() {}
          async signinRedirect() {}
        }
      `;

      await ruta.fulfill({ status: 200, contentType: 'application/javascript', body: codigo });
      return;

    }
    const respuesta = await ruta.fetch({ url: `http://127.0.0.1:5178${url.pathname}${url.search}` });
    await ruta.fulfill({ response: respuesta });
  });

  await page.route('https://prueba.execute-api.us-east-2.amazonaws.com/**', async (ruta) => {
    const url = new URL(ruta.request().url());
    if (!autorizado) {
      await ruta.fulfill({ status: 403, json: { estado: 'no autorizado' } });
      return;
    }
    if (url.pathname === '/temporizador') {
      await ruta.fulfill({ json: { estado: 'disponible', temporizador } });
      return;
    }
    if (url.pathname === '/historial') {
      await ruta.fulfill({ json: {
        eventos: [{ fecha: fechaAnterior, mensaje: 'Evento anterior conservado.' }],
        despliegue: { version: 'v0.0.12', fecha, commit, digest: `sha256:${'b'.repeat(64)}` },
        respaldo: { proximaEjecucion: proximoRespaldo }
      } });
      return;
    }
    if (url.pathname === '/registros') {
      diaConsultado = url.searchParams.get('dia');
      const anterior = url.searchParams.has('cursor');
      const nuevo = { id: 'primero', fecha, origen: 'Spring Boot', mensaje: 'TrazaLab inició. <img src=x onerror=alert(1)>' };
      const viejo = { id: 'segundo', fecha: fechaAnterior, origen: 'SSM stderr', mensaje: 'Salida anterior.' };
      if (fallaRegistros) {
        await ruta.fulfill({ status: 503 });
      } else {
        await ruta.fulfill({ json: { registros: anterior ? [nuevo, viejo] : [nuevo], cursor: anterior ? null : 'siguiente' } });
      }
      return;
    }
    const detalles = estadoServidor === 'disponible' ? {
      instancia: 'running',
      consulta: { ruta: '/api/health', codigoHttp: 200, duracionMs: 111, respuesta: { estado: 'disponible' }, motivo: null }
    } : estadoServidor === 'detenida' ? { instancia: 'stopped' } : {};
    await ruta.fulfill({ json: { estado: estadoServidor, ...detalles } });
  });

  sesionVencida = true;
  await page.goto('https://panel.test/?code=simulado');
  await page.getByText('La sesión venció. Inicia sesión nuevamente.').waitFor();
  assert(await page.locator('#ingresar').isVisible(), 'Debe permitir iniciar sesión nuevamente.');
  assert(await page.locator('#salir').isVisible(), 'Debe ofrecer cerrar la sesión alojada.');
  assert(await page.locator('#verificar').isHidden(), 'No debe ofrecer consultas con sesión vencida.');

  sesionVencida = false;
  for (estadoServidor of ['estado-desconocido', '__proto__']) {
    await page.goto('https://panel.test/?code=simulado');
    await page.getByText('No se pudo confirmar el estado del servidor. Inténtalo de nuevo.').waitFor();
    assert(await page.locator('#indicador').textContent() === 'Atención', 'El estado desconocido debe indicar atención.');
    assert(await page.locator('#abrir').isHidden(), 'No debe presentar la aplicación como disponible.');
    assert(await page.locator('#encender').isHidden(), 'No debe permitir encender desde un estado desconocido.');
  }
  estadoServidor = 'detenida';
  await page.goto('https://panel.test/?code=simulado');
  await page.getByText('EC2 stopped').waitFor();
  await page.getByText('Próximo respaldo del volumen').waitFor();
  assert(await page.locator('#respaldo').getByText('Faltan', { exact: false }).isVisible(), 'Se muestra la cuenta con EC2 detenida.');
  assert(await page.locator('#respaldo').getByText('no confirma', { exact: false }).isVisible(), 'La programación no se presenta como copia exitosa.');
  proximoRespaldo = '<img src=x onerror=alert(1)>';
  await page.getByRole('button', { name: 'Actualizar estado' }).click();
  await page.locator('#respaldo').getByText('Programación no disponible en AWS.').waitFor();
  assert(await page.locator('#respaldo img').count() === 0, 'Una fecha inválida no se interpreta como HTML.');
  proximoRespaldo = new Date(Date.now() + 3600000).toISOString();
  await page.getByRole('button', { name: 'Actualizar estado' }).click();
  await page.locator('#respaldo').getByText('Faltan', { exact: false }).waitFor();
  assert(await page.locator('#cuenta-regresiva-pendiente').isVisible(), 'Detenida: contador visible sin una lectura inventada.');
  await page.getByText('TrazaLab inició.', { exact: false }).waitFor();
  assert(await page.locator('.terminal img').count() === 0, 'Los mensajes con HTML deben verse como texto.');
  assert(await page.locator('#fecha-registros').inputValue() === diaConsultado, 'La fecha visible coincide con la petición de registros.');
  await page.getByRole('button', { name: 'Cargar anteriores' }).click();
  await page.getByText('Salida anterior.').waitFor();
  assert(await page.locator('#eventos li').count() === 2, 'Una página anterior no duplica registros.');
  await page.getByRole('button', { name: 'Actualizar estado' }).click();
  assert(await page.getByText('Salida anterior.').isVisible(), 'Actualizar el estado conserva la página que se está leyendo.');
  fallaRegistros = true;
  await page.getByRole('button', { name: 'Volver a los recientes' }).click();
  await page.getByText('No se pudieron actualizar los registros de este día.').waitFor();
  assert(await page.getByText('Salida anterior.').isVisible(), 'Un fallo conserva los registros ya cargados.');
  fallaRegistros = false;

  estadoServidor = 'disponible';
  await page.getByRole('button', { name: 'Actualizar estado' }).click();
  await page.locator('#cuenta-regresiva').waitFor({ state: 'visible' });
  assert((await page.locator('#cuenta-regresiva').textContent()).startsWith('29:'), 'El contador utiliza la lectura del backend.');
  await page.getByText('Última consulta HTTPS').click();
  await page.getByText('111 ms').waitFor();
  assert(await page.getByRole('link', { name: 'v0.0.12' }).getAttribute('href') === 'https://github.com/arell-dev/TrazaLab/releases/tag/v0.0.12', 'La versión enlaza a la Release.');
  assert(await page.getByRole('link', { name: commit }).getAttribute('href') === `https://github.com/arell-dev/TrazaLab/commit/${commit}`, 'El commit enlaza a GitHub.');
  temporizador = { ...temporizador, segundosRestantes: 1800, inactividadNanos: 0 };
  await page.getByRole('button', { name: 'Actualizar estado' }).click();
  await page.getByText('TrazaLab reinició el contador de inactividad.').waitFor();

  await page.setViewportSize({ width: 360, height: 780 });
  const medidas = await page.evaluate(() => ({
    ancho: document.documentElement.clientWidth,
    contenido: document.documentElement.scrollWidth
  }));
  assert(medidas.ancho === medidas.contenido, 'La consola no desborda horizontalmente en móvil.');
  await page.getByRole('button', { name: 'Historial', exact: true }).click();
  await page.locator('#fecha-registros').waitFor({ state: 'visible' });
  await page.locator('#dias button').first().click();
  await page.getByText('Historial anterior', { exact: true }).click();
  await page.getByText('Evento anterior conservado.').waitFor();

  autorizado = false;
  await page.getByRole('button', { name: 'Actualizar estado' }).click();
  await page.getByText('No se pudo autorizar el acceso.', { exact: false }).waitFor();
  assert(await page.locator('#panel-registros').isHidden(), 'Una sesión rechazada no conserva el panel de registros.');
  return 'Correcto: autorización, contador, consulta, paginación, historial móvil y enlaces con Cognito y API simulados.';
}
