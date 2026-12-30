#!/bin/bash
# Runs once, when the server starts for the first time.
set -euxo pipefail

dnf install -y docker
install -d /usr/local/lib/docker/cli-plugins
curl -fsSL "https://github.com/docker/compose/releases/download/v5.8.1/docker-compose-linux-x86_64" \
  -o /usr/local/lib/docker/cli-plugins/docker-compose
chmod +x /usr/local/lib/docker/cli-plugins/docker-compose
systemctl enable --now docker
install -d /opt/delivery-platform/docker
