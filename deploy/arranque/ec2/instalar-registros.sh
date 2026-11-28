#!/usr/bin/env bash
set -euo pipefail
umask 077

[[ $(id -u) -eq 0 ]]

origen=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
base=/opt/aws/amazon-cloudwatch-agent
control="$base/bin/amazon-cloudwatch-agent-ctl"
configuracion="$base/etc/cloudwatch-trazalab-panel.json"
unidad=amazon-cloudwatch-agent.service
ajustes="/etc/systemd/system/$unidad.d"

if [[ ! -x "$control" ]]; then
  dnf -y install amazon-cloudwatch-agent
fi

if ! grep -q '"journald"' "$base/doc/amazon-cloudwatch-agent-schema.json"; then
  echo 'Se requiere CloudWatch Agent 1.300070.0 o posterior para recopilar el journal.' >&2
  exit 1
fi

install -m 0600 -o root -g root "$origen/cloudwatch-trazalab-panel.json" "$configuracion"
install -d -m 0755 -o root -g root "$ajustes"
cat > "$ajustes/trazalab-panel.conf" <<'EOF'
[Unit]
# El publicador sigue activo mientras K3s y los servicios de TrazaLab están cerrando.
Before=k3s.service trazalab-recuperar-arranque.service trazalab-apagado.service
EOF
chmod 0644 "$ajustes/trazalab-panel.conf"
systemctl daemon-reload
"$control" -a append-config -m ec2 -c "file:$configuracion" -s
systemctl enable "$unidad"
systemctl is-active --quiet "$unidad"
