param([string]$Mode)
[Console]::Error.WriteLine('This legacy launcher is no longer supported. Use Bash: bash scripts/docker-mock.sh or bash scripts/docker-persistent.sh. Backend verification: bash scripts/docker-tests.sh.')
exit 1
