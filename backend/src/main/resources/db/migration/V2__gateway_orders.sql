create table gateway_orders (
 id uuid primary key,tenant_id uuid not null,policy_id uuid not null,order_ref varchar(128) not null unique,
 amount_minor bigint not null,unique(tenant_id,policy_id),foreign key(tenant_id,policy_id) references policies(tenant_id,id)
);
