create table request_receipts(
 tenant_id uuid not null,user_id uuid not null,operation varchar(32) not null,request_key uuid not null,digest varchar(64) not null,result_id uuid not null,
 created_at timestamp with time zone default current_timestamp not null,primary key(tenant_id,user_id,operation,request_key),foreign key(tenant_id,user_id) references users(tenant_id,id)
);
