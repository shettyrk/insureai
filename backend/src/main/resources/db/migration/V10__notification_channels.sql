create table notification_preferences (
 tenant_id uuid not null,user_id uuid not null,protected_phone text,email_enabled boolean not null default false,sms_enabled boolean not null default false,
 primary key(tenant_id,user_id),foreign key(tenant_id,user_id) references users(tenant_id,id)
);
create table notification_deliveries (
 id uuid primary key,notification_id uuid not null references notifications,tenant_id uuid not null,recipient uuid not null,
 channel varchar(8) not null,attempts int default 0 not null,status varchar(16) default 'READY' not null,next_attempt timestamp with time zone default current_timestamp not null,
 unique(notification_id,channel),foreign key(tenant_id,recipient) references users(tenant_id,id)
);
