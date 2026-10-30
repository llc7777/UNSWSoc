# UNSWSoc frontend

Next.js (App Router) with TypeScript, Tailwind CSS, ESLint, Prettier and Vitest.

> **Important: please read before building UI**
>
> - Read [Shared components](#shared-components) and [Pending components](#pending-components) first.
>   Some components are left for specific stories to build.
> - Footer links and social links are placeholders (`#`). Those pages aren't part of any story yet,
>   so we need to discuss whether to build them for Sprint 1.
> - Header and Footer are desktop-only for now. Mobile layouts can be added later if we need them.
> - Header nav routes (`/dashboard`, `/societies`, `/my-society`, `/admin`) are placeholders in
>   `navByRole` in `src/components/shared/Header.tsx`. If your page uses a different route,
>   update it there. story 4 decides the final routes.
>   TypeScript types for every backend DTO go in `src/lib/types.ts`. When you add or change a DTO, update its type here in the same MR.

## Run it

Use the two Docker startup commands in the [root README](../README.md). They build
and start the frontend, backend, PostgreSQL and Redis together. The mock portal is
at http://localhost:5173 and the persistent portal is at http://localhost:5174.
Host-only startup is no longer a supported full-stack workflow. The npm tasks below
remain available for frontend tooling and CI.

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

- `src/app/`: pages and layouts, one folder per route
- `src/components/`: react components
  - `shared/`: shared UI components from the Figma Components page (see below)
  - create one folder per feature for components only that feature uses, e.g. `societies/`. Currently there are no feature folders but add them as you go.
- `src/lib/`: helpers and the API client
- `src/styles/`: `theme.css`, with the colours, text styles, radius and shadows from Figma
- `public/`: images served from the site root, currently has the UNSW logo used in header icons `/unsw-logo.png`
- `__tests__/`: tests, named `*.test.ts` or `*.test.tsx`
- `src/lib/types.ts`: TypeScript types for every backend DTO. When you add or change a DTO, update its type here in the same MR.

## Shared Components

Use these instead of styling your own, so every page matches the Figma design.
Open http://localhost:3000/ui to see how every component and variant looks.

Below is a table of shared components that are ready to use. To be updated once the pending components are made.

| Component                                                  | Use for                                                                                                        |
| ---------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------- |
| `Header`                                                   | yellow top bar; `role` sets the nav tabs, the current tab comes from the URL, `menu` replaces the avatar       |
| `Footer`                                                   | bottom bar                                                                                                     |
| `PageHeading`                                              | page title, subtitle and optional back link                                                                    |
| `Button`                                                   | actions and links; primary, secondary, outline, destructive; default or large                                  |
| `StatusBadge`                                              | status pills (pending, approved, rejected, …)                                                                  |
| `StatusIcon`                                               | success, error, warning, info and loading icons                                                                |
| `AlertBanner`                                              | inline success, error, warning, info and test-mode messages                                                    |
| `ProfileMenu`                                              | avatar menu for `Header`'s `menu`: name, role badge, session length and Sign out                               |
| `TextTile`                                                 | generic content card with optional title and subtitle                                                          |
| `SocietyCard`                                              | a society in a list, with the viewer's membership badge                                                        |
| `Table`                                                    | lists of records with column headers                                                                           |
| `DetailRow`                                                | one label/value pair (claims, details, roles)                                                                  |
| `FilterChip`                                               | category filters                                                                                               |
| `PageTab`                                                  | tabs inside a page, with optional count                                                                        |
| `RadioOption`                                              | single-choice options                                                                                          |
| `Dialog`                                                   | confirm and reject-with-reason modals; pass a `trigger`, wrap Cancel in `DialogClose`                          |
| `TextField`, `TextAreaField`, `SelectField`, `SearchField` | form inputs with label, helper text and `error` (from `InputField.tsx`)                                        |
| `Toast`                                                    | short dark message top right after an action (e.g. "Alex N. approved"); disappears by itself, pass `onDismiss` |

## Not shared components

Build these from the pieces above. For spacing values, a doc will be shared with the team that translates figma spacing to tailwind spacing.

- Status panel: `StatusIcon` + title + message + `Button size="large"` in a grey box
- Empty state: smaller `StatusIcon` + title + message + `Button`

## Pending Components

These components shall be built by whoever is responsible for the stories that use them.

- Credential request panel required for H18CBANANA-3, 4, 5, 6. [Nathan, Alfonso, Dylan]

### Testing

- No dedicated component tests in this MR. Components are covered indirectly by the page tests each story adds.
- Possible follow-up: component tests for Button, StatusBadge, Header, Table, Dialog and InputField.

## Mobile width

The shared components and the pages on dev work down to 375px wide with no sideways page scroll: the header drops its tabs to a second row, the footer stacks, tables scroll inside their own box and dialog buttons stack. Page containers use `px-4 sm:px-8` (or `md:px-16` for wide pages) so the gutters shrink on phones. Check a new page by narrowing the browser before opening the MR.

## Styling rules

- Use the theme classes from `theme.css` (`bg-unsw-yellow`, `text-headline`, `rounded-md`), not hex codes or pixel sizes.
- Combine classes with `cn()` from `@/lib/cn` so a `className` prop can override defaults.
- A value several components share (colour, shadow, border width) goes in `theme.css` first.
  If its class starts like a Tailwind one (`shadow-`, `border-`, `text-`), also add it to `cn.ts`.
- Nav routes per role are in `navByRole` in `Header.tsx`.
