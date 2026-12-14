-- One reminder per claim and insurer deadline step (see FilingDeadlines).
create table claim_deadline_reminders (
 tenant_id uuid not null,claim_id uuid not null,step varchar(32) not null,
 due_on date not null,sent_at timestamp with time zone default current_timestamp not null,
 primary key(tenant_id,claim_id,step),foreign key(tenant_id,claim_id) references claims(tenant_id,id)
);
