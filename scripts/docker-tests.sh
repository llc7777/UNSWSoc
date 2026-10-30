#!/usr/bin/env bash
set -euo pipefail
source "${BASH_SOURCE[0]%/*}/docker-common.sh"
initialize_docker

# No published ports or connection to either application database.
project_name="unswsoc-check-${UNSWSOC_WORKSPACE_ID}-${RANDOM}-$$"
compose=(docker compose --project-directory "$project_root" --project-name "$project_name"
    --env-file "$project_root/.env.example" --env-file "$project_root/.env" --file "$project_root/compose.test.yaml")
cleanup() {
    local container_id directory
    container_id=$("${compose[@]}" ps --all --quiet backend 2>/dev/null || true)
    if [[ -n "$container_id" ]] && mkdir -p backend/build; then
        for directory in test-results reports; do
            # Relative host paths also work with Git Bash's Docker path conversion disabled.
            if MSYS_NO_PATHCONV=1 docker cp "$container_id:/app/build/$directory" backend/build/ 2>/dev/null; then
                printf 'Saved backend/build/%s\n' "$directory"
            fi
        done
    fi
    if ! "${compose[@]}" down --volumes --remove-orphans; then
        printf '%s\n' 'Test cleanup failed; inspect the temporary Compose project in Docker Desktop.' >&2
        if (( test_status == 0 )); then test_status=1; fi
    fi
}
# Exit after the function returns; exiting inside an EXIT-trap function breaks some Git Bash builds.
trap 'test_status=$?; trap - EXIT; set +e; cleanup; exit "$test_status"' EXIT
"${compose[@]}" up --build --abort-on-container-exit --exit-code-from backend --attach backend
