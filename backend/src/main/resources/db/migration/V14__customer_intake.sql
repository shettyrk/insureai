create table customer_addresses (
 id uuid primary key,tenant_id uuid not null,customer_id uuid not null,label varchar(32) not null,protected_address text not null,
 foreign key(tenant_id,customer_id) references users(tenant_id,id)
);
create table family_members (
 id uuid primary key,tenant_id uuid not null,customer_id uuid not null,protected_details text not null,
 foreign key(tenant_id,customer_id) references users(tenant_id,id)
);
create table consent_records (
 id uuid primary key,tenant_id uuid not null,customer_id uuid not null,purpose varchar(32) not null,granted boolean not null,
 created_at timestamp with time zone default current_timestamp not null,foreign key(tenant_id,customer_id) references users(tenant_id,id)
);
create table customer_documents (
 id uuid primary key,tenant_id uuid not null,customer_id uuid not null,kind varchar(32) not null,mime varchar(64) not null,
 protected_content text not null,digest varchar(64) not null,created_at timestamp with time zone default current_timestamp not null,
 foreign key(tenant_id,customer_id) references users(tenant_id,id)
);
create table customer_kyc (
 tenant_id uuid not null,customer_id uuid not null,status varchar(32) not null,reviewed_by uuid,protected_reason text,
 updated_at timestamp with time zone default current_timestamp not null,primary key(tenant_id,customer_id),
 foreign key(tenant_id,customer_id) references users(tenant_id,id),foreign key(tenant_id,reviewed_by) references users(tenant_id,id)
);
