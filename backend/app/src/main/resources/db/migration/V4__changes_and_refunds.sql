-- A signed endorsement confirms exactly this coverage. Empty for documents about the whole policy.
alter table documents add column coverage_id bigint references coverages (id);

create index documents_coverage_id on documents (coverage_id);

-- The date history of a coverage is one straight line: one first version, and each later one replaces another.
create unique index coverage_versions_one_first on coverage_versions (coverage_id) where replaces_id is null;

-- The same coverage cannot be on a policy twice, unless the earlier one was withdrawn.
create unique index coverages_once on coverages (policy_id, code) where status <> 'WITHDRAWN';

-- Only one refund can be under way for a policy.
create unique index refunds_one_open on refunds (policy_id) where status in ('WAITING_FOR_CARD', 'PROCESSING');

-- One refund at Stripe. Stripe gives money back for one payment at a time, so a refund to one card can have
-- several parts when that card was used for several payments.
create table refund_parts (
    id                bigint generated always as identity primary key,
    refund_id         bigint        not null references refunds (id),
    payment_id        bigint        not null references payments (id),
    amount            numeric(12,2) not null check (amount > 0),
    status            text          not null check (status in ('PROCESSING', 'SUCCEEDED', 'FAILED')),
    stripe_refund_id  text          unique,
    failure_reason    text,
    created_at        timestamptz   not null,
    completed_at      timestamptz,
    constraint refund_parts_completed check ((status = 'PROCESSING') = (completed_at is null))
);

create index refund_parts_refund_id on refund_parts (refund_id);
create index refund_parts_payment_id on refund_parts (payment_id);
