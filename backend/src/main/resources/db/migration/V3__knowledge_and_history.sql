create table ai_knowledge_documents (
 id uuid primary key, tenant_id uuid not null, product_id uuid not null, title varchar(160) not null,
 digest varchar(64) not null, approved_by uuid not null, created_at timestamp with time zone default current_timestamp not null,
 unique(tenant_id,id), unique(tenant_id,product_id,digest),
 foreign key(tenant_id,product_id) references product_versions(tenant_id,id),foreign key(tenant_id,approved_by) references users(tenant_id,id)
);
create table ai_document_chunks (
 id uuid primary key,tenant_id uuid not null,document_id uuid not null,ordinal int not null,body text not null,
 unique(tenant_id,document_id,ordinal), foreign key(tenant_id,document_id) references ai_knowledge_documents(tenant_id,id)
);
create table ai_assessment_records (
 id uuid primary key,tenant_id uuid not null,document_id uuid not null references documents, reviewer uuid not null,
 protected_result text not null, created_at timestamp with time zone default current_timestamp not null,
 foreign key(tenant_id,reviewer) references users(tenant_id,id)
);
create table identity_challenges (
 digest varchar(64) primary key,user_id uuid not null references users,purpose varchar(32) not null,
 expires_at timestamp with time zone not null
);
alter table users add column verified boolean default false not null;
create table system_events (
 id uuid primary key,tenant_id uuid not null references tenants,subject uuid not null,kind varchar(100) not null,
 attempts int default 0 not null, status varchar(16) default 'READY' not null,
 next_attempt timestamp with time zone default current_timestamp not null,created_at timestamp with time zone default current_timestamp not null
);
