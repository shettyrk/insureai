alter table tenants add column subscription_until date;
create table reminder_dispatch (
 tenant_id uuid not null,policy_id uuid not null,reminder_date date not null,
 primary key(tenant_id,policy_id,reminder_date),foreign key(tenant_id,policy_id) references policies(tenant_id,id)
);
