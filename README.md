# UNSWSoc

UNSWSoc uses Spring Boot 4.1.1, Java 21, the Gradle 9.7.1 wrapper, Spring Data JPA, Spring Security, and PostgreSQL 18. The frontend directory is currently empty. The development environment starts the database and backend now, and includes an optional frontend service for future implementation.

## Project structure (should be updated later)

```text
project/
├── backend/
│   ├── src/
│   ├── config/checkstyle/checkstyle.xml
│   ├── application-local.yaml  # Personal file; ignored by Git
│   ├── .dockerignore
│   ├── Dockerfile
│   ├── build.gradle
│   └── gradlew / gradlew.bat
├── frontend/                  # Application not implemented yet
├── scripts/dev.ps1
├── scripts/dev.sh
├── compose.yaml
├── .env                       # Local file; ignored by Git
├── .env.example
├── .gitignore
├── .gitattributes
├── .gitlab-ci.yml
└── README.md
```

## Prerequisites

- Git.
- Docker Desktop with Docker Compose, running Linux containers. On Windows, enable its WSL 2 backend. Linux users can use Docker Engine with the Compose plugin.
- Internet access on the first run to download container images, Gradle, and dependencies.
- Java 21 JDK only for running Gradle or the backend directly on your PC. Set `JAVA_HOME` and configure the IDE's project SDK and Gradle JVM to Java 21.
- Node.js 24 only for running a future frontend directly on your PC. The optional Docker service provides Node.js itself.

A separate PostgreSQL installation and a global Gradle installation are not required for the Docker environment.

## Clone and start

```sh
git clone https://gitlab.cse.unsw.edu.au/coursework/comp3900/26t3/capstone-projects/3900-h18c-banana/project.git
cd project
```

Run one command from the project root:

**Windows PowerShell**

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\dev.ps1
```

**macOS / Linux / Git Bash**

```sh
sh scripts/dev.sh
```

The script creates `.env` from `.env.example` if it is missing, then builds and starts the services. An existing `.env` is preserved. PostgreSQL must pass its healthcheck before the backend starts. The Docker image builds the backend JAR with Java 21 and then runs it with Java. The first start takes longer while Gradle downloads dependencies; Docker caches build dependencies for later builds.

When `frontend/package.json` exists, the same script enables the frontend profile automatically. Until then, it starts only PostgreSQL and the backend and prints a notice. There is currently no portal UI to visit; implementing the frontend remains a separate task. The existing Spring Security defaults are preserved, so the backend may return a login page or an authorization response.

After `.env` has been created, you can also start just the database and backend directly:

```sh
docker compose up --build
```

Run detached with `docker compose up --build -d`. Inspect status with `docker compose ps`, and logs with `docker compose logs -f backend db`. After backend source or Gradle changes, rerun the start command to rebuild the image.

## Addresses and ports

| Service | Address on your PC | Address inside Compose |
| --- | --- | --- |
| Backend | http://localhost:8080 | `http://backend:8080` |
| PostgreSQL | `localhost:5433` | `db:5432` |
| Future frontend | http://localhost:5173 | `http://frontend:5173` |

Published ports bind to localhost. Docker PostgreSQL uses port 5433 on your PC to avoid a conflict with a separately installed PostgreSQL server on port 5432. Each clone uses its own Compose network and named volumes; no fixed container names or shared remote database are required. If you run multiple clones on the same PC, change their published ports and use distinct Compose project names with `docker compose -p <name>`.

## Environment configuration

To configure values before the first start, create `.env` manually:

```powershell
Copy-Item .env.example .env
```

```sh
cp .env.example .env
```

Edit `.env` with your local settings. Its example password is for disposable local development only.

| Key | Example | Purpose |
| --- | --- | --- |
| `POSTGRES_DB` | `unswsoc` | Database name |
| `POSTGRES_USER` | `postgres` | Database user |
| `POSTGRES_PASSWORD` | `unswsoc_local_dev` | Local Docker database password |
| `POSTGRES_PORT` | `5433` | PostgreSQL port published on your PC |
| `BACKEND_PORT` | `8080` | Backend port published on your PC |
| `FRONTEND_PORT` | `5173` | Future frontend port published on your PC |
| `DB_HOST` | `localhost` | Database host for host-side Gradle commands |
| `DB_PORT` | `5433` | Database port for host-side Gradle commands |

Compose reads the root `.env` and passes database settings to its services. It overrides `DB_HOST` and `DB_PORT` with `db` and `5432` for the backend container. Changing `POSTGRES_PORT` does not change the database's internal port. If using host-side Gradle against Docker, set `DB_PORT` to the same value as `POSTGRES_PORT`.

Spring also imports `.env` when launched from the project root or `backend/`, without an extra dotenv library. Use plain `KEY=value` entries without quotes, inline comments, backslashes, or dollar-sign interpolation so Java properties and Compose read the same values. For other password formats, supply Spring environment variables directly.

`.env`, `.env.*` secrets, and personal `application-local.yaml` / `.yml` files are ignored by Git; `.env.example` is intentionally tracked. Backend Docker builds also exclude personal settings. Never force-add secret files. Changing database credentials in `.env` does not update an existing PostgreSQL volume; recreate the disposable database or change its user credentials explicitly.

## Personal backend with an installed PostgreSQL server

For the workstation-specific setup, `backend/application-local.yaml` contains the requested connection to the installed PostgreSQL 18 server at `localhost:5432/unswsoc`. It is a private, untracked file, outside `src/` so Gradle does not package it into the application JAR. Spring imports it automatically when running from the project root or `backend/`, and its datasource settings override `.env` for direct backend runs. It is not included in a fresh clone or the Docker build.

Keep the installed PostgreSQL 18 service running and ensure the `unswsoc` database already exists. Spring connects when it starts; a datasource YAML file does not start an operating-system database service or create the database itself.

On Windows, start the backend directly with:

```powershell
.\backend\gradlew.bat -p backend bootRun
```

Or run `BackendApplication` in the IDE with Java 21 and the working directory set to the project root or `backend/`. No profile flag is required. If you want direct Gradle commands to use Docker PostgreSQL instead, temporarily move the private YAML outside the project and use `.env`.

## Stop services and reset the database

Press `Ctrl+C` to stop an attached development session. Remove containers and the network while keeping database data:

```sh
docker compose --profile frontend down
```

PostgreSQL 18 stores data in the named `postgres_data` volume mounted at `/var/lib/postgresql`. This is the correct mount location for PostgreSQL 18's version-specific data directory. See the [official PostgreSQL Docker guide](https://docs.docker.com/guides/postgresql/immediate-setup-and-data-persistence/).

To reset all disposable development data, including the database and dependency caches:

```sh
docker compose --profile frontend down --volumes
```

This deletes the Docker database permanently. Run the start command again to create a clean database. It does not affect your separately installed PostgreSQL server.

## Lint, tests, and build

Using Docker, from the project root after `.env` exists:

```sh
docker compose run --rm backend ./gradlew --no-daemon check build
```

This starts the PostgreSQL dependency, runs Checkstyle on main and test Java sources, executes tests, and builds the backend JAR. The integration test starts the Spring application context, verifies PostgreSQL major version 18, and executes `SELECT 1` through the configured datasource. The command returns a nonzero status if any check fails.

Using a local Java 21 JDK and a running database:

```powershell
.\backend\gradlew.bat -p backend --no-daemon check build
```

```sh
sh backend/gradlew -p backend --no-daemon check build
```

The private YAML takes precedence if present; otherwise these commands use `.env`. Run only lint with `checkstyleMain checkstyleTest`, or only tests with `test`. Reports are in `backend/build/reports/`, test XML in `backend/build/test-results/test/`, and JARs in `backend/build/libs/`.

## Future frontend connection

No frontend application is generated by this configuration. To connect one later, add an npm application under `frontend/` with a committed `package.json` and `package-lock.json`.

- Provide `dev`, `lint`, `test`, and `build` scripts.
- The `dev` script must accept `--hostname 0.0.0.0 --port 5173`, as the optional Compose service passes those arguments.
- The `test` script must run once and exit with a failure status when a test fails under `CI=true`; configure the test runner's watch settings accordingly.
- Configure the development server to proxy API requests to `API_PROXY_TARGET` (`http://backend:8080` inside Compose). Browser code should use relative API URLs; it cannot resolve Docker service names. Adjust proxy routes to match the future API.
- The development server must allow requests to the backend through that proxy. Authentication and application routes still need implementation.

The root start scripts then launch all three services with the same command. The frontend dependencies stay in a Docker volume, and source files are mounted from `frontend/`.

Future frontend checks can run locally with:

```sh
cd frontend
npm ci
npm run lint
npm test
npm run build
```

## GitLab CI and merge protection

`.gitlab-ci.yml` creates pipelines for merge request creation and source-branch updates, and for pushes to the default branch. The backend job uses Java 21 and a fresh PostgreSQL 18 service named `db`, then runs `check build`. Its database credentials are disposable CI-only values; your `.env` and personal database settings are not uploaded.

The frontend job runs only when `frontend/package.json` exists. It runs `npm ci`, lint, tests with `CI=true`, and build. Missing lockfiles or required npm scripts fail the job. Neither job allows failures. Backend test results and reports are uploaded even when checks fail.

A Maintainer or Owner must configure the GitLab project:

1. Enable a compatible Linux Docker or Kubernetes runner under **Settings > CI/CD > Runners**. It must support service containers and image/dependency downloads. A shell runner does not provide the configured container environment.
2. Open **Settings > Merge requests > Merge checks** and enable **Pipelines must succeed**.
3. Leave **Skipped pipelines are considered successful** disabled, if this option is available.
4. Protect the default branch under **Settings > Repository > Branch rules / Protected branches**, and disable direct pushes for ordinary contributors so changes go through merge requests.
5. Create a merge request and confirm its pipeline runs. A failing lint or test job must leave merging blocked.

Project settings are required for merge blocking; a YAML file alone cannot enable that policy. Menu labels can vary by the GitLab version installed at UNSW. See [merge request pipelines](https://docs.gitlab.com/ci/pipelines/merge_request_pipelines/) and [requiring a successful pipeline](https://docs.gitlab.com/user/project/merge_requests/auto_merge/#require-a-successful-pipeline-for-merge).

The pipeline validates changes only. Deployment is not configured because no deployment target has been provided.
