import test from 'node:test';
import assert from 'node:assert/strict';
import { consultarProximoRespaldo } from '../lambda/respaldo.js';

test('consulta AWS y selecciona la próxima ejecución de la regla configurada', async () => {
  let solicitud;
  const cliente = { send: async comando => {
    solicitud = comando.input;
    return {
      BackupPlan: { Rules: [{ RuleName: 'respaldo-diario-ebs', RuleId: 'regla' }] },
      ScheduledRunsPreview: [
        { RuleId: 'otra', ExecutionTime: new Date('2026-12-01T07:00:00Z') },
        { RuleId: 'regla', ExecutionTime: new Date('2026-12-02T07:00:00Z') },
        { RuleId: 'regla', ExecutionTime: new Date('2026-12-01T08:00:00Z') }
      ]
    };
  } };
  const resultado = await consultarProximoRespaldo(cliente, 'plan', Date.parse('2026-12-01T06:00:00Z'));
  assert.deepEqual(solicitud, { BackupPlanId: 'plan', MaxScheduledRunsPreview: 10 });
  assert.deepEqual(resultado, { proximaEjecucion: '2026-12-01T08:00:00.000Z' });
});

test('no inventa una fecha si el plan falta, está eliminado o no tiene una ejecución válida', async () => {
  const cliente = { send: async () => ({ DeletionDate: new Date(), BackupPlan: { Rules: [] } }) };
  assert.equal(await consultarProximoRespaldo(cliente, ''), null);
  assert.equal(await consultarProximoRespaldo(cliente, 'plan'), null);
  assert.equal(await consultarProximoRespaldo({ send: async () => ({ BackupPlan: { Rules: [{ RuleName: 'respaldo-diario-ebs', RuleId: 'regla' }] }, ScheduledRunsPreview: [] }) }, 'plan'), null);
});
