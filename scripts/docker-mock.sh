#!/usr/bin/env bash
set -euo pipefail
source "${BASH_SOURCE[0]%/*}/docker-common.sh"
initialize_docker
configure_mode mock
reset_mock_volumes
start_stack
