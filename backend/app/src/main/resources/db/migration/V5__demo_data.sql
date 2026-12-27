-- Payments and refunds that were loaded as demo data. They are real at Stripe, but were made there on the day of
-- loading, while created_at and completed_at hold the date of the story.
alter table payments add column demo boolean not null default false;
alter table refunds add column demo boolean not null default false;

-- The one controlled exception to "ledger entries are never removed" (SPEC 7): the demo reset empties the table
-- with TRUNCATE, in a transaction that has announced it. Changing or deleting single entries stays impossible.
create or replace function refuse_ledger_change() returns trigger language plpgsql as $$
begin
    if tg_op = 'TRUNCATE' and current_setting('policytrace.demo_reset', true) = 'on' then
        return null;
    end if;
    raise exception 'Ledger entries are never changed or removed (% refused). Add a new entry instead.', tg_op
        using errcode = 'restrict_violation';
end
$$;
