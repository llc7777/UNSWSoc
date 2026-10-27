#!/usr/bin/env bash
set -euo pipefail
source "${BASH_SOURCE[0]%/*}/docker-common.sh"
initialize_docker
configure_mode persistent
# Persistent startup never removes containers' data volumes and never enables the seeder.
start_stack
