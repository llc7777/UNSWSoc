#!/bin/sh
set -eu

project_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$project_root"

if [ ! -f .env ]; then
    cp .env.example .env
    printf '%s\n' 'Created .env from .env.example. You can edit it before the next start.'
fi

if [ -f frontend/package.json ]; then
    exec docker compose --profile frontend up --build
else
    printf '%s\n' 'Frontend is not implemented yet. Starting PostgreSQL and the backend.'
    exec docker compose up --build
fi

