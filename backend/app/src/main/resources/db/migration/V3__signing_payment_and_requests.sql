-- Policy numbers people can read, for example GL-100001.
create sequence policy_numbers start with 100001;

-- What was put in front of the customer. Every change to a policy creates one.
create table documents (
    id         bigint generated always as identity primary key,
    policy_id  bigint not null references policies (id),
    event_id   bigint not null references policy_events (id),
    type       text   not null check (type in ('POLICY', 'ENDORSEMENT', 'CORRECTION', 'CANCELLATION')),
    title      text   not null,
    -- One page of HTML, exactly as sent to DocuSign.
    content    text   not null
);

create index documents_policy_id on documents (policy_id);
create index documents_event_id on documents (event_id);

-- Only documents that need a signature have a row here, and only one.
create table signatures (
    id           bigint generated always as identity primary key,
    document_id  bigint not null unique references documents (id),
    -- CLOSED: the document no longer needs a signature, because the policy or the change was withdrawn.
    status       text   not null check (status in ('PENDING', 'SIGNED', 'DECLINED', 'CLOSED')),
    -- PAPER and DEMO are simulated and are shown as such.
    method       text   not null check (method in ('DOCUSIGN', 'PAPER', 'DEMO')),
    envelope_id  text   unique,
    signed_at    timestamptz,
    constraint signatures_signed check ((status = 'SIGNED') = (signed_at is not null))
);

-- Every exchange with Stripe and DocuSign. Never holds secrets or card data beyond brand and last 4.
create table integration_events (
    id           bigint generated always as identity primary key,
    service      text        not null check (service ~ '^service:[a-z]+$'),
    -- OUT: we asked them. IN: they told us.
    direction    text        not null check (direction in ('OUT', 'IN')),
    action       text        not null,
    external_id  text,
    result       text        not null check (result in ('OK', 'FAILED', 'IGNORED')),
    summary      text        not null,
    created_at   timestamptz not null
);

-- The same message can arrive more than once. It counts only the first time.
create unique index integration_events_received_once on integration_events (service, external_id)
    where direction = 'IN';

-- The first answer to a request, so that repeating the request does nothing twice.
create table idempotency_keys (
    user_id          bigint      not null references users (id),
    key              text        not null,
    -- Method and path, for example POST /api/policies.
    action           text        not null,
    response_status  int         not null,
    response_body    jsonb,
    created_at       timestamptz not null,
    primary key (user_id, key)
);

-- Stripe pages and payments belong to one attempt. A failed try on a page gets its own row, so the page can
-- appear on more than one row, but only one of them can be under way or successful.
create unique index payments_one_page on payments (stripe_session_id) where status in ('PENDING', 'SUCCEEDED');

-- Only one payment can be under way for a policy.
create unique index payments_one_pending on payments (policy_id) where status = 'PENDING';
