do $$
declare rel text;
begin
 foreach rel in array array['claim_history','ai_conversations','ai_messages','ai_usage_logs','inspection_findings_review','customer_addresses','family_members','consent_records','customer_documents','customer_kyc']
 loop
 execute format('alter table %I enable row level security',rel);
 execute format('alter table %I force row level security',rel);
 execute format('create policy tenant_scope on %I using (tenant_id=nullif(current_setting(''insureai.tenant'',true),'''')::uuid) with check (tenant_id=nullif(current_setting(''insureai.tenant'',true),'''')::uuid)',rel);
 end loop;
end $$;
