# PolicyTrace: specification

A platform for managing general liability insurance. Brokers issue, change, correct, renew and cancel policies. Policyholders sign, pay, and see the reason behind every amount.

`BRIEF.md` holds the original requirements. This file holds the decisions. If they conflict, stop and ask.

All items once marked [CONFIRM] were decided on 2026-12-26. `DECISIONS.md` holds the options and reasons.

---

## 1. Principles

1. Money records are never edited or deleted. Mistakes are fixed by adding entries.
2. Every amount can be opened to show its formula, action, person, reason and payment.
3. Each change keeps two dates: when it takes **effect**, and when it was **recorded**.
4. Core workflow first. Extensions only after the debrief scenario passes on the live site.

---

## 2. Roles

| Role | Can do |
|---|---|
| Broker | See all customers. Issue, add coverage, correct dates, cancel, approve refunds, renew, decide claims, view logs, reset demo |
| Policyholder | See only their own policies. Sign, pay, choose the refund card, view statement and documents, report a claim |

Access is checked on the server for every request. Another customer's record returns 404.

---

## 3. Pricing

**Base premium** = sales / 1,000 x rate x limit factor, rounded to the cent.

| Business type | Rate per $1,000 of sales |
|---|---|
| Shop | $3.65 |
| Bakery | $7.30 |
| Restaurant | $14.60 |

| Coverage limit | Factor |
|---|---|
| $1,000,000 | 1.0 |
| $2,000,000 | 1.2 |

Reference case: bakery, $500,000 sales, $1M limit = **$3,650.00** a year.

**Add-ons** have a fixed yearly price.

| Add-on | Yearly price |
|---|---|
| Hired and non-owned auto | $1,825.00 |
| Liquor liability | $1,200.00 |

Rates are fictional. Yearly prices are saved on the policy when it is issued. Later rate changes never affect existing policies or corrections. No taxes or fees. Sales so low that the yearly price is under $0.50 are refused, because Stripe cannot take less.

---

## 4. Money rules

### 4.1 Days and proration
- The end date is not covered: `days = end date - start date`. Jan 1, 2026 to Jan 1, 2027 is 365 days.
- `charge = yearly price x days remaining / days in term`
- Days in term are the actual days, so 366 when the term includes Feb 29.
- Keep full precision while calculating. Round once per charge, to the cent, half up.
- Display as: `$1,825.00 x 200 / 365 days = $1,000.00`
- Every policy runs one year: end date = start date + 1 year. A policy that starts on Feb 29 ends on Mar 1 of the next year, 366 days later.

### 4.2 Ledger entry types

| Type | Sign | Created when |
|---|---|---|
| PREMIUM | + | New policy is signed, one per coverage |
| ENDORSEMENT | + | Added coverage is signed |
| REVERSAL | opposite of the entry it reverses | A correction is made |
| REBILL | + | A correction is made |
| CANCELLATION_CREDIT | - | Policy is cancelled, one per coverage |
| EARLY_CANCELLATION_FEE | + | Customer asked to cancel |

Payments and refunds are separate records, not ledger entries.

`balance = ledger entries - successful payments + successful refunds`

Positive means the customer owes. Negative means the customer has a credit.

### 4.3 Open lines and settlement
- An entry is **open** until it is linked to a successful payment or refund.
- Amount due = sum of open lines, when positive. Credit = the same sum, when negative.
- A payment settles **all** open lines. No partial payments.
- `payment amount = sum of its lines`. `refund amount = -(sum of its lines)`.
- While a payment or refund is in progress, its lines are reserved and cannot be used twice. If it fails or is closed, they are open again.

### 4.4 Date corrections
1. The broker enters a new effective date and a reason, and sees a preview: old charge, new charge, difference.
2. On confirm, in one transaction: save a new coverage version, add a REVERSAL of the latest valid charge, add a REBILL at the new amount, create a document.
3. Corrections can repeat. Always reverse the **latest** charge, never the first.
4. The new date must be inside the policy term. The same date is refused as "no change".
5. The broker can also correct the yearly sales, the business type and the coverage limit. The main price is calculated again: the rate and the limit factor saved on the policy stay, unless the business type or the limit itself is corrected, and then they come from the price list in section 3. The latest valid charge is reversed, and the right amount is charged.
6. The customer's name and email can be corrected too. This changes no money, and signed documents keep the old name.
7. A correction puts everything that depends on the charge right, in the same step. Nothing is left for the broker to fix by hand:

| When the broker corrects | What happens |
|---|---|
| The charge is not paid yet | The customer owes the right amount |
| The charge is paid, and the right one is higher | Only the difference is due |
| The charge is paid, and the right one is lower | The difference is a credit. It reduces the next bill, or the broker refunds it to the card |
| A payment page is open | The page is closed first, and the customer pays the new amount. If they were faster, the payment is recorded first, then the difference is due or a credit |
| A refund waits for a card | The request is closed and calculated again |
| A refund was already sent | It stays, and counts in the new balance |
| The policy is cancelled | The cancellation credit and the fee are calculated again (4.7) |

Payments and refunds that really happened are never changed. The statement shows the old charge, its reversal, the new charge, and every payment and refund, and they always add up to the balance.

Reference case, term Jan 1, 2026 to Jan 1, 2027, $1,825 add-on, already paid:

| Step | Entry | Amount | Open total |
|---|---|---|---|
| Add from Jun 15, paid | ENDORSEMENT, 200 days | +$1,000.00 | $0.00 |
| Correct to Jun 8 | REVERSAL | -$1,000.00 | |
| | REBILL, 207 days | +$1,035.00 | **$35.00 due** |

### 4.5 Credits
- A credit automatically reduces the next bill.
- The broker can approve a refund of the full open credit at any time.
- Any credit left at cancellation is included in the refund.
- Customers cannot request a credit refund in the app. The broker starts it.

### 4.6 Cancellation
- Allowed on any date from policy start to policy end. A reason is required.
- The broker selects who asked: **insurer** or **customer**.
- Credit per coverage = `yearly price x unused days / days in term`, where unused days run from the later of the cancellation date and the coverage's effective date.
- Customer request: a fee of 10% of the rounded credits of coverages that have started, as one line. Started means the effective date is before the cancellation date.
- Cancelled on the start date: full refund, no fee, since nothing has started.
- Unpaid lines are netted. If the result is negative, a refund starts. If positive, the customer still owes it.
- An unsigned or unpaid policy is **withdrawn**, not cancelled. All its charges are reversed.

Reference case, base $3,650 plus add-on $1,825, cancelled Oct 1, 92 unused days:

| Line | Insurer cancels | Customer asks |
|---|---|---|
| Base credit | -$920.00 | -$920.00 |
| Add-on credit | -$460.00 | -$460.00 |
| Early cancellation fee | none | +$138.00 |
| **Refund** | **$1,380.00** | **$1,242.00** |

### 4.7 Corrections after cancellation
- Allowed. The new effective date must be before the cancellation date.
- Recalculate the cancellation credit and fee too. If either changes, reverse and repost it.
- Money due can be paid on a cancelled policy. Money owed to the customer becomes a refund, since there is no next bill.

### 4.8 Refunds
1. The broker cancels or approves a credit refund. Status: `WAITING_FOR_CARD`.
2. The policyholder sees every card they used, with brand and last 4 digits, and picks one for the **full** amount.
3. A card that cannot take the full amount is greyed out with the reason.
4. If only one card was used, it is already selected.
5. If no single card can take the full amount, split it across cards and show the split before confirming.
6. A card with several payments may need several Stripe refunds. The customer sees one total. All Stripe IDs are saved, oldest payment first.
7. If a new ledger entry is added while waiting for a card, the refund request is closed and recalculated.
8. Status: `WAITING_FOR_CARD`, `PROCESSING`, then `SUCCEEDED` or `FAILED`. A request replaced under rule 7 is `CLOSED`. For a split, each Stripe refund has its own status, and only the failed part can be retried.

---

## 5. Life cycle

**Policy:** `AWAITING_SIGNATURE` > `AWAITING_PAYMENT` > `ACTIVE` > `CANCELLED` or `EXPIRED`. Before active, it can become `WITHDRAWN`. An active policy with a future start date shows as "Starts on (date)".

**Added coverage:** `AWAITING_SIGNATURE` > `CONFIRMED`, or `WITHDRAWN`.
- It is charged when signed, and applies from its effective date.
- Payment status does not stop the coverage.

**Documents:** every change creates one: policy, endorsement, correction, cancellation. New policies and added coverage need a signature. Corrections and cancellations do not.

**Start dates:** the broker may enter past dates within the last year, so any scenario can be shown live. Real insurers restrict this. It is recorded as a simplification. A new policy starts at most 90 days ahead.

**Add-ons at issue:** the broker can pick add-ons for a new policy. One signature covers them all.

**Today:** the app uses the real date in US Pacific time. There is no date control.

---

## 6. Architecture

```
Browser
   |
   v
Frontend: Render static site (React)
   |   /api/* forwarded
   v
Backend: Render web service (Spring Boot)
   |          |            |
   v          v            v
Supabase    Stripe      DocuSign
Postgres    sandbox     sandbox
              |
              +--> webhooks go straight to the backend address
```

- One repository: `backend/`, `frontend/`, `docs/`.
- The browser only calls the frontend's own `/api` address, so the login cookie works in all browsers. Prove this on the live site in Milestone 1.

**Backend modules**

| Module | Responsibility |
|---|---|
| `pricing` | Pure calculations. No database, web, or Spring code. Returns an amount and its explanation |
| `policy` | Policies, coverage versions, corrections, cancellation, renewals |
| `ledger` | Entries, open lines, balance, statement |
| `payment` | Payments, refunds, reconciliation. Uses a `PaymentGateway` interface |
| `signing` | Documents and signatures. Uses a `SigningGateway` interface |
| `claim`, `commission` | Extensions |
| `auth`, `integrationlog`, `demo` | Login, log page, reset |

Stripe and DocuSign code stays behind the two interfaces. Tests use fakes.

**Two people saving at once:** every policy change sends the version it was based on. An old version returns 409: "This policy changed since you opened it. Please reload."

---

## 7. Database

Supabase Postgres, schema managed by Flyway, in its own Postgres schema `policytrace`. Money is `numeric(12,2)`. Times are UTC.

| Table | Main columns |
|---|---|
| `users` | id, email, password_hash, role, customer_id |
| `customers` | id, business_name, business_type, annual_sales, contact_email |
| `policies` | id, number, customer_id, status, start_date, end_date, limit_amount, base_annual_price, rate inputs, cancelled_on, cancelled_by, renewed_from_id, version |
| `coverages` | id, policy_id, code, name, annual_price, status |
| `coverage_versions` | id, coverage_id, effective_date, recorded_on, recorded_at, recorded_by, reason, replaces_id |
| `policy_events` | id, policy_id, type, actor_id or actor_service (a tag like `service:stripe`), recorded_on, recorded_at, reason, details |
| `ledger_entries` | id, policy_id, coverage_version_id, event_id, type, amount, reverses_id, calculation (JSON), recorded_on, recorded_at |
| `payments` | id, policy_id, amount, status, stripe_session_id, stripe_payment_intent_id, card_brand, card_last4, card_fingerprint, failure_reason, created_at, completed_at |
| `payment_lines` | payment_id, ledger_entry_id |
| `refunds` | id, policy_id, amount, status, created_at, completed_at |
| `refund_lines` | refund_id, ledger_entry_id |
| `refund_parts` | id, refund_id, payment_id, amount, stripe_refund_id, status |
| `documents` | id, policy_id, event_id, type, title, content |
| `signatures` | id, document_id, status, method (DOCUSIGN, PAPER, DEMO), envelope_id, signed_at |
| `integration_events` | id, service, direction, action, external_id (unique with service for received messages), result, summary, created_at |
| `claims` | id, policy_id, incident_date, description, amount, status, decision_reason |
| `idempotency_keys` | key, user_id, action, first answer, created_at |

- The main cover is the first coverage of every policy. Its date cannot be corrected.
- `recorded_on` is the business date. `recorded_at` is the true time. They differ only in pre-loaded data.
- `calculation` stores yearly price, days, term days, from date, to date, unrounded value, result.

**Database protection**
- A trigger refuses UPDATE, DELETE and TRUNCATE on `ledger_entries`.
- The demo reset is the only exception. It clears demo data with a controlled operation, available only when `DEMO_MODE=true`.

---

## 8. API

All under `/api`. Errors return `{ code, message, fields }`.

| Method and path | Purpose |
|---|---|
| POST `/auth/login`, `/auth/logout`, GET `/auth/me` | Session |
| GET, POST `/customers` | List, create with a login |
| POST `/quotes` | Price preview |
| GET, POST `/policies`, GET `/policies/{id}` | List, issue, detail |
| POST `/policies/{id}/coverages/preview` and `/coverages` | Add coverage |
| POST `/coverages/{id}/corrections/preview` and `/corrections` | Correct a date |
| POST `/policies/{id}/cancellation/preview` and `/cancellation` | Cancel |
| POST `/policies/{id}/withdraw`, `/coverages/{id}/withdraw` | Withdraw before active |
| GET `/policies/{id}/statement`, `/history`, `/documents` | Read |
| GET `/ledger-entries/{id}/explanation` | Side panel content |
| POST `/documents/{id}/sign`, `/refresh-signature`, `/paper-signature` | Signing |
| POST `/policies/{id}/payments`, GET `/payments/{id}` | Start and check a payment |
| POST `/policies/{id}/credit-refund` | Approve a credit refund |
| GET `/refunds/{id}/cards`, POST `/refunds/{id}/confirm` | Choose the card |
| POST `/webhooks/stripe` | Stripe messages |
| GET `/integration-events`, GET `/reconciliation` | Broker evidence |
| POST `/demo/reset` | Broker, demo mode only |
| GET `/health` | Public. Checks the database |
| GET `/metrics/{name}` | Broker. Server memory |

**Safe to repeat:** every POST that changes money needs an `Idempotency-Key` header. The same key returns the first result.

**API documentation:** generated page, plus a short list in the README.

**Login:** email and password, secure HttpOnly cookie, CSRF protection. The Stripe webhook is exempt from CSRF because it is checked by signature. No sign-up. Every policyholder logs in with the same demo password, which is a simplification for reviewers.

---

## 9. Stripe

- Sandbox keys only. The app refuses to start with a live key.
- Payments use Stripe's hosted Checkout page.
- A payment is successful only after a **signed webhook**, or after the backend asks Stripe directly when the customer returns. Never because a page was opened.
- Each webhook message ID is saved once. Repeats are ignored.
- Statuses: `PENDING`, `SUCCEEDED`, `FAILED`, `CLOSED`.
- A declined card shows as a failed attempt with its reason, and the customer can try again.

**Paid twice:** only one payment page is open per policy. If a second payment still arrives, it is refunded at Stripe automatically and shown as `CLOSED` with the reason.

**Amount changes while a payment page is open**
1. Before saving a change, ask Stripe to close the open page.
2. If closed: save the change. The customer sees "Your amount changed. Please pay again."
3. If Stripe says it is already paid: record the payment first, then apply the change. The difference becomes due or a credit.
4. If Stripe cannot be reached: do not save the change. Show a retry message.

**Reconciliation page (after the core workflow):** compares payments and refunds with Stripe by ID and shows the difference. Target: $0.00. Rows that do not match have a "Check with Stripe" button.

---

## 10. DocuSign

- Developer sandbox, JWT authentication. The app calls the REST API directly, without the DocuSign library.
- Signing starts from a button in the app and returns to the app. No real inbox needed.
- The document is one page: customer, coverage, dates, price.
- When the customer returns, or presses Sign again, the backend asks DocuSign for the real status. A "Refresh status" button repeats the check.
- If DocuSign fails: clear error with retry. The broker can record "Signed on paper" with a reason. It is shown in the history and marked as simulated.
- Automatic DocuSign messages only if time remains.

---

## 11. Integration log and evidence

- Broker page: time, service, direction, action, ID, result. No secrets, no card data beyond brand and last 4.
- `docs/evidence/`: screenshots of a successful payment, a declined payment, a refund, a webhook, a signed envelope, and the $0.00 reconciliation.

---

## 12. Screens

**Broker**
1. Policy list: status, customer, amount due
2. New customer and policy, with live price
3. Policy page: coverage, statement, history, documents
4. Add coverage, with preview
5. Correct a date, the yearly sales, the business type or the limit, with before-and-after preview. Correct the customer's name or email
6. Cancel, with refund preview
7. Integration log and reconciliation

**Policyholder**
1. Home: coverage, amount due or credit, Pay, tasks to do (sign, choose card)
2. Statement
3. Sign, pay result, refund card choice

**Explain any amount:** clicking an amount opens a side panel with the formula, effective date, recorded date, who, why, the entry it reverses, and the payment or refund that settled it.

**Customer wording for corrections:** plain sentence first, full lines below.
> Your Hired and non-owned auto coverage started Jun 8, not Jun 15. That is 7 more days: $35.00 due.

**Design**
- Material UI. White background, clear tables, numbers aligned right.
- Cerulean `#29BDAD` and Corinthian pink `#FFA6D9` as accents. Use dark text on both.
- Buttons and links: `#0F7A70` with white text.
- Color is never the only signal. Every status has a word.
- Every screen has loading, empty and error states.
- Policyholder screens work on phones. Broker screens target laptops.
- If the backend is waking up, show "Starting the demo server, this can take about a minute."

---

## 13. Demo data

Loaded at first start and by "Reset demo data". Dates are counted back from today.

| Customer | State | Purpose |
|---|---|---|
| Rosewood Bakery | Active. $3,650 base paid by Visa. $1,825 add-on recorded 3 weeks ago with exactly 200 days left, $1,000 paid by Mastercard | **Debrief scenario.** Correcting one week earlier gives $35.00 due |
| Harbor Books | Active, nearly at its end date | Renewal |
| Maple Street Diner | Awaiting signature | Live signing and payment |
| Juniper Cafe | Active. Liquor liability corrected one week earlier, $23.02 difference paid | A finished correction |
| Corner Flowers | Active. Added coverage corrected to a later date | A $25.00 credit, ready to refund |
| Sunny Side Bakery | Cancelled by the customer, $1,242.00 refunded | A finished cancellation |

- For Rosewood: end date = today + 179 days, start date = one year earlier, add-on effective date = today - 21 days.
- Payments are **real Stripe sandbox payments** created during loading, so refunds work. Stripe shows the day of loading, our statement the date of the story, marked as a demo payment. State this openly.
- Pre-loaded signatures use method `DEMO` and are labeled as simulated.
- The reset deletes everything, also what people added, after a warning. The broker's login stays.
- If Stripe is unavailable, the reset stops and changes nothing.
- One broker login and one login per customer.

---

## 14. Extensions

Part of M8. Ask before starting or dropping any.

1. **Renewals:** from 60 days before the end date, the broker creates the next year's policy. It starts on the old end date, keeps the coverages, uses current rates, and needs a signature and payment.
2. **Commissions:** broker earns 10% of each premium entry, including reversals and credits. None on the cancellation fee. Shown only to the broker.
3. **Claims:** the policyholder reports date, description and amount. The incident date must be inside active coverage. The broker approves or rejects with a reason. No money is paid out.
4. **Removing coverage midway:** creates a credit for unused days.

**Left out on purpose:** double-entry accounting, several brokerages, monthly installments, taxes and fees. Also partial payments, paper check refunds, minimum earned premium.

---

## 15. Tests

**Unit: at least 25 fixed money examples.** Term Jan 1, 2026 to Jan 1, 2027 unless stated. These values have been checked by calculation:

| Case | Expected |
|---|---|
| $1,825, from Jun 15 (200 days) | $1,000.00 |
| $1,825, from Jun 8 (207 days) | $1,035.00 |
| $1,825, from Jun 20 (195 days) | $975.00 |
| $1,825, from Jun 10 (205 days) | $1,025.00 |
| $1,825, from Jan 1 (365 days) | $1,825.00 |
| $1,825, from Dec 31 (1 day) | $5.00 |
| $1,200, from Jun 15 | $657.53 |
| $1,200, from Jun 8 | $680.55, so $23.02 due |
| $1,200, from Jun 20 | $641.10, so $16.43 credit |
| $1,200, from Dec 31 | $3.29 |
| $1,200, term Jun 1, 2027 to Jun 1, 2028 (366 days), from Dec 1, 2027 (183 days) | $600.00 |
| Base prices: shop, bakery, restaurant at $500,000, $1M limit | $1,825 / $3,650 / $7,300 |
| Same at $2M limit | $2,190 / $4,380 / $8,760 |
| Cancel Oct 1, base + $1,825 add-on, insurer | $1,380.00 refund |
| Same, customer asked | $1,242.00 refund |
| Same, insurer, with $35 unpaid | $1,345.00 refund |

**Random rule tests**, in plain JUnit with a fixed seed
- Change a date and change it back: total is unchanged.
- Total charged after any chain of corrections equals the price for the final date.
- A refund never exceeds what was paid.
- Balance always equals open lines plus lines in progress.

**Integration, with a real Postgres:** ledger trigger, version conflict, repeated webhook, repeated request key, payment and correction at the same time, customer cannot see another customer's data.

**Browser:** the full debrief scenario, with fake Stripe and DocuSign. GitHub runs all tests on each push, the browser tests in Chromium only. Firefox and WebKit are run by hand before a release.

---

## 16. Hosting

- All free: Render web service, Render static site, Supabase.
- Backend in Docker. Let Render build it, since the Mac builds ARM images.
- Memory is about 512 MB. Limit the Java heap and check real use in Milestone 1.
- Connect to Supabase through its **session pooler** address, since the direct address uses IPv6. Keep the connection pool small, about 5.
- A free pinger calls the health address every 10 minutes during the review period. The check also runs a small database query, which keeps Supabase active.
- Repository private while building, public at submission after a secret scan of the full history.

---

## 17. Improvement loop

Runs in M8. Measure, pick the item furthest from target with the heaviest score weight, make one change, measure again. Keep it only if that number improved and none got worse. Log each round in `IMPROVEMENTS.md`: before, change, after, kept or undone.

| # | Measure | Target |
|---|---|---|
| 1 | Fixed money examples passing | 100% of 25+ |
| 2 | Amounts on screen that open to an explanation | 100% |
| 3 | Difference between our records and Stripe | $0.00 |
| 4 | Debrief scenario passing in a row | 10 of 10 |
| 5 | Core workflow steps working on the live site | 5 of 5 |
| 6 | Same Stripe message sent 5 times | 1 payment |
| 7 | Real sandbox flows with evidence: pay, fail, refund, sign | 4 of 4 |
| 8 | Time for me to explain any amount aloud | under 30 seconds |
| 9 | Clicks from policy page to corrected date | 4 or fewer |
| 10 | 95% of API calls on the live site, when awake | under 300 ms |
| 11 | Lighthouse accessibility | 95 or more |
| 12 | UI checklist, scored by Claude and confirmed by me | 9 of 10 |

**Stop** when all targets are met, or when I say stop.

---

## 18. Build plan

Work in this order. Stop for approval after each milestone.

| Milestone | Done when |
|---|---|
| **M0** Confirm open items and libraries | All [CONFIRM] items answered in `DECISIONS.md` |
| **M1** Skeleton live | Login works on the live site through `/api`, database connected, memory checked |
| **M2** Pricing and ledger | Fixed examples and random tests pass, trigger refuses edits |
| **M3** Issue, sign, pay | A new policy is signed in DocuSign and paid in Stripe on the live site |
| **M4** Add coverage, correct its date, then the other corrections | Debrief scenario passes live and in the browser test |
| **M5** Cancel and refund | Both reference cancellations give the right refund in Stripe |
| **M6** Statement, explanations, demo data, reset, integration log | A stranger can follow the story |
| **M7** README, video, evidence | Submission checklist complete |
| **M8** Reconciliation, improvement loop, extensions | Only after M7, and only what I approve |

**If behind schedule**, ask me about cutting in this order: claims, commissions, renewals, removing coverage, corrections after cancellation, reconciliation page. Never cut: corrections, traceability, the two integrations.

---

## 19. Libraries to approve at M0

Backend: Spring Web, Security, Data JPA, Validation, Actuator, Flyway, PostgreSQL driver, Stripe Java, springdoc (API page). Tests: JUnit, Testcontainers. The random tests use plain JUnit.

Frontend: React Router, TanStack Query, Material UI. Tests: Vitest, Testing Library, Playwright.
