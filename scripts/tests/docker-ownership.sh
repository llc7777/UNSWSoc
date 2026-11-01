#!/usr/bin/env bash
set -euo pipefail
source "${BASH_SOURCE[0]%/*}/../docker-common.sh"

export UNSWSOC_WORKSPACE_ID=ownership-test
export UNSWSOC_MODE=mock
project_name="unswsoc-mock-$UNSWSOC_WORKSPACE_ID"
compose=(fake_compose)
command_log=$(mktemp)
trap 'rm -f "$command_log"' EXIT

fake_compose() { printf 'compose %s\n' "$*" >> "$command_log"; }

# No Docker daemon is used: these fixtures exercise the destructive boundary.
docker() {
    if [[ "$1" == ps ]]; then
        if [[ "${*: -1}" == volume=* ]]; then
            [[ "$scenario" != mounted_elsewhere ]] || printf 'foreign\n'
        elif [[ "$scenario" == foreign_container ]]; then
            printf 'foreign\n'
        fi
    elif [[ "$1" == inspect ]]; then
        case "$3" in
            *org.unswsoc.workspace*) printf 'another-workspace\n' ;;
            *org.unswsoc.mode*) printf 'persistent\n' ;;
            *com.docker.compose.project*) printf 'another-project\n' ;;
        esac
    elif [[ "$1" == volume && "$2" == inspect ]]; then
        if [[ "${3:-}" != --format ]]; then return 0; fi
        case "$4" in
            *org.unswsoc.workspace*)
                if [[ "$scenario" == foreign_volume ]]; then printf 'another-workspace\n';
                else printf '%s\n' "$UNSWSOC_WORKSPACE_ID"; fi ;;
            *org.unswsoc.mode*) printf 'mock\n' ;;
            *com.docker.compose.project*) printf '%s\n' "$project_name" ;;
            *com.docker.compose.volume*) printf '%s\n' "${5##${project_name}_}" ;;
        esac
    elif [[ "$1" == volume && "$2" == rm ]]; then
        printf 'remove %s\n' "${*:3}" >> "$command_log"
    else
        printf 'Unexpected Docker call\n' >&2
        return 1
    fi
}

for scenario in foreign_container foreign_volume mounted_elsewhere; do
    : > "$command_log"
    if (reset_mock_volumes) >/dev/null 2>&1; then
        printf 'FAIL: accepted %s\n' "$scenario" >&2
        exit 1
    fi
    [[ ! -s "$command_log" ]] || die "FAIL: a destructive command ran for $scenario."
done

scenario=owned
: > "$command_log"
reset_mock_volumes >/dev/null
expected=$(printf 'compose down --remove-orphans\nremove %s_postgres_data %s_redis_data' "$project_name" "$project_name")
[[ "$(< "$command_log")" == "$expected" ]] || die 'FAIL: reset was not restricted to the two owned mock volumes.'

UNSWSOC_MODE=persistent
: > "$command_log"
if (reset_mock_volumes) >/dev/null 2>&1; then die 'FAIL: persistent mode accepted a reset.'; fi
[[ ! -s "$command_log" ]] || die 'FAIL: persistent reset ran a Docker command.'
printf '%s\n' 'PASS: foreign containers, foreign volumes, foreign mounts, exact mock volume scope and persistent reset refusal.'
