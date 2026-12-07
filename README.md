# Petals & Pages

An independent bookshop, reading room and flower counter for Sector 46,
Gurugram. Built from the public `ankita2306/Library-Management-System` repository,
with an original storefront, illustrations and commerce backend. No employer
code, documents, services, data or credentials are part of the application.

## What works

- Responsive book and flower catalogue, search, genres, occasions and simple
  genre-based reading suggestions. Suggestions are not an AI service.
- Customer registration, BCrypt passwords, session login, logout, CSRF
  protection, role-based admin access and an in-process account rate limiter.
- Persistent shopping orders; browser-local bag; server-calculated INR prices.
- Separate purchase/rental inventory with database locks, stale-inventory edit
  protection, duplicate-checkout protection and 15-minute stock reservations.
- Book rentals for 7, 14 or 30 days, a configurable refundable deposit,
  collection-based due dates, return processing and deposit refund requests.
- Free reading-room bookings: 12 seats, one-hour slots from 10:00 to 20:00 IST,
  up to four readers per booking, 30 days ahead, capacity checks and cancellation.
- Owner desk for products, stock, orders, fulfilment, rentals and reading seats.
- Razorpay order creation, hosted checkout, HMAC verification, server-side
  captured-payment verification and a signed payment webhook.
- Resend order email, Twilio order SMS, Shiprocket serviceability and shipment
  creation. Credentials stay on the server. Missing configuration and uncertain
  provider requests are displayed explicitly; nothing simulates a payment.

## Run locally

Use Java 21 or newer. From this directory:

```sh
sh run-local.sh
```

Open `http://localhost:8080`. `PORT=8081 sh run-local.sh` selects another port.
The development server binds only to loopback by default.

The script uses a project-local Maven cache and a public Maven Central mirror.
On macOS it uses the system certificate store, not a custom employer truststore.
It clears inherited Java/Maven option variables and does not load personal Maven
settings. On other platforms, use your normal trusted JDK certificate setup.

Local development uses an H2 database persisted in `data/`, not the original
repository's MySQL `books` database. Sample catalogue stock, prices and cover art
are explicitly illustrative. Do not copy the development database into production.
The older library CRUD routes were replaced; this is not an in-place migration of
an existing `books` database.

For owner access, set `ADMIN_EMAIL` and `ADMIN_PASSWORD` before starting. Use a
unique password of at least 16 characters, at most 72 UTF-8 bytes. The bootstrap
creates an admin only when that email does not exist. It will not promote an
existing customer or reset an existing admin password. Remove the bootstrap
password from deployment configuration after the first successful creation.
There is no default owner password.

Without payment keys, browsing, accounts and seat bookings work. Checkout
reports that payments are unavailable instead of creating fake paid orders.
Test payment flows only with your own Razorpay test account.

## Business rules

Books can be purchased for pickup or courier delivery to serviceable Indian
pincodes. Shipping is a configurable flat fee, not a live carrier quote.
The configured parcel weight and dimensions are a starter assumption; replace
them with measured packing rules before accepting varied parcel sizes.

Rentals are ordered online but collected and returned in store. They are not
shipped nationally. Rent starts when the owner records collection as completed.
Returning all rentals restores rental stock once. The owner can then request
the full deposit refund. Refund IDs mean the provider accepted a request, not
that money has already reached the customer's bank. Late/damage deductions are
not automated.

Fresh flowers and mixed flower/book orders never use the national book courier.
Pickup is always available. To provide local store-runner delivery, explicitly
enable `LOCAL_DELIVERY_ENABLED` and set `FLOWER_PINCODES` to your real service area.
Only enable this after arranging staff, delivery hours and safe flower transport.
The owner records handoff and completion; there is no GPS or local-runner API.

Reading room reservations are free, use Asia/Kolkata time, and can be cancelled
before the slot begins. They do not reserve a specific book.

## Provider setup

Copy `.env.example` to `.env` for Docker Compose and fill it locally. Never commit
it. Java does not automatically source `.env`; export values through your shell
or hosting platform when running outside Compose.

**Razorpay:** set `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` and a separate
`RAZORPAY_WEBHOOK_SECRET`. Enable automatic payment capture and register the
public HTTPS endpoint `/api/payments/webhook` for `payment.captured`. The app
verifies both signatures and the payment's captured status, currency, amount and
order ID. Replayed captures do not duplicate stock changes. Payments arriving
after a released reservation go to `PAYMENT_REVIEW`, not fulfilment.

**Resend:** verify your sending domain, then configure `RESEND_API_KEY` and
`EMAIL_FROM`. `ACCEPTED` means accepted by Resend, not delivered to an inbox.

**Twilio:** configure `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM`.
India messaging registration, sender/template rules and opt-in requirements must
be cleared with the provider. The included generic message is not a DLT-approved
production template. `ACCEPTED` does not mean delivered to a handset.

**Shiprocket:** configure an API bearer token, an existing pickup-location name,
the pickup pincode and actual package measurements. Tokens expire; arrange
rotation. Serviceability is checked before a courier order is accepted.
Shipment creation does **not** allocate an AWB, schedule pickup or track delivery.
Complete those operations in the provider dashboard, then mark the carrier
handoff in the owner desk. Customer-facing tracking URLs and courier webhooks
are not implemented.

External adapters have not been exercised against your live accounts. Verify
each in the provider's test/staging environment before switching to live keys.

## Failures and reconciliation

- An unpaid cancellation or expiry returns inventory once.
- Never ask a customer to pay again solely because their browser closed.
  Check their order, Razorpay payment and signed webhook first.
- `PAYMENT_REVIEW` requires an owner decision and a provider-side refund or
  manual resolution; the application does not automatically fulfil it.
- `REQUESTING` or `REVIEW_REQUIRED` on a notification, shipment or deposit refund
  may mean an external request succeeded but its response was lost. Reconcile
  using the store order ID in the provider dashboard. Do not delete the marker
  and blindly retry.
- Deposit refund requests use a stable Razorpay idempotency key.
- Resend uses a stable email idempotency key. Twilio sends are not blindly retried.
- Paid-order cancellations/full refunds are currently store-assisted in the
  provider dashboard; they are not an automated storefront flow.

## Tests

```sh
# Java integration tests, including stock, rentals, accounts, bookings and HMAC:
sh ./mvnw -s .mvn/public-settings.xml -gs .mvn/public-settings.xml test

# Package before browser tests:
sh ./mvnw -s .mvn/public-settings.xml -gs .mvn/public-settings.xml package
npm ci
npx playwright install chromium
npm test
```

On macOS with a system-managed trust chain, use the same Maven environment
variables as `run-local.sh`. Browser tests start their own Java server on
loopback port 18184 with an in-memory database and test-only owner credentials.
They never connect to payment or messaging providers.

## Deployment and launch gates

This is a working starter application with provider adapters, **not an approved
production launch**. It needs a Java/container host and MySQL. Uploading the
static folder to Netlify alone will not deploy its backend.

`Dockerfile` builds a non-root Java 21 container. `compose.yaml` adds MySQL 8.4
with a named data volume and no public database port. With `.env` configured:

```sh
docker compose up --build -d
```

The production profile disables sample data, requires database credentials and
uses Secure session cookies. Put the app behind your own HTTPS reverse proxy;
plain-HTTP access to the production profile is intentionally unsuitable for login.
The proxy must replace untrusted forwarded headers and apply rate/body limits.
Use one application instance initially: sessions and rate limits are in-process.
Before horizontal scaling, add shared sessions/rate limiting and make reading-slot
creation multi-instance safe.

Before public orders, complete these launch gates:

1. Use a company-owned hosting account, domain and production database with
   tested backups, recovery, monitoring, TLS and provider secret rotation.
2. Verify migrations on your actual MySQL version and perform a restore test.
   Never point the new schema at the original project's `books` database.
3. Configure and test real payment capture, webhooks, repeated callbacks,
   refunds, provider outages, notification delivery and actual courier pickup.
4. Replace sample prices, stock, cover representations, product descriptions,
   packaging assumptions and availability with your actual catalogue.
5. Add a full shop address, phone, support email, legal business details and
   approved tax/GST invoices, shipping, refund, rental, privacy and retention
   policies. The displayed policy text identifies pending owner decisions.
6. Arrange local flower delivery, inventory freshness and substitutions. Complete
   India SMS compliance; confirm consent wording and approved messaging templates.
7. Add email verification, self-service password recovery and a secure owner
   recovery/MFA process before general customer onboarding.
8. Perform a current dependency/vulnerability review and load testing. The
   included tests are not a production security certification.

No live deployment, paid external requests or Git push is performed automatically.
