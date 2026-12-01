import { GetBackupPlanCommand } from '@aws-sdk/client-backup';

export async function consultarProximoRespaldo(cliente, planId, ahora = Date.now()) {
  if (!planId) {
    return null;
  }

  const plan = await cliente.send(new GetBackupPlanCommand({ BackupPlanId: planId, MaxScheduledRunsPreview: 10 }));
  if (plan.DeletionDate) {
    return null;
  }

  const reglas = (plan.BackupPlan?.Rules || []).filter(regla => regla.RuleName === 'respaldo-diario-ebs');
  if (reglas.length !== 1 || !reglas[0].RuleId) {
    return null;
  }

  const fechas = (plan.ScheduledRunsPreview || [])
    .filter(ejecucion => ejecucion.RuleId === reglas[0].RuleId)
    .map(ejecucion => new Date(ejecucion.ExecutionTime).getTime())
    .filter(fecha => Number.isFinite(fecha) && fecha > ahora)
    .sort((primera, segunda) => primera - segunda);

  return fechas.length ? { proximaEjecucion: new Date(fechas[0]).toISOString() } : null;
}
