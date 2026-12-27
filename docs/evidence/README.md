# Integration evidence

Everything here comes from one run on Dec 27, 2026, against the real **Stripe sandbox** and the real **DocuSign developer sandbox**, with the app running on a Mac and a new database. All people and amounts are made up. No real money moved.

**To see it live:** log in to the app as the broker and open **Integration log** and **Compare with Stripe** in the header.

## The logs

| Log | What it is |
|---|---|
| [`stripe-events.csv`](stripe-events.csv) | All 65 events that Stripe recorded for the payments and refunds of this run, read back from Stripe |
| [`docusign-history.csv`](docusign-history.csv) | What DocuSign recorded for the two documents that were signed |

"Our record" in the Stripe log is the number of the payment or refund in the app. Names, emails and network addresses that DocuSign keeps are left out.

## The main moments

Times are UTC.

| What | Where | Id | Result | Time |
|---|---|---|---|---|
| Signature | DocuSign envelope | `858522c8-b58f-8be3-805f-e34892c21b89` | completed: "General liability policy GL-100007" | 2026-12-27 18:41:18Z |
| Declined card | Stripe event | `evt_3UrMNm3u3ZcXKPdw1Xw6Erq1` | payment_intent.payment_failed: Your card was declined. | 2026-12-27 18:41:26Z |
| Payment | Stripe payment | `pi_3UrMNm3u3ZcXKPdw15lX4xqS` | succeeded, $3,650.00 | 2026-12-27 18:41:29Z |
| Message about the payment | Stripe event | `evt_1UrMNq3u3ZcXKPdwFMBEFjub` | checkout.session.completed | 2026-12-27 18:41:30Z |
| Old page closed after a correction | Stripe event | `evt_1UrMNV3u3ZcXKPdw7cSNVSIb` | checkout.session.expired, $35.00, unpaid | 2026-12-27 18:41:09Z |
| Refund of a credit | Stripe refund | `re_3UrMNG3u3ZcXKPdw0jL3a6vB` | succeeded, $365.00 | 2026-12-27 18:41:04Z |
| Refund after cancelling, fee kept | Stripe refund | `re_3UrMNG3u3ZcXKPdw0k4sczEY` | succeeded, $108.00 | 2026-12-27 18:41:10Z |

## Our records and Stripe, compared

The page **Compare with Stripe** at the end of the run:

| | Count | Our total | Stripe's total | Difference |
|---|---|---|---|---|
| Payments | 12 | $23,825.55 | $23,825.55 | **$0.00** |
| Refunds | 3 | $1,715.00 | $1,715.00 | **$0.00** |

Then the messages from Stripe were switched off on purpose, and a customer paid $7,300.00 without coming back to the app. The page found the payment (picture 13). One press on **Check with Stripe** saved it, and the policy became active. This payment came after the logs above were read.

## Screenshots

| | |
|---|---|
| ![Policy list](01-ready-made-customers.png) **1.** The ready-made customers, paid with real sandbox payments | ![DocuSign](02-docusign-signed-envelope.png) **2.** The policy document in DocuSign, signed |
| ![Signature confirmed](03-signature-confirmed.png) **3.** Back in the app, after asking DocuSign | ![Declined card](04-stripe-declined-card.png) **4.** A declined card on Stripe's page |
| ![Payment received](05-payment-received.png) **5.** The payment, confirmed by Stripe | ![Both attempts](06-declined-and-successful-payment.png) **6.** The payments in the app, with the reason of the declined one |
| ![Correction](07-correction-customer-page.png) **7.** The debrief scenario: what the customer sees after the correction | ![Explanation](08-explanation-of-an-amount.png) **8.** The explanation behind the corrected charge |
| ![Choose a card](09-refund-choose-card.png) **9.** Choosing the card for a refund | ![Refund done](10-refund-done.png) **10.** The refund, done at Stripe |
| ![Integration log](11-integration-log.png) **11.** The broker's log of every message to and from Stripe and DocuSign | ![Compare with Stripe](12-compare-with-stripe.png) **12.** Every payment and refund next to Stripe's record |
| ![Lost message](13-lost-message-found.png) **13.** A payment whose message got lost, found by the comparison | |
