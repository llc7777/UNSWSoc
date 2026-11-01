#!/usr/bin/env bash
set -euo pipefail
project_root=$(CDPATH= cd -- "${BASH_SOURCE[0]%/*}/../.." && pwd -P)
cd "$project_root"
fixture=$(mktemp -d)
cleanup_fixture() {
    rm -f "$fixture/docker" "$fixture/workspace/.env" "$fixture/workspace/.env.example" \
        "$fixture/workspace/scripts/docker-tests.sh" "$fixture/workspace/scripts/docker-common.sh"
    rmdir "$fixture/workspace/backend/build" "$fixture/workspace/backend" \
        "$fixture/workspace/scripts" "$fixture/workspace" "$fixture" 2>/dev/null || true
}
trap cleanup_fixture EXIT
mkdir -p "$fixture/workspace/scripts"
cp scripts/docker-tests.sh scripts/docker-common.sh "$fixture/workspace/scripts/"
printf 'POSTGRES_DB=fixture\nPOSTGRES_USER=fixture\nPOSTGRES_PASSWORD=fixture\nREDIS_PASSWORD=fixture\n' > "$fixture/workspace/.env"
cp "$fixture/workspace/.env" "$fixture/workspace/.env.example"

# An executable fixture verifies the complete launcher without a Docker daemon.
cat > "$fixture/docker" <<'DOCKER'
#!/usr/bin/env bash
case "$1" in
    info|image) exit 0 ;;
    run) printf '%s\n' '0123456789abcdef0123456789abcdef  -'; exit 0 ;;
    cp) exit "${FAKE_COPY_STATUS:-0}" ;;
    compose)
        for argument in "$@"; do
            case "$argument" in
                version) exit 0 ;;
                up) exit "${FAKE_TEST_STATUS:-0}" ;;
                ps) printf '%s\n' fixture-test-backend; exit 0 ;;
                down) exit "${FAKE_CLEANUP_STATUS:-0}" ;;
            esac
        done ;;
esac
exit 99
DOCKER
chmod +x "$fixture/docker"

assert_status() {
    local expected=$1 test_status=$2 copy_status=$3 cleanup_status=$4 actual output
    if output=$(cd "$fixture/workspace" && PATH="$fixture:$PATH" FAKE_TEST_STATUS="$test_status" \
        FAKE_COPY_STATUS="$copy_status" FAKE_CLEANUP_STATUS="$cleanup_status" bash scripts/docker-tests.sh 2>&1); then
        actual=0
    else
        actual=$?
    fi
    if [[ "$actual" != "$expected" || "$output" == *pop_var_context* ]]; then
        printf 'FAIL: expected %s, got %s\n%s\n' "$expected" "$actual" "$output" >&2
        exit 1
    fi
}

assert_status 0 0 0 0
assert_status 1 1 0 0
assert_status 42 42 1 2
assert_status 0 0 1 0
assert_status 1 0 0 2
assert_status 143 143 0 0
printf '%s\n' 'PASS: success, failed tests, failed report copying, failed cleanup and interruption exit statuses.'
