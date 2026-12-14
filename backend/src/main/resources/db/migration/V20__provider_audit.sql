create table provider_audit(
 id uuid primary key,tenant_id uuid not null,policy_id uuid not null,provider varchar(32) not null,event varchar(64) not null,
 reference varchar(128) not null,created_at timestamp with time zone default current_timestamp not null,
 foreign key(tenant_id,policy_id) references policies(tenant_id,id),unique(tenant_id,provider,event,reference)
);
