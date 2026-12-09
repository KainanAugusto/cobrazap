> 🇧🇷 [Leia em português](README.pt-BR.md)

# CobraZap

Recurring-billing automation for businesses that collect periodic payments: it generates charges, issues Pix payment codes and sends WhatsApp reminders that stop as soon as the payment lands.

**Case study:** https://kainan.site/projects/cobrazap

![CobraZap charges list with fictional demo data](docs/screenshot.webp)

## What it does

CobraZap is a standalone, self-service billing system for businesses that charge recurring fees and collect them by hand today (gyms, schools, clinics, courses, studios, coworking spaces, service providers, condominiums, associations, churches). The core is vertical-agnostic: only the name of the charge changes per segment (monthly fee, contribution, dues).

- **Payers, plans and contracts** managed in the app, or imported from a spreadsheet.
- **Charge engine** that generates each period's charges, applies late fees and interest, and handles one-off charges and manual settlement.
- **Pix payments:** a locally generated static Pix code, with a dynamic Pix QR code through a payment provider (Asaas by default, Efí as an advanced option) and Pix Automático (recurring Pix debit) on the roadmap.
- **WhatsApp reminder cadence:** a reminder before the due date, the charge on the due date, polite follow-ups afterward and a receipt once paid. The cadence stops when the payment arrives.
- **Assisted sending:** the daily list comes with ready-to-send messages (name, updated amount, Pix copy-and-paste code), and staff send each one in two clicks from their own WhatsApp through a `wa.me` link. Automatic sending through the WhatsApp Cloud API is an optional upgrade that uses the same cadence and engine, only a different channel.
- **Trial and free tier:** new accounts start a 14-day trial with everything enabled, then move to a paid plan or a permanent free tier, so they never stop operating.

## Engineering highlights

- **Idempotent charge engine:** charge generation can run repeatedly without duplicating charges; late fees, interest, one-off charges and manual settlement are covered by business rules RN-010..015.
- **Spreadsheet import with a safety net:** CSV/XLSX import runs as a dry run, then a confirmation step, and can be rolled back within 24 hours.
- **Auth:** JWT access tokens with rotating refresh tokens, a `/me` endpoint and role-based access; passwords hashed with argon2id.
- **Multi-tenant isolation** tested in CI (RN-061).
- **Local Pix BR Code:** static EMV Pix code with CRC16, generated in the backend and shown in a preview for the owner to check (RN-039).
- **Payment provider behind an interface:** a `PixProvider` SPI keeps the charge engine independent of the provider; provider credentials are stored encrypted (AES-256-GCM) and payment webhooks are idempotent, followed by reconciliation (RN-040).
- **Payment-aware dunning:** the WhatsApp cadence stops when a payment is recorded (RN-031).
- **Schema managed with Flyway** migrations on PostgreSQL 16.
- **Four-container Docker Compose setup** (PostgreSQL, Redis, backend, frontend) and GitHub Actions CI.

## Tech stack

- **Backend:** Quarkus 3.20 LTS on Java 21, PostgreSQL 16 with Flyway, Redis 7
- **Frontend:** React 18 + Vite + TypeScript + Tailwind CSS
- **Integrations:** Asaas (Pix, default) / Efí (advanced), WhatsApp Cloud API (optional)
- **Infra:** Docker Compose, deployed to a VPS; GitHub Actions

## Status

Phases 0–4 of the [implementation plan](docs/12-plano-de-implementacao.md) are done; phase 5 (Pix Automático and hardening for general availability) is in progress.

| Phase | Scope | Status |
|---|---|---|
| 0. Foundation | Monorepo, Docker Compose (4 containers), CI, full Flyway schema, auth with 14-day trial and rotating refresh tokens | ✅ |
| 1. Catalog and import | Payers, plans, contracts; CSV/XLSX import with dry run → confirmation → 24h rollback | ✅ |
| 2. Charge engine and assisted sending | Idempotent charge generation, late fees and interest, one-off charges, manual settlement, static Pix BR Code, daily WhatsApp list via `wa.me` that stops on payment, "today" dashboard | ✅ |
| 3. Pix provider | `PixProvider` SPI with a real `AsaasPixProvider` HTTP adapter (dynamic QR, reconciliation), AES-GCM encrypted credentials, idempotent webhooks; tested with WireMock | ✅ (sandbox certification pending) |
| 4. Automatic WhatsApp cadence | `MetaCloudSender` (WhatsApp Cloud API), send window, opt-out, payment check right before each send, reply queue, assisted ↔ automatic channel switch | ✅ (Meta business verification pending) |
| 5. Pix Automático and hardening | Delivered: LGPD export/anonymize, plan and usage billing, monthly dashboard and reports, CSV exports, Pix Automático enrollment flow, per-IP rate limiting. Waiting on external accounts: Pix Automático adapter, email provider | 🔨 |

## Running locally

**Full stack (Docker):**

```bash
./scripts/gen-jwt-keys.sh        # once: JWT signing keys (docker/secrets, not in git)
docker compose up --build        # PG 16 + Redis 7 + backend + frontend
# → dashboard at http://localhost:8081
```

**Development:**

```bash
# backend (uses Dev Services, or ./scripts/test-db.sh up if Testcontainers can't see Docker)
cd backend && ./mvnw quarkus:dev        # API on :8080

# frontend
cd frontend && npm install && npm run dev   # dashboard on :5173 (proxies /api → :8080)
```

## Tests / CI

```bash
./scripts/test-db.sh up && cd backend && ./mvnw test
```

[`scripts/test-db.sh`](scripts/test-db.sh) starts a PostgreSQL 16 test container on `localhost:55432` for when Testcontainers can't reach Docker.

GitHub Actions ([.github/workflows/ci.yml](.github/workflows/ci.yml)) runs two jobs on every push to `main` and on pull requests:

- **Backend:** the full Maven test suite (business rules, tenant isolation, import) against a PostgreSQL 16 service container.
- **Frontend:** `npm ci` and `npm run build`, which includes the TypeScript type check.

## Docs

Product and technical docs are in Portuguese, in [`docs/`](docs/):

| Doc | Contents |
|---|---|
| [02 — Business rules](docs/02-regras-de-negocio.md) | RN-xxx: contracts, charge generation, Pix Automático, reminder cadence, assisted channel, reconciliation |
| [03 — Features and MVP](docs/03-funcionalidades-e-mvp.md) | Epics, user stories, acceptance criteria, release scope |
| [04 — Architecture and stack](docs/04-arquitetura-e-stack.md) | Components, charge engine, flows, infrastructure |
| [05 — Database](docs/05-banco-de-dados.md) | Full PostgreSQL DDL |
| [06 — API](docs/06-api.md) | REST, webhooks (payment provider/Meta), payloads |
| [07 — Integrations](docs/07-integracoes.md) | Asaas (default)/Efí (advanced) Pix and Pix Automático, WhatsApp (Cloud API/Evolution), email |
| [08 — Security and LGPD](docs/08-seguranca-e-lgpd.md) | LGPD (Brazil's data protection law) roles, encryption, signed webhooks, retention |
| [09 — Development plan](docs/09-plano-de-desenvolvimento.md) | Milestones, gates, tests, payment-provider certification, definition of done |
| [12 — Implementation plan](docs/12-plano-de-implementacao.md) | Execution phases, current status and a log of what was built |

Product strategy, pricing and go-to-market docs (01, 10, 11) are also in [`docs/`](docs/).
