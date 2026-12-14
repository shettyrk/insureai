create table required_documents (
 tenant_id uuid not null,product_id uuid not null,label varchar(90) not null,primary key(tenant_id,product_id,label),foreign key(tenant_id,product_id) references product_versions(tenant_id,id)
);
create table claim_notes (
 id uuid primary key,tenant_id uuid not null,claim_id uuid not null,author uuid not null,content text not null,
 created_at timestamp with time zone default current_timestamp not null,foreign key(tenant_id,claim_id) references claims(tenant_id,id),foreign key(tenant_id,author) references users(tenant_id,id)
);
create table policy_changes (
 id uuid primary key,tenant_id uuid not null,policy_id uuid not null,kind varchar(24) not null,reason text not null,
 status varchar(16) not null,created_at timestamp with time zone default current_timestamp not null,
 foreign key(tenant_id,policy_id) references policies(tenant_id,id)
);
create table policy_history (
 id uuid primary key,tenant_id uuid not null,policy_id uuid not null,kind varchar(24) not null,narrative text not null,effective_date date not null,
 created_at timestamp with time zone default current_timestamp not null,foreign key(tenant_id,policy_id) references policies(tenant_id,id)
);
create table subscription_plans (
 id uuid primary key,code varchar(40) unique not null,label varchar(120) not null,monthly numeric(15,2) not null,annual numeric(15,2) not null
);
create table billing_invoices (
 id uuid primary key,tenant_id uuid not null references tenants,plan_id uuid not null references subscription_plans,period_start date not null,
 period_end date not null,amount numeric(15,2) not null,frequency varchar(12) not null,created_at timestamp with time zone default current_timestamp not null,
 unique(tenant_id,period_start)
);
