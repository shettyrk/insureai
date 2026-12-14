create table claim_drafts(
 id uuid primary key,tenant_id uuid not null,owner_id uuid not null,policy_id uuid not null,content text not null,
 status varchar(16) default 'DRAFT' not null,submitted_claim uuid,updated_at timestamp with time zone default current_timestamp not null,
 foreign key(tenant_id,owner_id) references users(tenant_id,id),foreign key(tenant_id,policy_id) references policies(tenant_id,id),
 foreign key(tenant_id,submitted_claim) references claims(tenant_id,id)
);
