-- Customers: the insured businesses. Fictional data only.
create table customers (
    id             bigint generated always as identity primary key,
    business_name  text          not null,
    business_type  text          not null check (business_type in ('SHOP', 'BAKERY', 'RESTAURANT')),
    annual_sales   numeric(12,2) not null check (annual_sales > 0),
    contact_email  text          not null
);

-- Logins. A broker has no customer. A policyholder belongs to exactly one customer.
create table users (
    id             bigint generated always as identity primary key,
    email          text   not null unique check (email = lower(email)),
    password_hash  text   not null,
    role           text   not null check (role in ('BROKER', 'POLICYHOLDER')),
    customer_id    bigint references customers (id),
    constraint users_role_customer check (
        (role = 'BROKER' and customer_id is null)
        or (role = 'POLICYHOLDER' and customer_id is not null)
    )
);

create index users_customer_id on users (customer_id);
