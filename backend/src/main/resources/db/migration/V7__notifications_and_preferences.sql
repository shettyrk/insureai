create table notification_tickets (
 digest varchar(64) primary key,session_id uuid not null references refresh_tokens,expires_at timestamp with time zone not null
);
create table tenant_settings (
 tenant_id uuid primary key references tenants,brand_name varchar(120) not null,accent varchar(7) not null,ai_enabled boolean not null default false
);
create table ai_recommendations (
 id uuid primary key,tenant_id uuid not null,customer_id uuid not null,created_at timestamp with time zone default current_timestamp not null,
 result text not null,foreign key(tenant_id,customer_id) references users(tenant_id,id)
);
