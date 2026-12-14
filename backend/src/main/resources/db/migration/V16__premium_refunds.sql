alter table policy_payments add column channel varchar(16) default 'MANUAL' not null;
create table payment_refunds(
 id uuid primary key,tenant_id uuid not null,policy_id uuid not null,provider_payment varchar(128) not null,
 amount numeric(15,2) not null,status varchar(24) not null,provider_ref varchar(128),reason text not null,
 created_by uuid not null,created_at timestamp with time zone default current_timestamp not null,
 unique(tenant_id,policy_id),foreign key(tenant_id,policy_id) references policies(tenant_id,id),foreign key(tenant_id,created_by) references users(tenant_id,id)
);
