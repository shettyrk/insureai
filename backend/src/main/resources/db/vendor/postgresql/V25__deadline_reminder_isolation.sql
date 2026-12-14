alter table claim_deadline_reminders enable row level security;
alter table claim_deadline_reminders force row level security;
create policy tenant_scope on claim_deadline_reminders
 using (tenant_id=nullif(current_setting('insureai.tenant',true),'')::uuid)
 with check (tenant_id=nullif(current_setting('insureai.tenant',true),'')::uuid);
