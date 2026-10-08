$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectRoot

if (-not (Test-Path -LiteralPath '.env')) {
    Copy-Item -LiteralPath '.env.example' -Destination '.env'
    Write-Host 'Created .env from .env.example. You can edit it before the next start.'
}

if (Test-Path -LiteralPath 'frontend/package.json') {
    docker compose --profile frontend up --build
} else {
    Write-Host 'Frontend is not implemented yet. Starting PostgreSQL and the backend.'
    docker compose up --build
}

exit $LASTEXITCODE

