# UNSWSoc frontend

Next.js (App Router) with TypeScript, Tailwind CSS, ESLint, Prettier and Vitest.

## Run it

From the project root, `sh scripts/dev.sh` starts the frontend with the database and backend.
The frontend is then at http://localhost:5173.

To run only the frontend on your computer (Node.js 24):

```sh
cd frontend
npm ci
npm run dev
```

It opens at http://localhost:3000.

## Calling the backend

Browser code calls relative URLs starting with `/api`, for example `fetch("/api/societies")`.
Next.js forwards them to the backend with `/api` removed, so `/api/societies` reaches `GET /societies`.

The backend address comes from `API_PROXY_TARGET`. Docker Compose sets it to `http://backend:8080`.
When it isn't set, `http://localhost:8080` is used. If your backend runs on a different port,
start the frontend with `API_PROXY_TARGET=http://localhost:<port> npm run dev`.

## Scripts

| Command                  | What it does                                                             |
| ------------------------ | ------------------------------------------------------------------------ |
| `npm run dev`            | Starts the dev server and reloads on save                                |
| `npm run build`          | Production build                                                         |
| `npm run start`          | Runs the production build                                                |
| `npm run lint`           | Checks the code with ESLint                                              |
| `npm test`               | Runs the tests with Vitest. Watches for changes locally; runs once in CI |
| `npx prettier --write .` | Formats all files                                                        |

CI runs `npm ci`, `npm run lint`, `npm test` and `npm run build`, and all must pass before merging.

## Where things go

ome of these folders don't exist yet; create them when you add the first file.

- `src/app/`: pages and layouts, one folder per route
- `src/components/`: shared and feature components
- `src/lib/`: helpers and the API client
- `__tests__/`: tests, named `*.test.ts` or `*.test.tsx`
