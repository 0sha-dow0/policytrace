# Brief: Track 1, Policy administration

Condensed from the Corgi Work Trial page. The page itself is the authority if anything here is unclear.

## Goal

A small, working platform for commercial insurance policies. Brokers issue policies, change coverage mid-term, and cancel. Customers see their coverage and understand every charge, payment, and refund.

## Roles

- **Broker:** manages policies and corrects mistakes.
- **Policyholder:** views coverage, pays amounts due, checks their statement.

## Core workflow

1. Create a customer. Issue a policy with coverage, start date, end date, and premium. Simple pricing is enough; document assumptions.
2. Collect the premium through a sandbox integration. Show pending, successful, or failed.
3. Add coverage partway through the term. Calculate the extra premium from the date it takes effect. Show the amount due.
4. Cancel the policy. Process any refund due under a documented cancellation rule.
5. Show both roles the policy history and financial statement. Every amount must trace back to an action and a payment record.

## Debrief scenario

A customer has paid for the policy and for an added coverage change. Three weeks later, the broker finds the extra coverage started one week earlier than recorded. Correct the effective date and show the revised amount due. The original charge and the correction must both stay visible.

In the debrief, reviewers will change the date, then ask for an explanation of the calculation and of what the customer sees.

## Hard requirements

- At least two external services connected through their sandboxes, supporting the core workflow
- Repository states which integrations are live and which parts are simulated
- US dollars, fictional customers, test credentials only
- Short, dated decision log, including assumptions
- One insurance product and a simple premium calculation
- Explain what was simplified and what would be built next

Possible extensions, only after the workflow works: claims, renewals, broker commissions.

## Scoring (100)

| Area | Points |
|---|---|
| Understanding of the financial problem | 30 |
| Working app | 25 |
| Sandbox integrations | 20 |
| Live debrief | 15 |
| Engineering judgment | 10 |

The debrief also covers how the app reached a particular amount, and one choice about what to leave out.

## Submission checklist

- [ ] Link to the deployed app
- [ ] Instructions or demo credentials for both roles
- [ ] Repository link reviewers can open, with the chosen track and decision log inside
- [ ] Video of up to 5 minutes showing the transaction in the app
- [ ] Link to integration evidence, such as event logs or screenshots
- [ ] "Submit work trial" selected and confirmed in the portal before the deadline
