# MicroLift - Crowdfunding Platform for Social Impact

> **Status: version 2 in progress.** This branch is being rebuilt for production use
> (hardened services, real payments, automated tests, CI/CD, Kubernetes on AWS). Sections
> below that describe architecture, schema and API still reflect version 1 and are being
> replaced phase by phase. See [docs/adr](docs/adr/) for the decisions taken so far,
> [CHANGELOG.md](CHANGELOG.md) for what has changed, and [SECURITY.md](SECURITY.md) to
> report a vulnerability. Version 1 must not be exposed to the internet.

[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.0-brightgreen)](https://spring.io/projects/spring-boot)
[![React](https://img.shields.io/badge/React-18.0-blue)](https://reactjs.org/)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-orange)](https://www.mysql.com/)
[![License](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

> A full-stack microservices-based crowdfunding platform connecting donors with beneficiaries for Education, Medical, and Emergency campaigns.


---

## 📋 Table of Contents

- [Overview](#-overview)
- [Features](#-features)
- [Architecture](#-architecture)
- [Tech Stack](#-tech-stack)
- [Database Schema](#-database-schema)
- [Getting Started](#-getting-started)
- [API Documentation](#-api-documentation)
- [Project Structure](#-project-structure)
- [Workflows](#-workflows)
- [Docker Deployment](#-docker-deployment)
- [Contributing](#-contributing)
- [License](#-license)

---

## 🌟 Overview

**MicroLift** is a modern crowdfunding platform built with microservices architecture that enables:
- **Beneficiaries** to create verified campaigns for education, medical treatment, or emergencies
- **Donors** to discover and support campaigns with secure payments
- **Admins** to verify KYC documents and approve campaigns

### Why MicroLift?
- ✅ **Verified Campaigns**: Admin-approved campaigns ensure authenticity
- ✅ **Transparent Tracking**: Real-time fund tracking and progress updates
- ✅ **Secure Payments**: Mock payment system (production-ready for Stripe/Razorpay)
- ✅ **Email Notifications**: Automated updates for all stakeholders
- ✅ **Scalable Architecture**: Microservices for independent scaling

---

## 🚀 Features

### For Beneficiaries
- 📝 **Campaign Creation**: Create campaigns with title, description, goal amount, and supporting documents
- 📤 **Document Upload**: Upload KYC documents and campaign proofs
- 📊 **Dashboard Analytics**: Track donations, raised amounts, and campaign status
- 📧 **Notifications**: Receive emails on campaign approval and donations

### For Donors
- 🔍 **Browse Campaigns**: Filter by category (Education/Medical/Emergency), location, and status
- 👤 **See Beneficiaries**: View beneficiary names and details for transparency
- 💳 **Mock Payments**: Simulate donations (ready for real payment gateway integration)
- 📜 **Donation History**: View past donations and payment confirmations

### For Admins
- ✅ **KYC Verification**: Review and verify beneficiary documents
- 🎯 **Campaign Approval**: Approve/reject campaigns with full context
- 📋 **Integrated Review**: See campaign details AND beneficiary KYC in one modal
- 💰 **Payout Management**: Manage cash disbursements to beneficiaries

---

## 🏗️ Architecture

Version 2 keeps four services behind one gateway. The browser talks only to the web app,
which calls the gateway on the user's behalf.

```mermaid
graph TB
    Browser[Browser]
    Web[Web app - Next.js :3001]
    Legacy[Old React app :3000 - until replaced]
    Gateway[API Gateway :8080]
    Auth[Auth Service :8081]
    Campaign[Campaign Service :8082]
    Donation[Donation Service :8083]
    Media[Media Service :8084]
    Redis[(Redis)]
    Rabbit[(RabbitMQ)]
    MySQL[(MySQL 8.4 - one schema per service)]
    Storage[(S3 / RustFS)]
    Razorpay[Razorpay]

    Browser -->|same origin, session cookies| Web
    Browser -.->|old app only| Legacy
    Legacy -.-> Gateway
    Web -->|Bearer token| Gateway
    Gateway --> Auth
    Gateway --> Campaign
    Gateway --> Donation
    Gateway --> Media
    Gateway -->|rate limits, cancelled tokens| Redis
    Donation -->|donation events| Rabbit
    Rabbit --> Campaign
    Rabbit --> Auth
    Auth --> MySQL
    Campaign --> MySQL
    Donation --> MySQL
    Media --> MySQL
    Media --> Storage
    Donation --> Razorpay
```

### Architecture Highlights
- **Web app as backend-for-frontend**: tokens stay in `httpOnly` cookies on the web server's
  side; see [ADR 0009](docs/adr/0009-web-app-sessions-and-api-access.md).
- **API Gateway**: checks tokens, rate-limits by client address and routes to each service.
- **Every service checks the token again** and enforces roles and ownership itself.
- **Database per service**: one MySQL schema and user each, changed only by Flyway migrations.
- **Events over RabbitMQ** with a transactional outbox, so a captured donation updates the
  campaign total exactly once.
- Decisions are recorded in [docs/adr](docs/adr/).

---

## 💻 Tech Stack

### Backend
| Technology | Purpose |
|-----------|---------|
| **Spring Boot 4.1, Java 21** | Microservices |
| **Spring Cloud Gateway** | API routing, token checks, rate limits |
| **Spring Security (OAuth2 resource server)** | RS256 JWT checks in every service |
| **Spring Data JPA + Flyway** | Database access and versioned migrations |
| **MySQL 8.4** | One schema per service |
| **Redis** | Rate limits, sign-in lockouts, cancelled tokens |
| **RabbitMQ** | Domain events (outbox) |
| **S3-compatible storage** | Campaign pictures and private documents |
| **Razorpay** | Payments (test mode until launch) |
| **springdoc OpenAPI** | API specifications and Swagger UI |
| **JUnit 5, Mockito, Testcontainers** | Unit and integration tests |

### Web app (`web/`)
| Technology | Purpose |
|-----------|---------|
| **Next.js 16 (App Router), React 19** | Pages, server rendering, session routes |
| **TypeScript** | Strict types; API types generated from OpenAPI |
| **Tailwind CSS 4** | Styling with the design's colour and type tokens |
| **React Hook Form + Zod** | Forms and validation |
| **Jest + Testing Library** | Unit tests |
| **ESLint + Prettier** | Code rules and formatting |

The old React/Vite app in `frontend/` is still in the stack; the new app has all of its
screens, and it is removed next.

### DevOps & Tools
- **Docker** & **Docker Compose**: local stack; non-root images with health checks
- **Checkstyle**, **ESLint**: code rules
- Planned (see the roadmap in `CHANGELOG.md` and `docs/adr`): Jenkins, SonarQube, Trivy,
  Nexus, ECR, EKS with Helm and Argo CD, Terraform, Prometheus, Grafana, Loki, Jaeger

---

## 🗄️ Database Schema

Each microservice has its own dedicated database following the **Database Per Service** pattern.

### Auth Service (`microlift_auth_db`)

#### Table: `users`
| Column | Type | Constraints | Description |
|--------|------|-------------|-------------|
| `id` | BIGINT | PRIMARY KEY, AUTO_INCREMENT | Unique user identifier |
| `full_name` | VARCHAR(255) | NOT NULL | User's full name |
| `email` | VARCHAR(255) | UNIQUE, NOT NULL | User email (login) |
| `password` | VARCHAR(255) | NOT NULL | Bcrypt hashed password |
| `phone_number` | VARCHAR(20) | | Contact number |
| `role` | ENUM | NOT NULL | `DONOR`, `BENEFICIARY`, `ADMIN` |
| `kyc_status` | ENUM | DEFAULT 'PENDING' | `PENDING`, `VERIFIED`, `REJECTED` |
| `kyc_document_url` | TEXT | | Path to KYC document |
| `created_at` | TIMESTAMP | DEFAULT CURRENT_TIMESTAMP | Registration timestamp |

**Indexes:**
- `idx_email` on `email`
- `idx_role` on `role`
- `idx_kyc_status` on `kyc_status`

---

### Campaign Service (`microlift_campaign_db`)

#### Table: `campaigns`
| Column | Type | Constraints | Description |
|--------|------|-------------|-------------|
| `id` | BIGINT | PRIMARY KEY, AUTO_INCREMENT | Campaign identifier |
| `title` | VARCHAR(255) | NOT NULL | Campaign title |
| `description` | TEXT | NOT NULL | Detailed description |
| `category` | ENUM | NOT NULL | `EDUCATION`, `MEDICAL`, `EMERGENCY` |
| `goal_amount` | DECIMAL(15,2) | NOT NULL | Target amount |
| `raised_amount` | DECIMAL(15,2) | DEFAULT 0.00 | Current raised amount |
| `status` | ENUM | DEFAULT 'PENDING' | `PENDING`, `ACTIVE`, `REJECTED`, `COMPLETED` |
| `location` | VARCHAR(255) | | Beneficiary location |
| `end_date` | DATE | | Campaign end date |
| `thumbnail_url` | TEXT | | Main campaign image |
| `beneficiary_id` | BIGINT | NOT NULL | Foreign key to User |
| `created_at` | TIMESTAMP | DEFAULT CURRENT_TIMESTAMP | Creation timestamp |

#### Table: `documents`
| Column | Type | Constraints | Description |
|--------|------|-------------|-------------|
| `id` | BIGINT | PRIMARY KEY, AUTO_INCREMENT | Document identifier |
| `name` | VARCHAR(255) | | Document filename |
| `url` | TEXT | NOT NULL | File path/URL |
| `type` | VARCHAR(50) | | Document type |
| `campaign_id` | BIGINT | FOREIGN KEY | References campaigns(id) |
| `uploaded_at` | TIMESTAMP | DEFAULT CURRENT_TIMESTAMP | Upload timestamp |

**Indexes:**
- `idx_beneficiary` on `beneficiary_id`
- `idx_status` on `status`
- `idx_category` on `category`

---

### Donation Service (`microlift_donation_db`)

#### Table: `donations`
| Column | Type | Description |
|--------|------|-------------|
| `id` | BIGINT, primary key | Donation identifier |
| `campaign_id`, `donor_id` | BIGINT | Target campaign and donor |
| `amount_minor` | BIGINT | Amount in paise (100 paise = 1 rupee) |
| `currency` | VARCHAR(3) | `INR` |
| `status` | VARCHAR | `PENDING`, `CAPTURED`, `FAILED`, `REFUNDED` |
| `gateway`, `gateway_order_id`, `gateway_payment_id` | VARCHAR, unique IDs | The payment provider and its references |
| `fee_minor`, `tax_minor` | BIGINT | What the provider charged for the payment |
| `idempotency_key` | VARCHAR, unique per donor | Makes a retried request return the same order |
| `is_anonymous` | BOOLEAN | Hide the donor from everyone but themselves and administrators |
| `created_at`, `captured_at` | TIMESTAMP | When the order was made and when the money arrived |

`outbox_events` holds donation events waiting to be sent to the message broker, and
`payment_events` the provider notifications already handled. The schema is owned by the
Flyway migrations in `backend/donation-service/src/main/resources/db/migration`.

#### Table: `payouts`
| Column | Type | Constraints | Description |
|--------|------|-------------|-------------|
| `id` | BIGINT | PRIMARY KEY, AUTO_INCREMENT | Payout identifier |
| `campaign_id` | BIGINT | NOT NULL | Campaign receiving payout |
| `amount` | DECIMAL(15,2) | NOT NULL | Payout amount |
| `status` | VARCHAR(50) | DEFAULT 'PENDING' | `PENDING`, `COMPLETED` |
| `processed_at` | TIMESTAMP | | Processing timestamp |

**Indexes:**
- `idx_campaign` on `campaign_id`
- `idx_donor` on `donor_id`
- `idx_payment_id` on `payment_id`

---

## 🛠️ Getting Started

### Prerequisites
- **Docker Desktop** (runs the database, the services and the web app)
- **Git**

For working on the code directly you also need **Java 21** and **Node.js 24**.
Maven is not required: use the wrapper, `./mvnw verify` (or `mvnw.cmd verify` on Windows)
from `backend/`.

### Run it locally

#### 1️⃣ Clone the repository
```bash
git clone https://github.com/abhaygarodi/MicroLift.git
cd MicroLift
```

#### 2️⃣ Create your local settings
```bash
cp .env.example .env
```
Open `.env` and fill in every value. The file explains each one. It is ignored by git:
**never commit it**, and never put a real password in a tracked file.

#### 3️⃣ Start everything
```bash
docker compose up --build -d
```
The first build downloads dependencies and takes several minutes. `docker compose ps`
shows every service as `healthy` when the stack is ready.

#### 4️⃣ Open the application
- **Web app**: http://localhost:3001 (`WEB_V2_PORT`)
- **Old web app** (to be removed): http://localhost (`WEB_PORT`)
- **API gateway**: http://localhost:8080
- **API documentation (Swagger UI)**: http://localhost:8080/swagger-ui.html
- **Emails the app sends** (confirmation and password-reset links): http://localhost:8025.
  They are caught locally; nothing is sent to a real address.
- **Message broker (RabbitMQ) screen**: http://localhost:15672, user `microlift`, password
  from `RABBITMQ_PASSWORD` in `.env`.
- **File storage** (S3 protocol, RustFS): http://localhost:9000. Browsers are sent there by
  signed links; there is nothing to open by hand.

Payments run against a stand-in provider by default (`PAYMENT_GATEWAY=fake`): the whole
donation flow works and no money moves. To use Razorpay's test or live keys see
[docs/payments.md](docs/payments.md).

If port 80, 3001, 8080, 3306 or 9000 is already in use, set `WEB_PORT`, `WEB_V2_PORT`, `GATEWAY_PORT`,
`MYSQL_HOST_PORT` or `STORAGE_PORT` in `.env` (and make `CORS_ALLOWED_ORIGINS` match the web address).

### First administrator
Administrator accounts cannot be created through the registration page. Set
`MICROLIFT_BOOTSTRAP_ADMIN_EMAIL` and `MICROLIFT_BOOTSTRAP_ADMIN_PASSWORD` in `.env`
before the first start; the auth service creates that account once. Afterwards clear both
values. An existing account is never changed.

### Working on the backend
All commands run from `backend/` and need only Java 21 (Maven comes from the wrapper).
Docker must be running for the integration tests, which start MySQL 8.4, RabbitMQ and
RustFS (file storage) in containers.

| Command | What it does |
|---|---|
| `./mvnw verify` | Code rules (Checkstyle), unit tests and integration tests for every service |
| `./mvnw verify -DskipITs` | The same without the integration tests (no Docker needed) |
| `./mvnw -pl auth-service -am verify` | One service and what it depends on |
| `./mvnw validate` | Code rules only |

On Windows use `mvnw.cmd` in place of `./mvnw`.

- Database changes are Flyway migrations in `src/main/resources/db/migration` of each
  service. Add a new `V<n>__description.sql`; never edit one that has been merged.
- Shared behaviour (error format, validation, API docs) lives in `backend/microlift-common`.
- API specifications are in [docs/api](docs/api/).
- Who may call each endpoint is in [docs/security/access-rules.md](docs/security/access-rules.md).
- How a donation becomes money held for a campaign is in [docs/payments.md](docs/payments.md).
- How files are uploaded, stored and opened is in [docs/files.md](docs/files.md).
- To prove the running stack works as a whole, run the live checks in
  [tests/smoke](tests/smoke/): `python tests/smoke/live_check.py`.

### Working on the web app
```bash
cd web
npm ci
npm run dev        # http://localhost:3000, calls the gateway at http://localhost:8080
npm run verify     # type check, ESLint, Prettier and Jest
```
Needs Node.js 24. See [web/README.md](web/README.md).

### Browser journeys
The journeys people take through the web app are tested in Chromium with Playwright
against the running stack: donor registration to donation, beneficiary identity check to a
campaign an administrator puts live, two-administrator payouts, password reset, and who
may see what.
```bash
cd tests/e2e
npm ci
npx playwright install chromium   # once per machine
npm test
```
Paying journeys need `PAYMENT_GATEWAY=fake`; with Razorpay they are skipped and the report
says why. Never run it against production: it creates accounts and data. See
[tests/e2e/README.md](tests/e2e/README.md).

### Old frontend in development mode
```bash
cd frontend
cp .env.example .env
npm ci
npm run dev
```
The dev server runs on http://localhost:5173, so set
`CORS_ALLOWED_ORIGINS=http://localhost:5173` in the root `.env`.

---

## 📡 API Documentation

### Base URL: `http://localhost:8080/api`

### Authentication Endpoints

#### Register User
```http
POST /auth/register
Content-Type: application/json

{
  "fullName": "John Doe",
  "email": "john@example.com",
  "password": "password123",
  "phoneNumber": "1234567890",
  "role": "BENEFICIARY"
}
```

#### Login
```http
POST /auth/login
Content-Type: application/json

{
  "email": "john@example.com",
  "password": "password123"
}

Response:
{
  "token": "eyJhbGciOiJIUzI1NiIs...",
  "user": { "id": 1, "role": "BENEFICIARY", ... }
}
```

### Campaign Endpoints

#### Get All Public Campaigns
```http
GET /campaigns/public
```

#### Get Campaign by ID
```http
GET /campaigns/{id}
```

#### Create Campaign (Requires Auth)
```http
POST /campaigns
Authorization: Bearer {token}
Content-Type: multipart/form-data

title: "Help Student Education"
description: "Campaign description..."
category: "EDUCATION"
goalAmount: 50000
location: "Mumbai"
endDate: "2024-12-31"
thumbnail: [file]
documents: [files]
```

#### Verify Campaign (Admin Only)
```http
PUT /admin/campaigns/{id}/verify?status=ACTIVE
Authorization: Bearer {admin_token}
```

### Donation Endpoints

Amounts are in paise. The full flow, the webhook and the states are described in
[docs/payments.md](docs/payments.md). Every night the service checks that campaign totals,
payouts and the payment provider agree with its ledger; administrators read the result at
`GET /reconciliation/runs` and can start a check with `POST /reconciliation/runs`.

#### Start a donation
```http
POST /donations/orders
Authorization: Bearer <token>
Idempotency-Key: 7f1c0a52-6f0e-4c61-9d57-3f1f4a1e0b11
Content-Type: application/json

{
  "campaignId": 1,
  "amountMinor": 50000,
  "anonymous": false
}
```
The answer holds the provider's `orderId` and public `keyId` for the checkout.

#### Confirm a donation
```http
POST /donations/confirm
Authorization: Bearer <token>
Content-Type: application/json

{
  "orderId": "order_Qx...",
  "paymentId": "pay_Qx...",
  "signature": "<what the checkout returned>"
}
```
`200` with the captured donation, or `402` if the money was not taken.

---

## 📁 Project Structure

```
microlift/
├── backend/                      # Maven multi-module build (Java 21)
│   ├── microlift-common/         # Shared: error format, security, outbox, test bases
│   ├── api-gateway/              # Spring Cloud Gateway (:8080)
│   ├── auth-service/             # Accounts, tokens, KYC status (:8081)
│   ├── campaign-service/         # Campaigns and documents (:8082)
│   ├── donation-service/         # Donations, payments, payouts (:8083)
│   └── media-service/            # File uploads and private documents (:8084)
├── web/                          # New web app (Next.js, TypeScript)
├── frontend/                     # Old React app, removed once web/ covers every screen
├── deploy/docker/                # Files used by the local stack
├── docs/                         # ADRs, API specifications, security and payment notes
├── tests/smoke/                  # Live checks against the running stack
├── compose.yaml                  # Local stack
└── .env.example                  # Every setting, explained
```

---

## 🔄 Workflows

### 1. User Registration & KYC Workflow

```mermaid
sequenceDiagram
    participant U as User
    participant F as Frontend
    participant G as API Gateway
    participant A as Auth Service
    participant E as EmailJS
    
    U->>F: Fill Registration Form
    F->>G: POST /auth/register
    G->>A: Forward Request
    A->>A: Hash Password
    A->>A: Create User (KYC: PENDING)
    A-->>G: User Created
    G-->>F: Success Response
    F->>E: Send Welcome Email
    E-->>U: Welcome Email Received
```

### 2. Campaign Creation & Approval Workflow

```mermaid
sequenceDiagram
    participant B as Beneficiary
    participant F as Frontend
    participant C as Campaign Service
    participant M as Media Service
    participant A as Admin
    participant E as EmailJS
    
    B->>F: Create Campaign + Upload Files
    F->>M: Upload Thumbnail & Documents
    M-->>F: File URLs
    F->>C: POST /campaigns (with URLs)
    C->>C: Save Campaign (Status: PENDING)
    C-->>F: Campaign Created
    
    A->>F: View Pending Campaigns
    F->>C: GET /admin/campaigns?status=PENDING
    C-->>F: Pending Campaigns List
    
    A->>F: Click "View Beneficiary"
    F->>F: Show KYC Modal (Campaign + Beneficiary)
    A->>F: Click "Approve Campaign"
    F->>C: PUT /admin/campaigns/{id}/verify?status=ACTIVE
    C->>C: Update Status to ACTIVE
    C-->>F: Success
    F->>E: Send Campaign Approved Email
    E-->>B: Email Notification
```

### 3. Donation Workflow

```mermaid
sequenceDiagram
    participant D as Donor
    participant F as Web app
    participant DS as Donation Service
    participant R as Razorpay
    participant MQ as RabbitMQ
    participant CS as Campaign Service

    D->>F: Choose campaign and amount
    F->>DS: POST /donations/orders
    DS->>CS: Is the campaign open?
    DS->>R: Create order
    DS-->>F: orderId, amount, keyId (donation PENDING)
    D->>R: Pay on Razorpay's checkout
    R-->>F: orderId, paymentId, signature
    F->>DS: POST /donations/confirm
    DS->>R: Fetch the payment
    DS->>DS: CAPTURED + outbox row, one transaction
    DS-->>F: Donation captured
    R->>DS: Webhook payment.captured (signed, repeats ignored)
    DS->>MQ: donation.captured
    MQ->>CS: Deliver
    CS->>CS: raised = raised + amount, once per donation
```

### 4. Admin KYC Verification Workflow

```mermaid
flowchart TD
    A[Beneficiary Uploads KYC] --> B[Status: PENDING]
    B --> C[Admin Opens Modal]
    C --> D{Admin Decision}
    D -->|Verify| E[Status: VERIFIED]
    D -->|Reject| F[Status: REJECTED]
    E --> G[Send Verification Email]
    F --> H[User Notified]
    E --> I[User Can Create Campaigns]
    F --> J[User Cannot Create Campaigns]
```

---

## 🐳 Docker Deployment

Run the entire stack with Docker Compose:

```bash
# Build and start all services
docker-compose up --build

# Run in detached mode
docker-compose up -d

# View logs
docker-compose logs -f

# Stop all services
docker-compose down

# Stop and remove volumes (clean slate)
docker-compose down -v
```

### Docker Services
- **MySQL**: Port 3306
- **Redis**, **RabbitMQ** (screen on port 15672), **Mailpit** (port 8025), **RustFS** file
  storage (port 9000)
- **API Gateway**: Port 8080
- **Auth Service**: Port 8081
- **Campaign Service**: Port 8082
- **Donation Service**: Port 8083
- **Media Service**: Port 8084

---

## 🤝 Contributing

Contributions are welcome! Please follow these steps:

1. **Fork the repository**
2. **Create a feature branch**
   ```bash
   git checkout -b feature/amazing-feature
   ```
3. **Commit your changes**
   ```bash
   git commit -m "Add amazing feature"
   ```
4. **Push to the branch**
   ```bash
   git push origin feature/amazing-feature
   ```
5. **Open a Pull Request**

### Coding Standards
- Follow Spring Boot best practices for backend
- Use ESLint/Prettier for frontend code
- Write meaningful commit messages
- Add tests for new features

---

## 📝 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

---

## 👨‍💻 Author

**Your Name**
- GitHub: [@abhaygarodi](https://github.com/abhaygarodi)
- LinkedIn: [Your LinkedIn](https://linkedin.com/in/abhaygarodi)
- Email: abhayhgarodi365@gmail.com

---

## 🙏 Acknowledgments

- Spring Boot Team for excellent microservices framework
- React Team for powerful UI library
- EmailJS for easy email integration
- All contributors and supporters

---

## 📸 Screenshots

### Home Page
![Home Page](screenshots/home.png)

### Campaign List
![Campaign List](screenshots/campaigns.png)

### Admin Dashboard
![Admin Dashboard](screenshots/admin.png)

### Donation Modal
![Donation Modal](screenshots/donation.png)

---

## 🔮 Future Enhancements

- [ ] Real payment gateway integration (Stripe/Razorpay)
- [ ] Real-time notifications with WebSockets
- [ ] Campaign updates and milestone tracking
- [ ] Social media sharing
- [ ] Mobile app (React Native)
- [ ] Advanced analytics dashboard
- [ ] Multi-language support
- [ ] Campaign comments and reviews

---

<div align="center">

**Made with ❤️ for Social Impact**

[⬆ Back to Top](#-microlift---crowdfunding-platform-for-social-impact)

</div>
