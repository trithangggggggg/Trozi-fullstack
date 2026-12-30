# Trozi — Rental Room Marketplace & Lease Management Platform (Portfolio Edition)

> **Trozi** is a full-stack web application presented as a public portfolio edition of a commercial product. This repository demonstrates the application's architecture, engineering practices, and selected end-to-end features across Tenant, Landlord, and Admin portals. Proprietary business rules and production third-party integrations have been replaced with simplified, self-contained implementations suitable for local development and demonstration.

---

## Key Features

### Tenant Portal
- **Room Discovery & Interactive Map**: Multi-criteria filtering (price, area, room type, amenities, capacity, floor, rating, radius search via Leaflet maps) and a monthly utility cost estimator.
- **Favorites, Saved Searches & Waitlist**: Bookmark rooms, save search criteria, and join room availability waitlists.
- **Viewing Requests & Booking Timeline**: Request room viewings with concurrency-safe slot locking and full event history.
- **Digital Leases & Roommates**: Review and confirm lease contracts, manage roommates, and inspect monthly utility meter readings.
- **Invoices & Payments**: Track initial escrow invoices and recurring monthly bills (rent, electricity, water, internet, services).
- **Verified Reviews & Real-Time Chat**: Leave reviews after verified stays and chat in real time with landlords via STOMP over WebSockets.

### Landlord Portal
- **Listing Management**: Create and edit room listings with multi-image/video uploads, amenity tagging, and interactive map location picking.
- **Viewing Request Management**: Accept or decline tenant viewing requests with automatic conflict prevention.
- **Contract & Lease Lifecycle**: Draft lease contracts, track active leases, manage roommates, and handle move-out settlement proposals.
- **Monthly Billing & Revenue Analytics**: Record electricity/water meter readings, generate monthly invoices, and view revenue summaries (Recharts).

### Admin Portal
- **Overview Dashboard**: Platform-wide metrics, revenue reporting, and Excel export (Apache POI).
- **User, eKYC & Listing Moderation**: Manage accounts, review identity verification submissions, moderate listings, reviews, and user reports.
- **Escrow & Deposit Settlement**: Oversee initial lease escrow holds, dispute resolution, and deposit release workflows.
- **Platform & Content Configuration**: Manage amenities, homepage CMS configuration, help center articles, and platform settings.

---

## Technology Stack

| Layer | Technologies |
|---|---|
| **Frontend** | React 19, TypeScript 6, Vite 8, React Router 7, TanStack React Query 5, Axios, Leaflet / React-Leaflet, Recharts, STOMP (`@stomp/stompjs`) + SockJS, Lucide React |
| **Backend** | Java 21, Spring Boot 4.1, Spring Security 7 (JWT + OAuth2 Client), Spring Data JPA (Hibernate), Spring WebSocket (STOMP), Bean Validation, Apache POI |
| **Database** | PostgreSQL 16 (runtime), H2 in PostgreSQL compatibility mode (automated integration tests) |
| **Infrastructure** | Docker, Docker Compose, Nginx Reverse Proxy (SPA routing + `/api`, `/ws`, `/uploads` proxying) |
| **Quality & Testing** | JUnit 5, Spring Boot Test (`MockMvc`), JaCoCo, Oxlint, TypeScript (`tsc -b`), Playwright E2E |

---

## System Architecture

```mermaid
flowchart LR
    Browser["Web Browser (React 19 SPA)"]
    Nginx["Nginx Reverse Proxy (:80)"]
    API["Spring Boot 4 REST & WebSocket Server (:8080)"]
    DB[("PostgreSQL 16")]
    Storage[("Local Media Storage (/uploads)")]
    Mail["Local Console Mail Adapter"]

    Browser -->|HTTP / HTTPS| Nginx
    Nginx -->|Static SPA Assets| Browser
    Nginx -->|/api/*| API
    Nginx -->|/ws/* STOMP/SockJS| API
    Nginx -->|/uploads/*| API
    API -->|Spring Data JPA / HikariCP| DB
    API -->|File I/O| Storage
    API -->|OTP & Notifications| Mail
```

---

## Project Structure

```text
.
├── client/                     # React 19 + TypeScript + Vite frontend
│   ├── e2e/                    # Playwright end-to-end specs
│   ├── public/                 # Static public assets & icons
│   └── src/
│       ├── apis/               # Axios client (single-flight token refresh), React Query client, WebSocket setup
│       ├── components/         # Reusable domain & UI components (booking, contracts, invoices, map, modals, room)
│       ├── hooks/              # Custom hooks for portal queries, pagination, notifications, forms
│       ├── layouts/            # Responsive Tenant/Landlord/Admin portal shells
│       ├── pages/              # Route views grouped by role (admin/, landlord/, tenant/, auth/, profile/)
│       ├── routes/             # Role-guarded React Router configuration
│       ├── store/              # AuthContext and ChatContext providers
│       ├── types/              # Shared TypeScript interfaces and domain types
│       └── utils/              # Formatting, geocoding, cost estimation, and helpers
├── server/                     # Java 21 + Spring Boot 4 backend (Gradle)
│   └── src/
│       ├── main/java/ra/demo/
│       │   ├── config/         # DataLoader (demo seeding), WebMvc, WebSocket, DB enum sync
│       │   ├── controller/     # REST controllers grouped by admin/, landlord/, tenant/, common/
│       │   ├── exception/      # Centralized GlobalExceptionHandler and domain exceptions
│       │   ├── model/          # JPA entities, enums, request/response DTOs
│       │   ├── repository/     # Spring Data JPA repositories with pessimistic locking & queries
│       │   ├── scheduler/      # Scheduled background tasks (invoices, viewing deadlines, escrow)
│       │   ├── security/       # JWT filter, RBAC SecurityFilterChain, rate limiting, identity crypto
│       │   ├── service/        # Service interfaces and implementations grouped by domain/role
│       │   └── util/           # File validation, privacy masking, security helpers
│       └── test/java/ra/demo/  # Unit, security, and integration test suites (H2)
├── nginx/
│   └── default.conf            # Reverse proxy & rate-limiting configuration
├── docker-compose.yml          # One-command local PostgreSQL + Backend + Frontend stack
└── .env.example                # Environment variable template
```

---

## Database Design

The relational schema models the core rental marketplace and lease lifecycle with foreign keys, optimistic locking (`@Version`), and pessimistic write locks on critical financial and booking transitions:

```mermaid
erDiagram
    USERS ||--o{ ROOMS : owns
    ROOMS ||--o{ ROOM_IMAGES : has
    ROOMS }o--o{ AMENITIES : includes
    USERS ||--o{ RENTAL_REQUESTS : submits
    ROOMS ||--o{ RENTAL_REQUESTS : receives
    USERS ||--o{ CONTRACTS : signs
    ROOMS ||--o{ CONTRACTS : leased_by
    CONTRACTS ||--o{ INVOICES : generates
    CONTRACTS ||--o{ ROOMMATES : lists
    CONTRACTS ||--o{ REVIEWS : unlocks
    USERS ||--o{ CONVERSATIONS : participates
    CONVERSATIONS ||--o{ CHAT_MESSAGES : contains
    USERS ||--o{ NOTIFICATIONS : receives
```

---

## Engineering Decisions

- **Stateless JWT + Single-Flight Token Refresh**: Short-lived JWT access tokens paired with rotated refresh tokens and per-user session versioning. The frontend Axios interceptor queues concurrent `401` requests into a single refresh call to prevent token refresh storms.
- **Concurrency Control on Critical Flows**: Pessimistic write locks (`PESSIMISTIC_WRITE`) protect room viewing holds, contract creation, invoice settlement, and deposit release against race conditions and double-booking.
- **Identity & Privacy Protection**: Sensitive identity numbers are encrypted at rest via JPA attribute converters and masked in API responses; public room listings mask exact alley/unit details until a viewing is approved.
- **Local Adapter Pattern for External Services**: Media uploads write to local disk (`/uploads/**`), email OTPs default to a console logger (`APP_MAIL_MOCK=true`), and bank transfer confirmations are exposed via a local webhook simulator—enabling full end-to-end testing without paid external accounts.

---

## Authentication & Authorization

- **Roles**: `TENANT`, `LANDLORD`, and `ADMIN`, enforced via Spring Security URL matchers, `@PreAuthorize` / role checks in services, and route guards on the frontend.
- **Rate Limiting**: Servlet filter rate-limiting on authentication and public endpoints (`RateLimitingFilter`).
- **OAuth2 Ready**: Standard Spring Security OAuth2 client wiring is preserved for Google/Facebook sign-in when real credentials are supplied; local email/password login works out of the box.

---

## API Documentation

All REST endpoints are prefixed with `/api`:

| Domain | Representative Endpoints |
|---|---|
| **Auth** | `POST /api/auth/login`, `POST /api/auth/register`, `POST /api/auth/refresh`, `POST /api/auth/logout`, `POST /api/auth/forgot-password` |
| **Public Discovery** | `GET /api/rooms`, `GET /api/rooms/{id}`, `GET /api/rooms/featured`, `GET /api/amenities`, `GET /api/reviews/room/{roomId}` |
| **Tenant** | `GET/POST /api/tenant/rental-requests`, `GET /api/v1/contracts/tenant`, `GET /api/tenant/invoices`, `GET/POST /api/favorites` |
| **Landlord** | `GET/POST/PUT /api/landlord/rooms`, `GET/PUT /api/landlord/rental-requests`, `POST /api/v1/contracts`, `POST /api/landlord/invoices` |
| **Admin** | `GET /api/admin/overview`, `GET/PUT /api/admin/users`, `GET/PUT /api/admin/rooms`, `GET/PUT /api/admin/platform-settings` |
| **Realtime & Chat** | WebSocket STOMP endpoint `/ws`, `GET /api/chat/conversations`, `POST /api/chat/messages` |
| **Payment Simulator** | `POST /api/webhooks/sepay` (header `Authorization: Apikey <PAYMENT_WEBHOOK_API_KEY>`) |

---

## Getting Started

### Option 1: Docker Compose (Recommended)

Run the entire stack (PostgreSQL 16 + Spring Boot 4 + React/Nginx) with a single command:

```bash
cp .env.example .env
docker compose up --build
```

Once healthy:
- **Frontend**: `http://localhost`
- **Backend API**: `http://localhost:8080/api`

### Option 2: Run Locally Without Docker

**Prerequisites**: Java 21, Node.js 20+, and a local PostgreSQL 16 database (`trozi_portfolio`).

1. **Configure Environment**:
   ```bash
   cp server/.env.example server/.env
   cp client/.env.example client/.env
   ```
2. **Start the Backend**:
   ```bash
   cd server
   ./gradlew bootRun
   ```
   On Windows PowerShell: `.\gradlew.bat bootRun`
3. **Start the Frontend**:
   ```bash
   cd client
   npm ci
   npm run dev
   ```
   Open `http://localhost:5173`.

---

## Environment Variables

See [`.env.example`](./.env.example), [`server/.env.example`](./server/.env.example), and [`client/.env.example`](./client/.env.example) for all available settings. Key variables:

| Variable | Description | Local Default |
|---|---|---|
| `DB_URL` | PostgreSQL JDBC connection URL | `jdbc:postgresql://localhost:5432/trozi_portfolio` |
| `DB_USERNAME` / `DB_PASSWORD` | Database credentials | `trozi` / `trozi_dev_password` |
| `JWT_SECRET` | HMAC signing key (>= 32 bytes) | Local dev default in `application.properties` |
| `APP_MAIL_MOCK` | Log OTP emails to server console instead of SMTP | `true` |
| `APP_SEED_SAMPLE_DATA` | Auto-seed demo accounts, amenities, and sample rooms | `true` |
| `APP_STORAGE_LOCAL_DIR` | Directory for local uploaded media | `uploads` |
| `PAYMENT_WEBHOOK_API_KEY` | API key for local payment webhook simulator | `demo-local-webhook-key` |
| `VITE_API_URL` | Backend API base URL used by Vite | `http://localhost:8080/api` (or `/api` in Docker) |

---

## Database Setup & Demo Accounts

When `APP_SEED_SAMPLE_DATA=true` (enabled by default), Hibernate initializes the schema (`JPA_DDL_AUTO=update`) and `DataLoader` seeds 13 amenities, 6 sample rooms across Hanoi and Ho Chi Minh City, and the following demo accounts:

| Role | Email | Password |
|---|---|---|
| **Admin** | `admin@trozi.demo` | `Admin@123456` |
| **Landlord (Hanoi)** | `landlord.hanoi@trozi.demo` | `Demo@123456` |
| **Landlord (HCM)** | `landlord.hcm@trozi.demo` | `Demo@123456` |
| **Tenant 1** | `tenant.an@trozi.demo` | `Demo@123456` |
| **Tenant 2** | `tenant.binh@trozi.demo` | `Demo@123456` |

> OTP codes generated during registration or sensitive account actions are printed directly to the backend console when `APP_MAIL_MOCK=true`.

---

## Running Tests

### Backend (JUnit 5 + Spring Boot Test on isolated H2)
```bash
cd server
./gradlew test
```

### Frontend (Lint + Typecheck + Production Build)
```bash
cd client
npm ci
npm run lint
npm run build
```

---

## Portfolio Edition Scope

To protect commercial intellectual property while keeping the application realistic and fully runnable:
- **Search & Recommendations**: Uses deterministic recency/filter-based ordering rather than production ranking and recommendation models.
- **Pricing, Promotions & Reputation**: Uses simplified flat demonstration fee rates, basic promotional discounts, and uniform score tracking.
- **External Integrations**: Cloud media storage, SMTP email delivery, and live payment webhooks are replaced with local filesystem storage, console mail logging, and a local webhook simulator.
- **Data**: All seeded users, listings, and bank details are synthetic demonstration fixtures.

---

## License

All rights reserved. License terms are pending confirmation by the project owner.
