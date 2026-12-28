# Decision log

The choices I made for PolicyTrace, newest day first. Each one says what I picked, what else was on the table, and why.

## Assumptions

- There is one product, general liability, with two add-ons. All prices are made up.
- Every policy runs exactly one year. The end date itself is not covered.
- "Today" is the date in US Pacific time. Exact times are stored in UTC.
- Brokers can enter dates up to one year back. Real insurers restrict that, but here it lets anyone rebuild the debrief scenario.
- All policyholders share one demo password. That is only acceptable because every customer is made up.

## December 27, 2026

### No partial payments

This is the choice I want to explain in the debrief. A payment always settles everything that is open, so each line on the statement belongs to exactly one payment or refund. With partial payments or monthly installments I would need rules for which line gets which dollar, and every explanation would get harder. Double-entry accounting and a minimum premium are left out too.

### Compare with Stripe instead of renewals, claims and commissions

After the core workflow I added one more thing: the page that puts every payment and refund next to Stripe's own record. It is small, and it shows on the live site that the money is right. Renewals, claims, commissions and removing a coverage midway are not built.

### Six ready-made customers

The first plan had three. I added one that was corrected and paid, one with a credit waiting, and one cancelled with its refund done. That way every situation can be seen without clicking through it first.

### The demo reset deletes everything

Customers and policies that people added go away too, after a warning. Keeping them would mean that the next person does not start clean.

### Demo payments keep the date of the story

The statement shows the date from the story and marks the payment as a demo payment. Stripe shows the day the data was loaded. Without this, an old policy would look as if it was paid today.

### Passwords are only in the submission form

The repository is public, so the README holds no password.

## December 26, 2026

### Mistakes are reversed, never overwritten

The broker types the right value into a form. The app takes the old charge back and charges the right amount, and both stay visible. This covers the start date of an added coverage, the yearly sales, the business type and the limit. The first plan had only the start date, but brokers make other mistakes too. Names and emails can also be corrected, which moves no money.

### A correction fixes everything that depends on it

What is due, credits, open payment pages, waiting refunds, and a cancellation's credit and fee all follow in the same step. The alternative was that the broker adjusts them by hand, but all records about one charge must always agree. Payments and refunds that really happened stay as they are.

### Ended and cancelled policies can still be corrected

Mistakes are often found late. On a cancelled policy, the preview shows each part before the broker confirms: what was open, the corrected charge, and the change in the credit and the fee.

### The cancellation fee counts only cover that has started

If the customer asks to cancel, the fee is 10% of the credits. An add-on that never started is credited in full. Charging the fee on all unused premium would mean a fee for cover the customer never had.

Example: base $3,650.00, an add-on of $1,825.00 from Jun 15 that is not paid yet, cancelled on Mar 1. The fee is $306.00 and the refund $2,754.00, instead of $406.00 and $2,654.00.

### The fee is taken from the rounded credits

Anyone can check it by hand from the numbers on screen. Using the exact amounts before rounding can differ by a cent.

### Refunds go to one card if possible

The customer picks one card for the full amount. Stripe never returns more to a card than was paid with it, so the refund is split only when no single card can take it all. If one part fails, only that part is sent again.

If a part keeps failing, other changes to that policy's charges wait. This is very rare, and the README lists it as a known limit.

### A failed refund can be started again

This also works on a cancelled policy, and the customer can choose another card. Otherwise their money would be stuck.

### Stripe's amount must always be ours

The amount on a new payment page is compared with ours before the customer sees it. If they differ, the page is closed and nothing can be paid. Only noticing it afterwards was not good enough for me, because a wrong amount would be a very serious bug.

### Paying twice

Only one payment page is open per policy. If a second payment still arrives, it is refunded at Stripe automatically and shown as closed, with the reason. The customer does not have to wait for a broker to notice.

### Amounts under $0.50

Stripe does not accept them. A small amount due is added to the next payment. On a cancelled policy it stays open, and the page says that the customer does not need to do anything. A policy whose main yearly price would be under $0.50 is refused.

### Only the policyholder can pay

The broker sees that a payment has started, but gets no link. A broker cannot pay for a customer.

### The policy list shows everything that is unpaid

It does so even while a payment page is open. Showing $0.00 at that moment was misleading.

### Who is behind an automatic event

An event done by a service carries a tag such as `service:stripe`. Every event has either a person or a service, so the history never claims that a person did something they did not do.

### Money records are protected in the database

The database refuses to update, delete or empty the ledger. The demo reset is the one controlled exception. The amount of a saved payment is protected in Java only, because it is simply what Stripe took and nobody edits it.

The database also refuses amounts that are not above zero, an end date that is not after the start date, a cancellation without who asked for it, and two versions that replace the same coverage version.

### Repeated requests do nothing twice

Request keys are saved in a table instead of in memory. That still works after the free server has slept, and when two requests arrive at the same moment.

### The main cover is the first coverage

It has a row like any add-on, so every charge and credit points to a coverage and is explained the same way. Its date cannot be corrected, because it starts with the policy.

### Add-ons on a new policy

The broker can pick them while issuing. One signature covers all of it, with one charge for each coverage.

### Start dates

A policy can start up to 90 days ahead, which also catches typing mistakes in the year. A policy that starts on Feb 29 ends on Mar 1 of the next year and has 366 days.

### Signing

Pressing Sign asks DocuSign first. If the document is already signed, because someone closed the tab too early, the customer goes straight on to paying.

If DocuSign is down, the broker can record a paper signature. An open DocuSign request is left alone and no longer counts. When a signed policy is withdrawn, the document stays signed, because that is what happened.

### DocuSign without its SDK

The app calls the REST API directly with Spring's HTTP client. Only four calls are needed, and the SDK brings several libraries of its own, which matters with 512 MB of memory.

### Pricing is a separate module

It has no Spring or database dependency, so the build fails if pricing code ever touches either. It is still one Spring Boot application. A test that checks the packages would have needed another library.

### Spring Boot 4.2

Free support for 3.5 ended in June 2026.

### Own database schema

All tables are in the schema `policytrace`. Supabase's automatic web API only exposes `public`, so nobody can reach the tables through it.

### Hosting in Oregon, on free plans

The database and the server are in the same region, which keeps each query short. Of the regions I looked at, it is the closest one to San Francisco. The free server sleeps when nobody uses it. Waking up takes about a minute, so a login waits up to 90 seconds.

### Only green versions go live

Every change is pushed to a branch first and reaches `main` when all tests on GitHub pass, because `main` deploys itself. GitHub runs the browser tests in Chromium. Before the submission they also ran in Firefox and WebKit.
