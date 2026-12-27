# Decision log

Newest first. Each entry: decision, options considered, reason.

## 2026-12-27: What is added after the core milestones (SPEC 18, M8)

- **Decision:** Only the page that compares our payments and refunds with Stripe. Renewals, claims, commissions and removing a coverage are not built.
- **Options considered:** Only this page; also some of the extensions; nothing.
- **Reason:** Owner's decision. It is small, SPEC asks for it, and it proves on the live site that the money is right.

## 2026-12-27: Browser tests before submission

- **Decision:** The full run in Chromium, Firefox and WebKit happens now, together with one full run against the real Stripe and DocuSign sandboxes.
- **Options considered:** Now; later.
- **Reason:** Owner's decision.

## 2026-12-27: How reviewers get the passwords

- **Decision:** Only in the submission form. The README says so and holds no password.
- **Options considered:** In the README; only in the submission form.
- **Reason:** Owner's decision. The repository becomes public, and only reviewers should get in.

## 2026-12-27: The choice to leave out partial payments

- **Decision:** No partial payments and no monthly installments. This is the choice to explain in the debrief.
- **Options considered:** Partial payments; double-entry accounting; a minimum premium. All three are left out.
- **Reason:** A payment settles everything that is open, so each line is settled by exactly one payment or refund. That keeps every amount easy to trace and to explain.

## 2026-12-27: Milestones 6 and 7 together

- **Decision:** Explanations, history, demo data, integration log, README and evidence are built together, with one review and one deploy.
- **Options considered:** Together; separately.
- **Reason:** Owner's decision, for pace.

## 2026-12-27: Ready-made data (SPEC 13)

- **Decision:** Six customers instead of three. The three from SPEC, plus one corrected and paid, one with a credit waiting, and one cancelled with its refund done. New data can be added next to it at any time.
- **Options considered:** Six; only the three.
- **Reason:** Owner's decision. Reviewers see every situation without doing anything.

## 2026-12-27: What the demo reset deletes (SPEC 7 and 13)

- **Decision:** Everything, also customers and policies that people added. A dialog warns first.
- **Options considered:** Delete everything; keep what people added.
- **Reason:** Each reviewer starts clean.

## 2026-12-27: Dates of ready-made payments (SPEC 13)

- **Decision:** Our statement shows the date of the story and marks the payment as a demo payment. Stripe shows the day of loading. The README says so.
- **Options considered:** The date of the story; the day of loading.
- **Reason:** An old policy must not look as if it was paid today.

## 2026-12-26: Preview of a correction after cancelling (SPEC 4.7)

- **Decision:** The preview shows each part: what was open before, the corrected charge, and the change in the cancellation credit and fee.
- **Options considered:** Show each part; show only the total.
- **Reason:** The broker must be able to explain the total before confirming.

## 2026-12-26: A few cents left on a cancelled policy (SPEC 4.6)

- **Decision:** An amount under $0.50 stays open. The page says that it is too small to pay by card and that the customer does not need to do anything.
- **Options considered:** Keep it open; show it as not collected.
- **Reason:** The books stay exact, and no new status is needed.

## 2026-12-26: Correcting a policy that has ended (SPEC 4.4)

- **Decision:** The broker can still correct it.
- **Options considered:** Yes; no.
- **Reason:** Mistakes are often found late, and the money must still be right.

## 2026-12-26: A refund that failed on a cancelled policy (SPEC 4.5 and 4.8)

- **Decision:** The broker can start a new refund, and the customer can choose another card.
- **Options considered:** Yes; only try again on the same card.
- **Reason:** Otherwise the customer's money is stuck.

## 2026-12-26: A split refund with one part that keeps failing (SPEC 4.8)

- **Decision:** Other changes to that policy's charges wait until it is solved. This is a known limit and goes into the README.
- **Options considered:** Accept it for now; allow changes meanwhile.
- **Reason:** Very rare, and it keeps the money safe.

## 2026-12-26: Faster pace

- **Decision:** Milestones 4 and 5 are built together: one contract, one round of questions, one review, one deploy. The reviewer still checks fixes for real defects. Firefox and WebKit are tested once before submission.
- **Options considered:** Combine 4 and 5; combine 4, 5 and 6; keep each milestone with one review.
- **Reason:** Owner's decision. Most of the time went into separate rounds.

## 2026-12-26: Amounts too small for a card (SPEC 4.3 and 9)

- **Decision:** An amount due under $0.50 is added to the next payment. The page says that it is too small to pay by card.
- **Options considered:** Add it to the next bill; let the broker write it off.
- **Reason:** Stripe refuses payments under $0.50. Nothing is lost and no new entry type is needed.

## 2026-12-26: Refund to one card, split only when unavoidable (SPEC 4.8)

- **Decision:** The customer picks one card for the full amount. Only when no single card can take it, because Stripe never returns more than that card paid, the refund is split. If one part fails, the refund stays in progress and only that part is sent again.
- **Options considered:** Split only when unavoidable; never split.
- **Reason:** Owner's decision, as in SPEC 4.8.

## 2026-12-26: A correction puts payments and refunds right too (SPEC 4.4)

- **Decision:** When the broker corrects a charge, everything that depends on it follows in the same step: what is due, credits, open payment pages, waiting refunds, and a cancellation's credit and fee. Payments and refunds that really happened stay as they are. Each case is a test in Milestone 4 or 5.
- **Options considered:** Everything follows automatically; the broker adjusts payments and refunds by hand.
- **Reason:** Owner's requirement. All records about one charge must always agree.

## 2026-12-26: Fixing wrong entries (extends SPEC 4.4, 8 and 12)

- **Decision:** On a signed or active policy, the broker can fix the start date of an added coverage, the yearly sales or business type, the coverage limit, and the customer's name or email. The broker types the right value in a form. The old charge is never overwritten: the app reverses it and charges the right amount, and both stay visible. Name and email involve no money, and signed documents keep the old name.
- **Options considered:** Correct in a form and keep the old entry; overwrite the old entry. Only the start date, as in SPEC; the three others as well.
- **Reason:** Owner's decision. Brokers make other mistakes than dates. The brief asks that the original charge and the correction both stay visible.
- **When:** Milestone 4, after the debrief scenario works.

## 2026-12-26: No database lock on payment amounts

- **Decision:** The amount of a saved payment is protected in Java, not by a database trigger. The ledger keeps its protection.
- **Options considered:** A trigger like the one on the ledger; Java only.
- **Reason:** Owner's decision. A payment is what Stripe took, so it is not edited. Mistakes are fixed on the charges.

## 2026-12-26: Amount in the policy list (SPEC 12)

- **Decision:** The list shows everything that is still unpaid, also while a payment page is open.
- **Options considered:** The amount with "payment started"; only the amount.
- **Reason:** Owner's decision. $0.00 was misleading while the full amount was unpaid.

## 2026-12-26: Who gets the payment link (SPEC 2 and 9)

- **Decision:** Only the policyholder. The broker sees that a payment has started, without a link.
- **Options considered:** Only the policyholder; both.
- **Reason:** A broker cannot pay for a customer.

## 2026-12-26: Stripe's amount must always be ours (SPEC 9)

- **Decision:** A different amount must be impossible. The amount Stripe puts on a new payment page is compared with ours before the customer sees it. If they differ, the page is closed and nothing can be paid. If Stripe still reports another amount for a payment, nothing is saved and an error is shown.
- **Options considered:** Only refuse to save it; send the money back automatically; prevent it before paying.
- **Reason:** Owner's decision. A wrong amount would be a very serious bug.

## 2026-12-26: Signature of a withdrawn policy (SPEC 5)

- **Decision:** A signed document stays signed, with its date, when the policy is withdrawn. Only unsigned documents become closed.
- **Options considered:** Keep it signed; close every document.
- **Reason:** It is true. The policy itself says Withdrawn.

## 2026-12-26: Paper signature while DocuSign is open (SPEC 10)

- **Decision:** The open DocuSign request is left alone. It never counts.
- **Options considered:** Leave it; cancel it.
- **Reason:** Paper is for when DocuSign is down. The broker should not have to wait for it.

## 2026-12-26: DocuSign's "I agree" box in tests

- **Decision:** Claude may tick it in sandbox tests, for made-up customers only. All other terms and "Allow" clicks stay with the owner.
- **Options considered:** Allow it in the sandbox; the owner does it each time.
- **Reason:** The whole story can be tested without waiting. The integrations builder had already ticked it in its own test on this day, before this was asked.

## 2026-12-26: Smallest yearly price (SPEC 3)

- **Decision:** A main yearly price under $0.50 is refused with "These sales are too low to price." This replaces the $0.00 rule.
- **Options considered:** Refuse at the quote; explain it when paying.
- **Reason:** Stripe refuses payments under $0.50. Nobody should get a policy they cannot pay for.

## 2026-12-26: Yearly total on the policy page (SPEC 8 and 12)

- **Decision:** The policy answer has one more field, the yearly total of all coverages.
- **Options considered:** Add it; leave it to the document.
- **Reason:** Customers see what they are about to sign for. The browser never calculates money.

## 2026-12-26: Signed, but the tab was closed (SPEC 10)

- **Decision:** Pressing Sign asks DocuSign first. If the document is already signed, the signature is saved and the customer goes on to paying.
- **Options considered:** Check when Sign is pressed; an extra "check again" button; leave it to the broker.
- **Reason:** The customer is never stuck, and there is no new button.

## 2026-12-26: Test cards shown next to Pay (SPEC 12)

- **Decision:** The page names a card that works and one that is declined.
- **Options considered:** Both; only the working card.
- **Reason:** Reviewers can try a declined payment themselves.

## 2026-12-26: Password of a new customer (SPEC 8)

- **Decision:** Every policyholder logs in with the same demo password. It is labeled as a simplification.
- **Options considered:** The app makes one and shows it once; the broker types one; one demo password for all.
- **Reason:** Owner's decision. Simplest for reviewers. All data is made up. Anyone with one login could open another customer's, which a real product must not allow.

## 2026-12-26: Add-ons on a new policy (SPEC 5 and 12)

- **Decision:** The broker can pick add-ons while issuing a policy. One signature covers all, with one PREMIUM entry for each coverage.
- **Options considered:** Main cover only; add-ons at issue.
- **Reason:** Owner's decision. More realistic.

## 2026-12-26: Latest start date (SPEC 5)

- **Decision:** A new policy starts at most 90 days ahead.
- **Options considered:** 90 days; one year; no limit.
- **Reason:** Close to real insurance practice, and it catches typing mistakes in the year.

## 2026-12-26: A customer pays twice (SPEC 9)

- **Decision:** Only one payment page is open per policy. If a second payment still arrives, it is refunded at Stripe automatically and shown as closed, with the reason.
- **Options considered:** Refund automatically; flag it for the broker; keep it as a credit.
- **Reason:** The customer gets the money back without waiting for anyone. No new ledger entry type.

## 2026-12-26: Remembering request keys (SPEC 8)

- **Decision:** A new table `idempotency_keys` with key, user, action, first answer and time.
- **Options considered:** A table; server memory.
- **Reason:** It works after the free server sleeps, and with two requests at the same moment.

## 2026-12-26: Stripe webhook on the live site (SPEC 9)

- **Decision:** Create one sandbox webhook to `policytrace-api.onrender.com/api/webhooks/stripe`, and add the Stripe and DocuSign settings to `policytrace-api` on Render.
- **Options considered:** Now; later.
- **Reason:** Stripe's signed message is how a payment is confirmed. Free.

## 2026-12-26: Test locally, not on Render

- **Decision:** All tests run on the owner's Mac and on GitHub, including runs against the real Stripe and DocuSign sandboxes. Render gets only finished versions. There, only health and version are checked.
- **Options considered:** Test on the live site after each deploy; test locally only.
- **Reason:** Owner's decision. Free deploys and server hours are limited.

## 2026-12-26: As few deploys as possible

- **Decision:** Deploy only when something must go live. One push to `main` for each milestone, as one merge commit that holds all its changes. Render's filters stay, and both live versions are checked by hand after each deploy.
- **Options considered:** Always deploy both parts; keep the filters and check by hand.
- **Reason:** Owner's decision. The free plan has a limited number of build minutes. Render looks only at the last commit of a push, and skipped the website once because of that.

## 2026-12-26: Who is behind an automatic event (SPEC 7)

- **Decision:** An event done by a service carries a service tag, such as `service:stripe`, in a new column `actor_service` on `policy_events`. `service:policytrace` marks what the app does by itself, such as a policy that expires. Every event has either a person or a service, never both and never neither.
- **Options considered:** A service tag; leave the person empty and show "System"; record the policyholder; a special system user.
- **Reason:** Owner's decision. The history shows exactly which service acted, and never claims that a person did something they did not do.

## 2026-12-26: One replacement for each coverage version (SPEC 7)

- **Decision:** The database refuses two versions that replace the same version.
- **Options considered:** Refuse in the database; trust the Java lock.
- **Reason:** The date history of a coverage is always one straight line.

## 2026-12-26: Early cancellation fee counts only started cover (changes SPEC 4.6)

- **Decision:** The 10% fee is taken from the credits of coverages that have started, meaning the effective date is before the cancellation date. An add-on that never started is credited in full, without a fee.
- **Options considered:** Only started cover; all unused premium, as SPEC 4.6 says.
- **Reason:** Owner's decision. Kinder to the customer: no fee for cover they never had. The rule "no fee when cancelled on the start date" now follows from it. Both SPEC reference cases stay the same.
- **Example:** Base $3,650.00, add-on $1,825.00 from Jun 15 not yet paid, customer cancels on Mar 1. Fee $306.00 and refund $2,754.00, instead of $406.00 and $2,654.00.

## 2026-12-26: A policy that starts on Feb 29 (SPEC 4.1)

- **Decision:** It ends on Mar 1 of the next year, so the term is 366 days.
- **Options considered:** Mar 1; Feb 28; refuse Feb 29 as a start date.
- **Reason:** Owner's decision. The term includes Feb 29, and SPEC 4.1 gives such a term 366 days.

## 2026-12-26: Sales too low to price (SPEC 3)

- **Decision:** A yearly price that rounds to $0.00 is refused with "These sales are too low to price."
- **Options considered:** Refuse; a minimum yearly price; a minimum sales amount.
- **Reason:** No new number to invent. SPEC leaves minimum premiums out on purpose.

## 2026-12-26: Times on payments and refunds (SPEC 7)

- **Decision:** Add `created_at` and `completed_at` to `payments` and `refunds`.
- **Options considered:** Two columns on each table; take the time from policy events.
- **Reason:** The statement must show when money was started and when it arrived.

## 2026-12-26: More database checks (SPEC 7)

- **Decision:** The database refuses payment and refund amounts that are not above zero, an end date that is not after the start date, a cancel date without who cancelled, and unknown business types. That a reversal is the exact opposite of its entry is checked in Java only.
- **Options considered:** Add the four checks or keep them in Java; a second trigger for reversals or Java only.
- **Reason:** Wrong rows are stopped even if the Java code has a bug. Only one class writes to the ledger, so a second trigger is not worth explaining.

## 2026-12-26: Early cancellation fee (SPEC 4.6)

- **Decision:** The 10% fee is calculated from the sum of the rounded credits, then rounded once.
- **Options considered:** The rounded credits; the exact amounts before rounding.
- **Reason:** Anyone can check the fee by hand from the numbers on screen. The two ways can differ by a cent.

## 2026-12-26: Random rule tests without jqwik (SPEC 15 and 19)

- **Decision:** Write the random tests in plain JUnit with a fixed seed. Remove jqwik from the approved libraries.
- **Options considered:** Plain JUnit; jqwik 1.10.
- **Reason:** jqwik works on JUnit 6, but its author does not want AI coding agents to use it. One library less. We lose the automatic search for the smallest failing case.

## 2026-12-26: Business date

- **Decision:** "Today" is the date in US Pacific time. Exact times are stored in UTC.
- **Options considered:** US Pacific; UTC.
- **Reason:** Dates match the calendar of the reviewers in San Francisco. In UTC, the app would show tomorrow's date from late afternoon.

## 2026-12-26: Main cover as the first coverage (SPEC 7)

- **Decision:** The general liability cover is the first row in `coverages`. Its date cannot be corrected, since it starts with the policy.
- **Options considered:** A row in `coverages`; only a price on the policy.
- **Reason:** Every charge and credit points to a coverage and is explained the same way. The yearly price is copied once at issue, so it is stored in two places.

## 2026-12-26: Refund status CLOSED (SPEC 4.8)

- **Decision:** Add `CLOSED` to the refund statuses, for a request that is replaced because a new entry arrived.
- **Options considered:** Add `CLOSED`; use `FAILED`.
- **Reason:** SPEC 4.8 closes such a request but has no status for it. Payments already use the same word.

## 2026-12-26: Protection of money records (SPEC 7)

- **Decision:** The database refuses UPDATE, DELETE and also TRUNCATE on `ledger_entries`. The demo reset gets one controlled exception in Milestone 6.
- **Options considered:** Block all three; only UPDATE and DELETE.
- **Reason:** TRUNCATE empties a table and goes around the other two protections.

## 2026-12-26: Code reaches main only when GitHub is green

- **Decision:** Work is pushed to a branch first. It goes to `main` only after all GitHub tests pass there.
- **Options considered:** This rule; pushing to `main` directly.
- **Reason:** `main` deploys itself to the live site.

## 2026-12-26: Browser tests on GitHub (SPEC 15)

- **Decision:** GitHub runs the browser tests on each push, in Chromium only. Firefox and WebKit are run by hand before a release.
- **Options considered:** Now in Chromium; in Milestone 4; now in all three browsers.
- **Reason:** Every deploy is guarded by a real browser login, without using too many of the free GitHub minutes.

## 2026-12-26: Remove CsrfCookieFilter

- **Decision:** Delete the class. Spring Security already sets the cookie by itself.
- **Options considered:** Delete it; keep it.
- **Reason:** Found by the reviewer, with proof. Less code to explain.

## 2026-12-26: Going live on free hosting

- **Decision:** Create the private GitHub repository `policytrace`, and the free Render services `policytrace-api` and `policytrace-web`. After the first deploy, later pushes deploy by themselves when the GitHub tests pass. A start of a few minutes is acceptable. Memory is read once after the deploy and not tuned further for now.
- **Options considered:** Push now or after the review; automatic or manual later deploys; stop before Render.
- **Reason:** Owner's decision. The free plan is good enough for a demo.

## 2026-12-26: Render health check

- **Decision:** Render checks `/api/health`, which includes the database. A database outage of about a minute restarts the backend and logs everyone out.
- **Options considered:** Keep `/api/health`; add a second address without the database check.
- **Reason:** Simplest, and the app cannot do anything without its database.

## 2026-12-26: Login while the server wakes up

- **Decision:** A login waits up to 90 seconds. After that, the page waits for the server and asks the person to log in again.
- **Options considered:** 30 seconds; 90 seconds; 3 minutes.
- **Reason:** Waking takes about a minute, so the login can still go through.

## 2026-12-26: Way of working

- **Decision:** For every milestone, an orchestrator fixes a shared contract, three building subagents work in parallel in separate git worktrees, and a separate reviewer checks the merged result, with at most 3 feedback loops. All on Opus 5.6. Details in `CLAUDE.md`.
- **Options considered:** This; one session doing everything.
- **Reason:** Owner's decision.

## 2026-12-26: Node version

- **Decision:** Render and GitHub build the frontend with Node 24.
- **Options considered:** Node 24; Node 25, the same as the owner's Mac.
- **Reason:** Node 24 has long-term support. Node 25 no longer gets security fixes.

## 2026-12-26: Frontend helper packages

- **Decision:** Add `@vitejs/plugin-react`, `@types/react`, `@types/react-dom`, `@types/node` and `@testing-library/dom`. No ESLint.
- **Options considered:** These five; these five plus ESLint.
- **Reason:** The approved frontend libraries do not work without them. They are used only during development.

## 2026-12-26: Database schema name

- **Decision:** All tables live in their own Postgres schema, `policytrace`.
- **Options considered:** Own schema; the default `public` schema.
- **Reason:** Supabase's automatic web API only exposes `public`, so the tables cannot be reached through it.

## 2026-12-26: Server metrics endpoint

- **Decision:** Keep `GET /api/metrics/{name}`, broker only. It is an addition to SPEC 8.
- **Options considered:** Keep it for the broker; remove it and use only Render's dashboard.
- **Reason:** Java's own memory numbers can be read on the live site.

## 2026-12-26: Milestone 1 plan and service names

- **Decision:** Plan approved. Names: GitHub repository `policytrace` (private), Render web service `policytrace-api`, Render static site `policytrace-web`. All free.
- **Options considered:** The plan as proposed.
- **Reason:** Owner's decision.

## 2026-12-26: Libraries (SPEC 19)

- **Decision:** All approved.
  - Backend: Spring Boot 4.2.1 (Web, Security, Data JPA, Validation, Actuator), Flyway 12.11 with `flyway-database-postgresql`, PostgreSQL driver 42.7.15, Stripe Java 35.0.0, springdoc 3.3.1. Tests: JUnit 6.1, Testcontainers 2.0.5, jqwik 1.10.2.
  - Frontend: React 19.3, Vite 8.4, TypeScript 7.1, MUI 9.6 with Emotion and MUI icons, React Router 8.5, TanStack Query 5.108. Tests: Vitest 5.1, Testing Library with jsdom, Playwright 1.66.
- **Options considered:** The list above; Spring Boot 3.5 instead of 4.2.
- **Reason:** Spring Boot 3.5's free support ended in June 2026. The additions to SPEC 19 are required by, or standard with, approved libraries.
- **Assumption:** jqwik is built for the JUnit 5 platform. It is checked on JUnit 6 in Milestone 2.

## 2026-12-26: Keeping pricing pure (SPEC 6)

- **Decision:** `pricing` is a separate Maven module with no Spring or database dependency. It is still one Spring Boot application.
- **Options considered:** Separate Maven module; package plus an ArchUnit test; package only, by convention.
- **Reason:** The build fails if pricing code ever uses database or web code. No extra library.

## 2026-12-26: DocuSign code (SPEC 10)

- **Decision:** Call the DocuSign REST API directly with Spring's HTTP client. The JWT login token is signed with Java's built-in crypto.
- **Options considered:** Direct REST calls; the official `docusign-esign-java` SDK.
- **Reason:** Only four calls are needed. No extra library, which matters with 512 MB of memory. The SDK brings Jersey, a second Jackson, and BouncyCastle.

## 2026-12-26: Claims (SPEC 14.3)

- **Decision:** Confirmed as proposed. The policyholder reports date, description and amount. The incident date must be inside active coverage. The broker approves or rejects with a reason. No money is paid out.
- **Options considered:** The SPEC proposal.
- **Reason:** Confirms the SPEC proposal.

## 2026-12-26: Commissions (SPEC 14.2)

- **Decision:** Confirmed as proposed. The broker earns 10% of each premium entry, including reversals and credits. None on the early cancellation fee. Shown only to the broker.
- **Options considered:** The SPEC proposal.
- **Reason:** Confirms the SPEC proposal.

## 2026-12-26: Harbor Books demo customer (SPEC 13)

- **Decision:** Harbor Books stays the renewal example, as written in SPEC 13.
- **Options considered:** Keep as the renewal example; make it the cancellation example; keep as a plain second customer; remove it.
- **Reason:** Renewals stay in scope (the scope cut was reversed).

## 2026-12-26: Past start dates (SPEC 5)

- **Decision:** The broker may enter start and effective dates up to one year in the past. This is a simplification, labeled in the app and README. Real insurers restrict back-dating.
- **Options considered:** Up to one year back; today or later only; up to 30 days back.
- **Reason:** Reviewers can rebuild the debrief scenario live. With 30 days, a policy like Rosewood's (started about 186 days ago) could not be created.

## 2026-12-26: Policy term (SPEC 4.1)

- **Decision:** Every policy runs one year: end date = start date + 1 year.
- **Options considered:** Always one year; the broker picks the end date, up to one year.
- **Reason:** Every reference case assumes a one-year term, and there is one less input to validate.

## 2026-12-26: Scope cut reversed

- **Decision:** Reversed by 0sha-dow0. Nothing is cut. `SPEC.md` is restored exactly as it was before the cut, including sections 4.7 and 14, the `claims` table, `renewed_from_id`, and Harbor Books as the renewal example.
- **Options considered:** Keep the cut; reverse it.
- **Reason:** Owner's decision. The cut order in SPEC 18 applies again only if the schedule slips, and only with the owner's approval.

## 2026-12-26: Scope cut (reversed, see above)

- **Status:** Reversed by 0sha-dow0 on 2026-12-26. Kept here for the record.
- **Decision at the time:** Cut claims, broker commissions, renewals, removing coverage midway, and corrections after cancellation.
- **Options considered:** Keep them as extensions after Milestone 7; cut them now.

## 2026-12-26: Database and server region

- **Decision:** Supabase project `policytrace` in US West (Oregon, `us-west-2`), Free plan. The Render backend will use Oregon too.
- **Options considered:** US West (Oregon), US East (Virginia), Singapore.
- **Reason:** Closest to the reviewers in San Francisco, so the live demo is fastest. Database and backend in the same region keeps each query short.
