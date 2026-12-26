-- One year of insurance for a customer. The price and the inputs behind it are copied here when the policy is
-- issued, so a later rate change never affects an existing policy.
create table policies (
    id                 bigint generated always as identity primary key,
    number             text          not null unique,
    customer_id        bigint        not null references customers (id),
    status             text          not null check (status in ('AWAITING_SIGNATURE', 'AWAITING_PAYMENT', 'ACTIVE',
                                                               'CANCELLED', 'EXPIRED', 'WITHDRAWN')),
    start_date         date          not null,
    -- The end date itself is not covered.
    end_date           date          not null,
    limit_amount       numeric(12,2) not null,
    base_annual_price  numeric(12,2) not null,
    business_type      text          not null check (business_type in ('SHOP', 'BAKERY', 'RESTAURANT')),
    annual_sales       numeric(12,2) not null,
    rate_per_thousand  numeric(12,2) not null,
    -- Not money. Kept exactly as written, for example 1.0.
    limit_factor       numeric       not null,
    cancelled_on       date,
    cancelled_by       text          check (cancelled_by in ('INSURER', 'CUSTOMER')),
    renewed_from_id    bigint        references policies (id),
    -- Goes up with every change. A save that is based on an older version is refused.
    version            bigint        not null default 0,
    constraint policies_dates check (end_date > start_date),
    constraint policies_cancelled check ((cancelled_on is null) = (cancelled_by is null))
);

create index policies_customer_id on policies (customer_id);
create index policies_renewed_from_id on policies (renewed_from_id);

-- What a policy covers. The first coverage of every policy is the main cover, GENERAL_LIABILITY, with the
-- policy's base_annual_price.
create table coverages (
    id            bigint generated always as identity primary key,
    policy_id     bigint        not null references policies (id),
    code          text          not null check (code in ('GENERAL_LIABILITY', 'HIRED_AUTO', 'LIQUOR_LIABILITY')),
    name          text          not null,
    annual_price  numeric(12,2) not null,
    status        text          not null check (status in ('AWAITING_SIGNATURE', 'CONFIRMED', 'WITHDRAWN'))
);

create index coverages_policy_id on coverages (policy_id);

-- When a coverage takes effect. A correction adds a version that points to the one it replaces.
-- recorded_on is the business date. recorded_at is the real time.
create table coverage_versions (
    id              bigint generated always as identity primary key,
    coverage_id     bigint      not null references coverages (id),
    effective_date  date        not null,
    recorded_on     date        not null,
    recorded_at     timestamptz not null,
    recorded_by     bigint      not null references users (id),
    reason          text,
    -- Unique, so the history of a coverage is one straight line.
    replaces_id     bigint      unique references coverage_versions (id)
);

create index coverage_versions_coverage_id on coverage_versions (coverage_id);
create index coverage_versions_recorded_by on coverage_versions (recorded_by);

-- What was done to a policy, by whom and why. Either a person did it, or a service such as service:stripe.
create table policy_events (
    id             bigint generated always as identity primary key,
    policy_id      bigint      not null references policies (id),
    type           text        not null,
    actor_id       bigint      references users (id),
    actor_service  text        check (actor_service ~ '^service:[a-z]+$'),
    recorded_on    date        not null,
    recorded_at    timestamptz not null,
    reason         text,
    details        jsonb,
    constraint policy_events_author check ((actor_id is null) <> (actor_service is null))
);

create index policy_events_policy_id on policy_events (policy_id);
create index policy_events_actor_id on policy_events (actor_id);

-- The money records. Entries are only ever added. A mistake is fixed with a REVERSAL and a new entry.
create table ledger_entries (
    id                   bigint generated always as identity primary key,
    policy_id            bigint        not null references policies (id),
    coverage_version_id  bigint        references coverage_versions (id),
    event_id             bigint        not null references policy_events (id),
    type                 text          not null check (type in ('PREMIUM', 'ENDORSEMENT', 'REVERSAL', 'REBILL',
                                                                'CANCELLATION_CREDIT', 'EARLY_CANCELLATION_FEE')),
    -- Above zero: the customer owes it. Below zero: a credit.
    amount               numeric(12,2) not null,
    -- Unique, so an entry can be reversed at most once.
    reverses_id          bigint        unique references ledger_entries (id),
    calculation          jsonb         not null,
    recorded_on          date          not null,
    recorded_at          timestamptz   not null,
    constraint ledger_entries_sign check (
        case type
            when 'CANCELLATION_CREDIT' then amount < 0
            when 'REVERSAL' then amount <> 0
            else amount > 0
        end
    ),
    constraint ledger_entries_reverses check ((type = 'REVERSAL') = (reverses_id is not null)),
    -- The fee belongs to the whole policy. A reversal can be of a fee or of a coverage's entry, so it may be
    -- with or without a coverage version.
    constraint ledger_entries_coverage check (
        type = 'REVERSAL'
        or (type = 'EARLY_CANCELLATION_FEE') = (coverage_version_id is null)
    )
);

create index ledger_entries_policy_id on ledger_entries (policy_id);
create index ledger_entries_coverage_version_id on ledger_entries (coverage_version_id);
create index ledger_entries_event_id on ledger_entries (event_id);

create function refuse_ledger_change() returns trigger language plpgsql as $$
begin
    raise exception 'Ledger entries are never changed or removed (% refused). Add a new entry instead.', tg_op
        using errcode = 'restrict_violation';
end
$$;

-- Two triggers, because each sees what the other misses: a TRUNCATE has no rows, and an UPDATE or DELETE that
-- arrives through a parent table fires only for each row. Someone who may alter this table can still remove them.
create trigger ledger_entries_no_change
    before update or delete on ledger_entries
    for each row execute function refuse_ledger_change();

create trigger ledger_entries_no_truncate
    before truncate on ledger_entries
    for each statement execute function refuse_ledger_change();

-- Money received through Stripe. The card columns are only for showing it to people. No card number is stored.
create table payments (
    id                        bigint generated always as identity primary key,
    policy_id                 bigint        not null references policies (id),
    amount                    numeric(12,2) not null check (amount > 0),
    status                    text          not null check (status in ('PENDING', 'SUCCEEDED', 'FAILED', 'CLOSED')),
    stripe_session_id         text,
    stripe_payment_intent_id  text,
    card_brand                text,
    card_last4                text,
    card_fingerprint          text,
    failure_reason            text,
    created_at                timestamptz   not null,
    -- Empty while the payment is under way.
    completed_at              timestamptz,
    constraint payments_completed check ((status = 'PENDING') = (completed_at is null))
);

create index payments_policy_id on payments (policy_id);

-- The ledger entries a payment settles. An entry can be here more than once, since a failed payment is tried again.
create table payment_lines (
    payment_id       bigint not null references payments (id),
    ledger_entry_id  bigint not null references ledger_entries (id),
    primary key (payment_id, ledger_entry_id)
);

create index payment_lines_ledger_entry_id on payment_lines (ledger_entry_id);

-- Money given back. The amount is above zero, like a payment. CLOSED is a request that was replaced, because a
-- new entry arrived before a card was chosen.
create table refunds (
    id            bigint generated always as identity primary key,
    policy_id     bigint        not null references policies (id),
    amount        numeric(12,2) not null check (amount > 0),
    status        text          not null check (status in ('WAITING_FOR_CARD', 'PROCESSING', 'SUCCEEDED', 'FAILED',
                                                           'CLOSED')),
    created_at    timestamptz   not null,
    -- Empty while the refund is under way.
    completed_at  timestamptz,
    constraint refunds_completed check ((status in ('WAITING_FOR_CARD', 'PROCESSING')) = (completed_at is null))
);

create index refunds_policy_id on refunds (policy_id);

-- The ledger entries a refund settles.
create table refund_lines (
    refund_id        bigint not null references refunds (id),
    ledger_entry_id  bigint not null references ledger_entries (id),
    primary key (refund_id, ledger_entry_id)
);

create index refund_lines_ledger_entry_id on refund_lines (ledger_entry_id);
