# Integration evidence

Everything here comes from one run on Dec 27, 2026, against the real **Stripe sandbox** and the real **DocuSign developer sandbox**, with the app running on a Mac and a new database. A few texts changed later the same day, so the live site can look slightly different. All people and amounts are made up. No real money moved.

## What Stripe and DocuSign say about it

Read back from their own systems after the run. Times are UTC.

| What | Where | Id | Result | Time |
|---|---|---|---|---|
| Declined card | Stripe event | `evt_3UrKVd3u3ZcXKPdw03vRWkRj` | payment_intent.payment_failed: Your card was declined. | 2026-12-27 16:41:25Z |
| Payment page | Stripe Checkout | `cs_test_a0vLMeAIzU2nIWYKwJMlZI9bqb1vwXj8p78B3cDH35t8S1hUmXVRgKM8Cz` | paid, $7,300.00 USD | 2026-12-27 16:41:18Z |
| Payment | Stripe payment | `pi_3UrKVd3u3ZcXKPdw0aeIZIvt` | succeeded, visa ending in 4242 | 2026-12-27 16:41:32Z |
| Message about the payment | Stripe event | `evt_1UrKVl3u3ZcXKPdwvLW9UZOD` | checkout.session.completed | 2026-12-27 16:41:33Z |
| Refund | Stripe refund | `re_3UrKUh3u3ZcXKPdw1nGnPAgj` | succeeded, $25.00 | 2026-12-27 16:41:41Z |
| Message about the refund | Stripe event | `evt_3UrKUh3u3ZcXKPdw1mYJNakS` | refund.updated | 2026-12-27 16:41:42Z |
| Signature | DocuSign envelope | `98092540-28cf-8f23-808d-df4366c41b53` | completed: "General liability policy GL-100003" | 2026-12-27 16:41:14Z |

## Our records and Stripe, compared

Every successful payment and refund in our database was looked up at Stripe by its id.

| | Count | Our total | Stripe's total | Difference |
|---|---|---|---|---|
| Payments | 10 | $26,405.55 | $26,405.55 | **$0.00** |
| Refunds | 2 | $1,267.00 | $1,267.00 | **$0.00** |

This was done with a script. A page in the app that does the same comes next.

## Screenshots

| | |
|---|---|
| ![Policy list](01-ready-made-customers.png) **1.** The ready-made customers, paid with real sandbox payments | ![DocuSign](02-docusign-signed-envelope.png) **2.** The policy document in DocuSign, signed |
| ![Signature confirmed](03-signature-confirmed.png) **3.** Back in the app, after asking DocuSign | ![Declined card](04-stripe-declined-card.png) **4.** A declined card on Stripe's page |
| ![Payment received](05-payment-received.png) **5.** The payment, confirmed by Stripe | ![Both attempts](06-declined-and-successful-payment.png) **6.** Both attempts in the app, with the reason of the first |
| ![Correction](07-correction-customer-page.png) **7.** The debrief scenario: what the customer sees after the correction | ![Explanation](08-explanation-of-an-amount.png) **8.** The explanation behind the corrected charge |
| ![Choose a card](09-refund-choose-card.png) **9.** Choosing the card for a refund | ![Refund done](10-refund-done.png) **10.** The refund, done at Stripe |
| ![Integration log](11-integration-log.png) **11.** The broker's log of every message to and from Stripe and DocuSign | |
