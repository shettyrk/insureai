create table tenants (
 id uuid primary key, slug varchar(64) not null unique, name varchar(160) not null,
 active boolean not null default true, subscription varchar(32) not null default 'TRIAL',
 created_at timestamp with time zone default current_timestamp not null
);
create table users (
 id uuid primary key, tenant_id uuid not null references tenants, email varchar(254) not null,
 display_name varchar(160) not null, password_hash varchar(100) not null, role varchar(40) not null,
 active boolean not null default true, unique(tenant_id,email), unique(tenant_id,id)
);
create table refresh_tokens (
 id uuid primary key, user_id uuid not null references users, digest varchar(64) not null unique,
 expires_at timestamp with time zone not null, revoked boolean not null default false
);
create table customer_profiles (
 tenant_id uuid not null, user_id uuid not null, encrypted_profile text not null, consent_at timestamp with time zone not null,
 primary key(tenant_id,user_id), foreign key(tenant_id,user_id) references users(tenant_id,id)
);
create table product_versions (
 id uuid primary key, tenant_id uuid not null references tenants, code varchar(64) not null, revision int not null,
 name varchar(160) not null, vertical varchar(8) not null check(vertical in ('MOTOR','HEALTH')), status varchar(16) not null,
 terms text not null, coverage numeric(15,2) not null, base_rate numeric(15,2) not null, percent_rate numeric(8,4) not null,
 tax_rate numeric(8,4) not null, min_age int not null, max_age int not null, duration_months int not null,
 unique(tenant_id,id), unique(tenant_id,code,revision)
);
create table policies (
 id uuid primary key, tenant_id uuid not null, owner_id uuid not null, product_id uuid not null, status varchar(32) not null,
 price numeric(15,2) not null, quote text not null, snapshot text not null, effective_from date, effective_until date,
 created_at timestamp with time zone default current_timestamp not null, unique(tenant_id,id),
 foreign key(tenant_id,owner_id) references users(tenant_id,id), foreign key(tenant_id,product_id) references product_versions(tenant_id,id)
);
create table inspections (
 id uuid primary key, tenant_id uuid not null, policy_id uuid not null, assignee uuid, status varchar(32) not null,
 report text, unique(tenant_id,policy_id), unique(tenant_id,id), foreign key(tenant_id,policy_id) references policies(tenant_id,id),
 foreign key(tenant_id,assignee) references users(tenant_id,id)
);
create table policy_payments (
 id uuid primary key,tenant_id uuid not null,policy_id uuid not null,provider_ref varchar(128) not null,
 amount numeric(15,2) not null, created_at timestamp with time zone default current_timestamp not null,
 unique(tenant_id,policy_id), unique(provider_ref),foreign key(tenant_id,policy_id) references policies(tenant_id,id)
);
create table claims (
 id uuid primary key,tenant_id uuid not null,policy_id uuid not null,owner_id uuid not null,kind varchar(32) not null,
 status varchar(48) not null,incident_date date not null,details text not null,amount numeric(15,2) not null,
 approved_amount numeric(15,2),assignee uuid,created_at timestamp with time zone default current_timestamp not null,
 updated_at timestamp with time zone default current_timestamp not null, unique(tenant_id,id),
 foreign key(tenant_id,policy_id) references policies(tenant_id,id),foreign key(tenant_id,owner_id) references users(tenant_id,id),
 foreign key(tenant_id,assignee) references users(tenant_id,id)
);
create table documents (
 id uuid primary key,tenant_id uuid not null,claim_id uuid,inspection_id uuid, uploader uuid not null,
 label varchar(100) not null,mime varchar(40) not null,digest varchar(64) not null,content text not null,
 created_at timestamp with time zone default current_timestamp not null,
 check ((claim_id is null) <> (inspection_id is null)),foreign key(tenant_id,claim_id) references claims(tenant_id,id),
 foreign key(tenant_id,inspection_id) references inspections(tenant_id,id), foreign key(tenant_id,uploader) references users(tenant_id,id)
);
create table audit_logs (
 id uuid primary key,tenant_id uuid not null,actor uuid not null,subject uuid not null,action varchar(100) not null,
 reason text not null,created_at timestamp with time zone default current_timestamp not null,
 foreign key(tenant_id,actor) references users(tenant_id,id)
);
create table notifications (
 id uuid primary key,tenant_id uuid not null,recipient uuid not null,subject uuid not null,message varchar(200) not null,
 created_at timestamp with time zone default current_timestamp not null,foreign key(tenant_id,recipient) references users(tenant_id,id)
);
create index ix_products on product_versions(tenant_id,status,vertical);
create index ix_claims on claims(tenant_id,owner_id,status);
create index ix_policies on policies(tenant_id,owner_id,status);
create index ix_evidence on documents(tenant_id,digest);
create index ix_history on audit_logs(tenant_id,subject,created_at);
