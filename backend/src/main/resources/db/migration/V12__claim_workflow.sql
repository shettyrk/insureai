create table workflow_definitions(tenant_id uuid primary key references tenants,review_hours int not null check(review_hours between 1 and 720),manager_limit numeric(15,2));
create table workflow_transitions(tenant_id uuid not null references tenants,from_status varchar(48) not null,to_status varchar(48) not null,enabled boolean not null,primary key(tenant_id,from_status,to_status));
alter table claims add column due_at timestamp with time zone;
alter table claims add column escalated boolean default false not null;
create table claim_history(id uuid primary key,tenant_id uuid not null,claim_id uuid not null,actor uuid not null,from_status varchar(48) not null,to_status varchar(48) not null,reason text not null,approved_amount numeric(15,2),created_at timestamp with time zone default current_timestamp not null,foreign key(tenant_id,claim_id) references claims(tenant_id,id),foreign key(tenant_id,actor) references users(tenant_id,id));
create index ix_claims_due on claims(tenant_id,due_at);
