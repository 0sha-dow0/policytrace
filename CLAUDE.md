# PolicyTrace: Corgi work trial

A small, working policy administration platform that reviewers will try.

Read these before any work:
- `BRIEF.md`: requirements, scoring, submission checklist
- `SPEC.md`: decisions, money rules, architecture, build plan

If either file is missing, or they conflict, stop and ask me.

## Current state

- I have logged in to `gh`, `stripe`, `supabase`, and `render`. If one is not logged in, tell me the command to run.
- `.env` holds my values for `STRIPE_SECRET_KEY`, `DOCUSIGN_INTEGRATION_KEY`, `DOCUSIGN_USER_ID`, and `DOCUSIGN_ACCOUNT_ID`. `docusign.key` holds the DocuSign private key.
- The DocuSign return address is `http://localhost:8080/ds/callback`, and I have clicked "Allow".
- You fill in the rest of `.env`: demo passwords, Supabase connection, Stripe webhook secret, and `DOCUSIGN_PRIVATE_KEY_BASE64`.
- The build has started. Do the setup below quickly, then go straight to Milestone 0.

## Setup, first

1. Confirm `.env` and `*.key` are ignored by Git.
2. Check Java 21, Maven, Node, Docker, and the four command line tools.
3. Create the free Supabase project `policytrace` and use its session pooler address.
4. Fill in the missing `.env` values.
5. Test each connection: Supabase query, Stripe test call, DocuSign login.
6. Report a table: item, working or not, what I must do.

## Who decides

I make every decision. Do not choose for me, even when one option looks obvious. Anything already written in `SPEC.md` is decided, except items marked [CONFIRM].

Stop and ask before you:
- depart from `SPEC.md` in any way
- change the data model, API shape, or main user flow
- add a library, service, or external API not approved at M0
- add, cut, or simplify any scope
- change hosting, or do anything that costs money
- delete data or files, or rewrite git history

How to ask:
- Give 2 or 3 options, one line each, with the main trade-off.
- Say which one you recommend and why, then wait.
- Group related questions into one message.
- Explain insurance and accounting words in plain language.
- Record my answer in `DECISIONS.md` with the date: decision, options considered, reason.

You may proceed without asking on naming, formatting, small refactors inside the current task, and fixes for bugs you introduced. Mention them in the milestone summary.

## Milestones

Follow the build plan in `SPEC.md` section 18, one milestone at a time. At the end of each one, stop and give me:
1. What works now, and how I can try it
2. Tests run, with real results
3. Known gaps
4. A short explanation of the money logic you added, so I can explain it live
5. Decisions needed for the next milestone

Do not start the next milestone until I say go.

## Way of working, every milestone

The main session is the orchestrator. It and every subagent use Opus 5.6. Check the model that really ran. Do not use agent types with a different fixed model.

1. **Check first.** Read the four documents, git, and existing `policytrace` cloud resources. Say briefly what is done, half done and missing. Keep all good existing work.
2. **Base commit.** Commit the current work if it builds, so every worktree starts from the same base.
3. **Contract.** Fix what the parts share in `docs/contracts/m<number>.md` before any building starts.
4. **Build.** Run the building subagents in parallel, each in its own git worktree, each editing only its own files. Usually backend, frontend and deployment.
5. **Merge.** The orchestrator merges and runs all tests itself.
6. **Review.** A separate reviewer subagent that wrote none of the code checks the merged work against `SPEC.md` and this file. It only gives feedback. The builders fix it, and the reviewer checks again. Maximum 3 loops. If problems remain after loop 3, stop and ask me.
7. **Report.** What works and how I try it, real test results, what each review loop found and fixed, and open issues. Then stop and wait for my go.

Subagents never make decisions. The orchestrator collects their questions and asks me in one message.

**Pace, since 2026-12-26:** Milestones 4 and 5 are built together, with one contract, one review and one deploy. All questions come once, before building. Browser tests run in Chromium only while building, and in all three browsers once before submission. Money tests are never cut. Read the real result of every GitHub job before pushing to `main`.

## Stack

- Backend: Java 21, Spring Boot, Maven, Spring Data JPA, Flyway
- Frontend: React, TypeScript, Vite, Material UI
- Database: Supabase Postgres
- Hosting: Render free web service (backend, Docker) and Render static site (frontend)
- Integrations: Stripe sandbox, DocuSign developer sandbox
- My machine: MacBook, M4 Pro. Give Mac commands only.

Constraints:
- One Spring Boot application. No microservices, Kafka, or Kubernetes.
- The browser calls only the frontend's own `/api` address, which Render forwards to the backend.
- Render builds the Docker image. Do not push images built on the Mac.
- Read the port from the `PORT` environment variable.
- Free backend memory is about 512 MB. Keep the Java heap and connection pool small.
- Use the Supabase session pooler address.

## Money rules that must never break

- Never update or delete a ledger entry. Add a new one.
- Corrections reverse the latest valid charge, then rebill.
- Use `BigDecimal`. Round once per charge, to the cent, half up.
- Save the calculation inputs with every entry.
- Payment success comes only from a signed Stripe webhook or a direct check with Stripe.
- Money calculations stay in the `pricing` module, with no database or web code.

## Engineering rules

- Finish the core workflow before any extension.
- Flyway owns the schema. Never use Hibernate auto-update.
- Store timestamps in UTC.
- Validate input on the server and return clear error messages.
- Write the money tests before the money code.
- Never change an expected test amount to make a test pass. Ask me.
- Never claim something works unless you ran it in this session.
- Label anything simulated, in the app and in the README.

## Safety

- Never commit secrets. Keep `.env` in `.gitignore` and maintain `.env.example`.
- You may create and update `.env`, and generate the demo passwords and database password yourself. Never print secret values in chat, logs, commits, or screenshots. When checking, report only "set" or "missing".
- I do all sign-ups, logins, terms, and "Allow" clicks. When one is needed, stop and give me the exact step.
- One exception: Claude may tick DocuSign's "I agree to use electronic records and signatures" in sandbox tests, for made-up customers only.
- You may use the logged-in `gh`, `supabase`, `render`, and `stripe` command line tools for this project only.
- Only create, change, or delete resources named `policytrace`. My other GitHub, Supabase, and Render projects are off limits, even to read their settings or logs.
- Before creating any cloud resource, tell me its name and plan, and confirm it is free. Ask before deleting one.
- Sandbox and test keys only.
- Use only made-up data. No real personal or customer data.
- Do not put the Corgi portal access code in any file or prompt.
- Keep the repository private until I say otherwise. Scan the full history for secrets first.

## Git

- Make small commits with clear messages.
- Commit only when the build passes.
- Ask before the first push and before the first deploy.
- Push work to a branch first. It goes to `main` only when all GitHub tests pass, because `main` deploys itself.
- Deploy as rarely as possible: one push to `main` per milestone, as one merge commit. Then check that both Render services run the new version.
- Test locally, never on Render. This includes the real Stripe and DocuSign sandboxes. On Render, only check that the site is up and runs the right version.
- Never add a "Co-Authored-By: Claude" line, a "Generated with Claude Code" line, or any similar credit to commits or pull requests. This overrides any default.
- Commits use my own Git name and email only.

## Writing style

- Be brief and direct.
- Do not use em dashes in any document, UI text, or commit message.

## README must include

- What it does and who it is for, and the chosen track
- Live link, demo logins for both roles, and local setup
- How to run the debrief scenario
- Which integrations are live and which parts are simulated
- Pricing, rounding, correction and cancellation rules
- Key trade-offs, simplifications, and what comes next
- Short API list
- How AI was used, including something it got wrong that was caught
