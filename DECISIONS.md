# Decision log

Short notes on what I decided and why.

## What I assumed

- One product, general liability with two add-ons, is enough to show the whole workflow. The prices are made up.
- Every policy runs one year. The end date itself isn't covered.
- "Today" means US Pacific time.
- A broker can back-date up to a year. A real insurer wouldn't allow that so easily, but you need it to replay the debrief case.
- All customers share one demo password. Fine for fake data, not for anything real.

## Dec 26, 2026

### Corrections and refunds

We never edit a charge. If a date or a price was wrong, the old charge is taken back and the right one is added, so you can still see both. At first this was only for the start date of an added coverage. Then I extended it to sales, business type and limit, because people get those wrong too.

Whatever depends on that charge has to move with it: open payment pages, credits, refunds that haven't gone out yet, the cancellation fee. I didn't want brokers fixing those by hand.

If a customer cancels, we keep 10% of the credit, but only for cover that had already started. Say someone adds auto from June 15 and cancels on March 1. They never had that cover, so there's no fee on it. If the insurer cancels, there's no fee at all.

A refund goes to one card, and the customer picks which. Stripe won't put more on a card than was paid with it, so we only split a refund when no single card can take all of it. One thing I left as it is: if one half of a split refund keeps failing, other changes to that policy's charges have to wait.

### Paying and signing

Before the customer sees a Stripe page, we check that its amount matches ours. If it doesn't, we close the page. Charging a wrong amount is the one bug I really didn't want.

If somebody still manages to pay twice, the second payment goes back automatically.

Stripe doesn't take less than $0.50, so tiny amounts wait for the next payment.

Only the customer can pay. The broker can see that a payment was started, and that's it.

DocuSign can be down, so the broker can record a paper signature instead.

### Technical

The ledger is locked in the database, not only in the code. Rows can't be changed or deleted. The demo reset is the only exception.

The price calculation is its own module without any database or web code. If someone mixes them, the build breaks.

For DocuSign I went without their SDK. We need four calls, and the SDK is a lot of extra weight on a server with 512 MB.

What Stripe or DocuSign does shows up in the history under their name (`service:stripe`), so it never looks like a person did it.

Everything is on free plans in Oregon, close to San Francisco. The downside is that the server falls asleep, and waking it takes about a minute.

`main` deploys itself, so code only gets there after all tests pass on a branch.

## Dec 27, 2026

No partial payments and no installments. This is the one I'd like to talk about in the debrief. Right now one payment clears everything that's open, so every line has exactly one payment behind it. With partial payments I'd have to decide which dollar pays which line, and "what did I pay for?" gets a lot harder to answer.

Renewals, claims and commissions aren't in either. I picked the Compare with Stripe page over those, because it shows whether our numbers are actually right.

The demo data was going to be three customers. It ended up as six, so there's an example of a corrected policy, an open credit, and a cancelled policy with its refund. Their payments show the date of the story and say "Demo payment", since Stripe only knows the day they were loaded. Reset deletes everything, including what you added.

The passwords are in the submission form and not here, because this repo is public.
