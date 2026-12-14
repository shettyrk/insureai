alter table product_versions add column rating_factors text default '[]' not null;
create table policy_renewals (
 tenant_id uuid not null, prior_policy uuid not null, application uuid not null, created_at timestamp with time zone default current_timestamp not null,
 primary key(tenant_id,prior_policy),foreign key(tenant_id,prior_policy) references policies(tenant_id,id),foreign key(tenant_id,application) references policies(tenant_id,id)
);
