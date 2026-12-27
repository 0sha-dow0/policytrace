# PolicyTrace

A small platform for managing general liability insurance. **Track 1, Policy administration**, of the Corgi work trial.

- **Brokers** issue policies, add coverage, fix mistakes, cancel and refund.
- **Policyholders** sign, pay, and see the reason behind every amount.

Every amount opens to its formula, its two dates, the person, the reason, and the payment that settled it. Nothing in the money records is ever changed. A mistake is fixed by adding entries.

**Live: https://policytrace-web.onrender.com** (free hosting, so the first visit may take about a minute to wake up)

All customers and amounts are made up. Only sandbox keys are used, and no real money moves.

## Log in

| Role | Email | What you find |
|---|---|---|
| Broker | `broker@policytrace.example` | All policies, the integration log, the comparison with Stripe, the demo reset |
| Policyholder | `owner@rosewoodbakery.example` | **The debrief scenario** |
| Policyholder | `owner@harborbooks.example` | A policy that ends about 30 days after the data was loaded |
| Policyholder | `owner@maplestreet.example` | A new policy to sign in DocuSign, then pay $7,300.00 |
| Policyholder | `owner@junipercafe.example` | A finished correction, with the $23.02 difference paid |
| Policyholder | `owner@cornerflowers.example` | A $25.00 credit that the broker can refund |
| Policyholder | `owner@sunnysidebakery.example` | A cancelled policy, with $1,242.00 refunded |

The two passwords, one for the broker and one for all policyholders, are in the submission form.

To see both roles at once, use a private window for the second one. Everyone shares this demo. **Reset demo data** on the broker's policy list brings the ready-made customers back. It deletes everything that people added.

## The debrief scenario

A customer has paid for a policy and an added coverage. Then the broker learns that the coverage started one week earlier.

1. Log in as the broker and open the policy of **Rosewood Bakery**. The statement shows $3,650.00 paid by Visa, and $1,000.00 for Hired and non-owned auto paid by Mastercard. Balance: $0.00.
2. Under Coverage, press **Correct date** next to Hired and non-owned auto. Enter the date one week before the one shown.
3. The preview shows the old charge, the new charge, and what the customer will read:

   | | Formula | Amount |
   |---|---|---|
   | Charged now | $1,825.00 x 200 / 365 days | $1,000.00 |
   | Corrected charge | $1,825.00 x 207 / 365 days | $1,035.00 |
   | **Difference, due afterwards** | | **$35.00** |

4. Give a reason and confirm. The statement keeps all three lines: the original charge of $1,000.00, its reversal of -$1,000.00, and the corrected charge of $1,035.00.
5. Log in as `owner@rosewoodbakery.example`. The page says in one sentence what changed, and shows $35.00 due. Press **Pay $35.00** and use card `4242 4242 4242 4242`, any future date and any CVC. The balance is $0.00 again. To see a declined card, use `4000 0000 0000 0002`.
6. Click any amount with a dotted line to see how it came about.

Any other date works too. From the starting point above:

| New start date | Days | New charge | Result |
|---|---|---|---|
| 2 weeks earlier | 214 | $1,070.00 | $70.00 due |
| 1 week later | 193 | $965.00 | $35.00 credit |
| First day of the policy | 365 | $1,825.00 | $825.00 due |
| Before the policy starts | | | Refused, with the allowed dates |
| The same date | | | Cannot be confirmed, since nothing would change |

## See that the money is right

As the broker, open **Compare with Stripe** in the header. The app asks Stripe about each payment and refund by its id, and shows both amounts next to each other. The difference should be $0.00. If a message from Stripe got lost, the row does not match, and **Check with Stripe** asks again and saves the answer. A refund that Stripe never received is sent then. The button never changes a charge.

**Integration log**, next to it, lists the messages to and from Stripe and DocuSign, and one line for each comparison. Logs from both services are also in [`docs/evidence/`](docs/evidence/README.md).

## What is live and what is simulated

| Part | Status |
|---|---|
| Stripe payments, declined cards, refunds, webhooks | **Live** in the Stripe sandbox. A payment counts only after Stripe's signed message, or after the app asked Stripe |
| DocuSign signatures | **Live** in the DocuSign developer sandbox. The app asks DocuSign for the real status |
| Ready-made payments and refunds | Real sandbox transactions, made with Stripe's test cards without the payment page. The statement shows the date of the story and says "Demo payment". Stripe shows the day the data was loaded |
| Ready-made signatures | **Simulated**, shown as "Signed (demo)" |
| "Signed on paper", recorded by the broker | **Simulated**. No paper is checked. For when DocuSign does not work |
| Policyholder logins | **Simplified**. All policyholders share one demo password. A real product must never do this |
| Emails | None are sent. Signing starts from a button in the app |
| Customers, prices, coverage | Made up. No real insurance |

## Money rules

Examples use a policy from Jan 1, 2026 to Jan 1, 2027, unless stated.

**Yearly price** = sales / 1,000 x rate x limit factor. The rate per $1,000 is $3.65 for a shop, $7.30 for a bakery and $14.60 for a restaurant. The factor is 1.0 for a $1M limit and 1.2 for $2M. Hired and non-owned auto costs $1,825.00 a year, and Liquor liability $1,200.00.
> Bakery, $500,000 sales, $1M limit: $500,000.00 / 1,000 x $7.30 x 1.0 = **$3,650.00**

**Part of a year** = yearly price x days left / days in the term. The end date is not covered. A term with Feb 29 has 366 days.
> Auto from Jun 15: $1,825.00 x 200 / 365 = **$1,000.00**

**Rounding:** each charge is rounded once, to the cent, half up. The unrounded value is saved with it.
> Liquor liability for 200 days is $657.5342..., so **$657.53**. For 207 days it is $680.5479..., so **$680.55**. The difference is $23.02.

**Corrections:** the latest valid charge is reversed, then the right amount is charged. The broker can correct the start date of an added coverage, the sales, the business type and the limit. The saved rates stay, unless the type or the limit itself was wrong. A customer's name or email can be corrected too, which changes no money.
> $1,000.00 paid, start corrected from Jun 15 to Jun 8: -$1,000.00 + $1,035.00 = **$35.00 due**

**Credits:** if the right charge is lower, the difference lowers the next bill, or the broker refunds it.
> Corrected from Jun 15 to Jun 20: $975.00 - $1,000.00 = **$25.00 credit**

**Cancelling:** the unused days of each coverage are credited. If the customer asked, a fee is kept: 10% of the credits of coverages that have already started. If the insurer asked, there is no fee. Cancelled on the first day, everything goes back.

| Cancelled on Oct 1, 92 unused days | Insurer asked | Customer asked |
|---|---|---|
| $3,650.00 x 92 / 365 | -$920.00 | -$920.00 |
| $1,825.00 x 92 / 365 | -$460.00 | -$460.00 |
| Fee, 10% x $1,380.00 | none | +$138.00 |
| **Refund** | **$1,380.00** | **$1,242.00** |

**Correcting a cancelled policy** calculates the credit and the fee again.
> The customer above got $1,242.00 back. Then the sales are corrected from $500,000 to $600,000. The charge goes up by $730.00, the credit by $184.00 and the fee by $18.40: $730.00 - $184.00 + $18.40 = **$564.40 due**

**Refunds** go to one card that the customer picks. A card never gets back more than was paid with it. Only if no single card can take it all, the refund is split.
> $1,825.00 paid by Visa and $1,825.00 by Mastercard, all of it refunded: **$1,825.00 to each**

**Under $0.50:** Stripe cannot take so little, so the amount is added to the next payment. On a cancelled policy it stays open, and the customer does not need to do anything.
> A shop's sales are corrected from $500,000 to $500,100: **$0.37 due**, not payable yet

## How it is built

```mermaid
flowchart LR
  Browser --> Web["React site<br>(Render)"]
  Web -- "/api" --> App["Spring Boot app<br>(Render)"]
  App --> DB[("Postgres<br>(Supabase)")]
  App -- PaymentGateway --> Stripe["Stripe sandbox"]
  App -- SigningGateway --> DocuSign["DocuSign sandbox"]
  Stripe -- "signed messages" --> App
```

Java 21, Spring Boot, Flyway, React, TypeScript and Material UI. One application, no microservices.

- **Entries are never changed.** Database triggers refuse to update, delete or empty the ledger. The one exception is the demo reset, which empties the whole table.
- **Two dates.** Each change keeps when it takes effect and when it was recorded.
- **The calculation is saved with each entry:** price, days, dates, unrounded value and result.
- **Pricing is pure.** The `pricing` module has no database or web code, so the build fails if someone adds any.
- **One change at a time.** Every change to a policy locks it first. A change based on an old page is refused, and repeating a request does nothing twice.
- **Save, ask, save.** The app saves its intention, asks Stripe without holding the database, then saves the answer. If it stops in between, the next visit or Stripe's next message finishes the job.
- **Gateways with fakes.** Stripe and DocuSign sit behind two interfaces. The tests use fakes, which can never be part of the deployed app.

**Tests:** 920 backend tests, 333 frontend tests and 19 browser tests, which pass in Chromium, Firefox and WebKit. They cover fixed money examples, 2,000 random policy histories for each main money rule, a real Postgres, clicks at the same moment, and the whole debrief in a browser. GitHub runs them on each push, and only a green version goes live.

## Run it on a Mac

You need Java 21, Node 24 or newer, and Docker running. Ports 8080 and 5173 must be free.

**With fakes.** No account or setting is needed. The database is new at each start. Instead of the pages of Stripe and DocuSign, simple pages open with buttons such as **Pay**, **Decline card** and **Sign**.

```bash
# Terminal 1
cd backend && ./mvnw -pl app -am spring-boot:test-run

# Terminal 2
cd frontend && npm ci && npm run dev
```

Open http://localhost:5173. The local passwords are in the comment of [`FakePolicyTrace.java`](backend/app/src/test/java/com/policytrace/fake/FakePolicyTrace.java).

**With the real sandboxes.** You need your own Stripe sandbox and DocuSign developer account.

1. Start a database: `docker run -d --name policytrace-db -e POSTGRES_PASSWORD=choose-one -p 5432:5432 postgres:17-alpine`
2. `cp .env.example .env` and fill it in. For this database, use `DATABASE_URL=jdbc:postgresql://localhost:5432/postgres` and `DATABASE_USERNAME=postgres`.
3. DocuSign: create an app with an RSA key and allow it once for your user (JWT login). `base64 -i your-key-file` gives `DOCUSIGN_PRIVATE_KEY_BASE64`.
4. Stripe: run `stripe listen --forward-to localhost:8080/api/webhooks/stripe`. It prints the `STRIPE_WEBHOOK_SECRET`.
5. Start the backend, and the frontend as above:

```bash
cd backend && set -a && source ../.env && set +a && ./mvnw -pl app -am spring-boot:run
```

**Tests**

```bash
cd backend && ./mvnw -B verify
cd frontend && npm test
cd frontend && npx playwright install chromium && npm run e2e -- --project=chromium
cd frontend && npm run e2e -- --project=reset --no-deps
```

The browser tests need the version with fakes running. The last command tests the demo reset, which deletes all data of that version. Set `DEMO_BROKER_PASSWORD` and `DEMO_POLICYHOLDER_PASSWORD` to the same values in both terminals first.

## Trade-offs and limits

**One choice about what to leave out: partial payments and monthly installments.** A payment always settles everything that is open. So each line of the statement is settled by exactly one payment or refund, and "what did this payment pay for?" always has a clear answer. With partial payments, we would need rules for which line gets which dollar, and every explanation would be harder to follow.

**Also left out on purpose:** double-entry accounting, several brokerages, taxes, a minimum premium that is always kept, and refunds by paper check.

**Simplified**
- Brokers can enter start dates up to one year back, so any case can be shown live. Real insurers restrict this.
- Every policy runs exactly one year. There is one insurance product with two possible add-ons.
- "Today" is the date in US Pacific time. The app has no date control.

**Known limits**
- If one part of a split refund keeps failing, other changes to that policy's charges wait until it is solved.
- Someone with full rights on the database could remove the ledger's protection.
- Logins are kept in the server's memory, so a restart logs everyone out.
- DocuSign sends the app no messages. The app asks when the customer comes back or presses Sign, or when the broker presses **Refresh signature**.

**What comes next:** renewals, broker commissions, claims, and removing a coverage midway. For real use: a password for each customer, and a database user for the app that cannot touch the ledger's protection.

## API

Nearly all calls are described at [`/api/docs`](https://policytrace-web.onrender.com/api/docs), a generated page. The main ones, all under `/api`:

| Call | Purpose |
|---|---|
| `POST /auth/login`, `POST /auth/logout`, `GET /auth/me` | Session |
| `GET, POST /customers`, `POST /customers/{id}/corrections` | Customers |
| `POST /quotes`, `GET, POST /policies`, `GET /policies/{id}` | Price, issue, read |
| `POST /policies/{id}/coverages` | Add coverage |
| `POST /coverages/{id}/corrections` | Correct a start date |
| `POST /policies/{id}/price-corrections` | Correct sales, type or limit |
| `POST /policies/{id}/cancellation`, `/withdraw`, `/credit-refund` | Cancel, withdraw, refund a credit |
| `GET /policies/{id}/statement`, `/history`, `/documents` | Read |
| `GET /ledger-entries/{id}/explanation` | Why this amount |
| `POST /documents/{id}/sign`, `/refresh-signature`, `/paper-signature` | Sign |
| `POST /policies/{id}/payments`, `GET /payments/{id}` | Pay |
| `GET /refunds/{id}`, `GET /refunds/{id}/cards`, `POST /refunds/{id}/confirm`, `/retry` | Refund to a card |
| `POST /webhooks/stripe` | Messages from Stripe, checked by signature |
| `GET /integration-events`, `POST /demo/reset` | Broker: log and reset |
| `GET /reconciliation`, `POST /reconciliation/check` | Broker: compare with Stripe, ask again about one record |
| `GET /health` | Health, with a database check |

Adding coverage, correcting and cancelling each have a `/preview` that changes nothing. Changes to a policy or its money need an `Idempotency-Key` header, so a repeated request does nothing twice. Another customer's record answers 404.

## How AI was used

The code was written with Claude Code (Claude Opus 5.6). An orchestrator session wrote a [contract](docs/contracts/) for each stage, building agents worked in parallel in separate Git worktrees, and an independent reviewer agent checked the merged result. The owner made the decisions. Each one is in [`DECISIONS.md`](DECISIONS.md) with its options and reason.

What AI got wrong, and how it was caught:

- **The ledger accepted the same cancellation twice**, so credits could have counted twice. The reviewer found it. Now a second credit or fee is refused (commit `3476b60`).
- **Login tests passed only because of the order they ran in.** GitHub ran them in another order, and they failed. Now they log in for real, and the order is the same everywhere (commits `e1d2bb9` and `3e20e5b`).
- **The assistant once pushed while two GitHub jobs had failed.** It was found right after, and the deploy was stopped.

## Safety

- The app does not start with a live Stripe key. The DocuSign sandbox addresses are fixed in the code.
- Secrets are only in files that Git ignores and in Render's settings. `.env.example` holds none. The tests on GitHub use made-up keys.
- Card numbers are typed only on Stripe's page. The app keeps the brand, the last 4 digits, and Stripe's fingerprint of the card.

## More

[`DECISIONS.md`](DECISIONS.md): dated decisions. [`SPEC.md`](SPEC.md): rules and plan. [`docs/evidence/`](docs/evidence/): proof from Stripe and DocuSign.
