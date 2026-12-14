create table ai_conversations (
 id uuid primary key,tenant_id uuid not null,owner_id uuid not null,scope varchar(16) not null,subject uuid not null,
 created_at timestamp with time zone default current_timestamp not null,unique(tenant_id,id),foreign key(tenant_id,owner_id) references users(tenant_id,id)
);
create table ai_messages (
 id uuid primary key,tenant_id uuid not null,conversation_id uuid not null,question text not null,answer text not null,
 created_at timestamp with time zone default current_timestamp not null,foreign key(tenant_id,conversation_id) references ai_conversations(tenant_id,id)
);
create table ai_usage_logs (
 id uuid primary key,tenant_id uuid not null,user_id uuid not null,model varchar(128) not null,prompt_version varchar(64) not null,
 input_tokens int not null,output_tokens int not null,created_at timestamp with time zone default current_timestamp not null,foreign key(tenant_id,user_id) references users(tenant_id,id)
);
create table inspection_findings_review (
 assessment_id uuid primary key references ai_assessment_records,tenant_id uuid not null,reviewer uuid not null,
 outcome varchar(16) not null,reason text not null,created_at timestamp with time zone default current_timestamp not null,foreign key(tenant_id,reviewer) references users(tenant_id,id)
);
