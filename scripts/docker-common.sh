#!/usr/bin/env bash
set -euo pipefail

project_root=$(CDPATH= cd -- "${BASH_SOURCE[0]%/*}/.." && pwd -P)
cd "$project_root"

die() { printf '%s\n' "$*" >&2; exit 1; }

initialize_docker() {
    command -v docker >/dev/null 2>&1 || die 'Install Docker Desktop or Docker Engine first.'
    docker info >/dev/null 2>&1 || die 'Docker is not running. Start Docker Desktop or Docker Engine.'
    docker compose version >/dev/null 2>&1 || die 'Install the Docker Compose plugin.'
    docker image inspect postgres:18 >/dev/null 2>&1 || docker pull postgres:18

    # Docker supplies hashing and randomness; no host Java, Node, database or crypto tool is needed.
    local digest
    digest=$(printf '%s' "$project_root" | docker run --rm -i --entrypoint sha256sum postgres:18)
    export UNSWSOC_WORKSPACE_ID="${digest:0:12}"
    if [[ ! -f .env ]]; then
        local password line
        umask 077
        password=$(random_secret)
        while IFS= read -r line || [[ -n "$line" ]]; do
            line=${line%$'\r'}
            case "$line" in
                POSTGRES_PASSWORD=*) printf 'POSTGRES_PASSWORD=%s\n' "$password" ;;
                REDIS_PASSWORD=*) printf 'REDIS_PASSWORD=%s\n' "$(random_secret)" ;;
                *) printf '%s\n' "$line" ;;
            esac
        done < .env.example > .env
        printf '%s\n' 'Created private .env with generated development passwords.'
    fi
    # Older checkouts may already have a .env without Redis configuration.
    local has_redis=false line
    while IFS= read -r line || [[ -n "$line" ]]; do
        if [[ "${line%$'\r'}" == REDIS_PASSWORD=* ]]; then has_redis=true; fi
    done < .env
    if [[ "$has_redis" == false ]]; then
        printf '\nREDIS_PASSWORD=%s\n' "$(random_secret)" >> .env
        printf '%s\n' 'Added a generated Redis password to existing .env.'
    fi
}

random_secret() {
    docker run --rm --entrypoint sh postgres:18 -c 'od -vAn -N32 -tx1 /dev/urandom | tr -d " \n"'
}

configure_mode() {
    export UNSWSOC_MODE=$1
    project_name="unswsoc-${UNSWSOC_MODE}-${UNSWSOC_WORKSPACE_ID}"
    compose=(docker compose --project-directory "$project_root" --project-name "$project_name"
        --env-file "$project_root/.env.example" --env-file "$project_root/.env" --file "$project_root/compose.yaml")
    if [[ "$UNSWSOC_MODE" == mock ]]; then
        compose+=(--file "$project_root/compose.mock.yaml")
    fi
    # Compose reads mode-specific defaults from the template, then the private .env.
    # Resolve only ports, never print the expanded configuration containing secrets.
    local line key value
    for env_file in .env.example .env; do
        while IFS= read -r line || [[ -n "$line" ]]; do
            line=${line%$'\r'}
            key=${line%%=*}
            value=${line#*=}
            case "$key" in
                MOCK_FRONTEND_PORT|MOCK_BACKEND_PORT|MOCK_POSTGRES_PORT|PERSISTENT_FRONTEND_PORT|PERSISTENT_BACKEND_PORT|PERSISTENT_POSTGRES_PORT)
                    [[ "$value" =~ ^[0-9]+$ ]] || die "Invalid port in $key."
                    export "$key=$value" ;;
            esac
        done < "$env_file"
    done
    if [[ "$UNSWSOC_MODE" == mock ]]; then
        export UNSWSOC_FRONTEND_PORT=${MOCK_FRONTEND_PORT:-5173}
        export UNSWSOC_BACKEND_PORT=${MOCK_BACKEND_PORT:-8080}
        export UNSWSOC_DATABASE_PORT=${MOCK_POSTGRES_PORT:-5433}
    else
        export UNSWSOC_FRONTEND_PORT=${PERSISTENT_FRONTEND_PORT:-5174}
        export UNSWSOC_BACKEND_PORT=${PERSISTENT_BACKEND_PORT:-8082}
        export UNSWSOC_DATABASE_PORT=${PERSISTENT_POSTGRES_PORT:-5434}
    fi
    "${compose[@]}" config --quiet
}

assert_container_owner() {
    local id=$1 owner mode project
    owner=$(docker inspect --format '{{ index .Config.Labels "org.unswsoc.workspace" }}' "$id")
    mode=$(docker inspect --format '{{ index .Config.Labels "org.unswsoc.mode" }}' "$id")
    project=$(docker inspect --format '{{ index .Config.Labels "com.docker.compose.project" }}' "$id")
    [[ "$owner" == "$UNSWSOC_WORKSPACE_ID" && "$mode" == "$UNSWSOC_MODE" && "$project" == "$project_name" ]] ||
        die "Refusing to modify container $id: ownership labels do not match this workspace and mode."
}

assert_project_owner() {
    local ids id
    ids=$(docker ps --all --quiet --filter "label=com.docker.compose.project=$project_name")
    while IFS= read -r id; do
        [[ -z "$id" ]] || assert_container_owner "$id"
    done <<< "$ids"
}

reset_mock_volumes() {
    [[ "$UNSWSOC_MODE" == mock && "$project_name" == "unswsoc-mock-$UNSWSOC_WORKSPACE_ID" ]] ||
        die 'Reset is restricted to this workspace mock project.'
    assert_project_owner
    local key volume owner mode project logical mounts id
    local volumes=()
    for key in postgres_data redis_data; do
        volume="${project_name}_${key}"
        if docker volume inspect "$volume" >/dev/null 2>&1; then
            owner=$(docker volume inspect --format '{{ index .Labels "org.unswsoc.workspace" }}' "$volume")
            mode=$(docker volume inspect --format '{{ index .Labels "org.unswsoc.mode" }}' "$volume")
            project=$(docker volume inspect --format '{{ index .Labels "com.docker.compose.project" }}' "$volume")
            logical=$(docker volume inspect --format '{{ index .Labels "com.docker.compose.volume" }}' "$volume")
            [[ "$owner" == "$UNSWSOC_WORKSPACE_ID" && "$mode" == mock && "$project" == "$project_name" && "$logical" == "$key" ]] ||
                die "Refusing to remove volume $volume: ownership labels do not match."
            mounts=$(docker ps --all --quiet --filter "volume=$volume")
            while IFS= read -r id; do
                [[ -z "$id" ]] || assert_container_owner "$id"
            done <<< "$mounts"
            volumes+=("$volume")
        fi
    done
    printf 'Resetting only mock PostgreSQL and Redis in %s.\n' "$project_name"
    "${compose[@]}" down --remove-orphans
    if (( ${#volumes[@]} )); then docker volume rm "${volumes[@]}"; fi
}

start_stack() {
    assert_project_owner
    printf 'Building and starting %s. First build can take several minutes.\n' "$project_name"
    if ! "${compose[@]}" up --detach --build --wait --wait-timeout 240; then
        "${compose[@]}" ps --all
        "${compose[@]}" logs --tail 80 backend frontend
        die 'Startup failed; no ready result was reported.'
    fi
    printf '\nReady: %s\n' "$project_name"
    printf 'Portal: http://localhost:%s\n' "$UNSWSOC_FRONTEND_PORT"
    printf 'Backend: http://localhost:%s\n' "$UNSWSOC_BACKEND_PORT"
    printf 'Swagger UI: http://localhost:%s/swagger-ui/index.html\n' "$UNSWSOC_BACKEND_PORT"
    printf 'PostgreSQL: localhost:%s (Redis is private)\n' "$UNSWSOC_DATABASE_PORT"
    printf 'Container status and logs: Docker Desktop, project %s\n' "$project_name"
    "${compose[@]}" ps
}
