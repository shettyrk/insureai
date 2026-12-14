do $$
declare rel text;
begin
 foreach rel in array array['tenant_settings','ai_recommendations','policy_renewals']
 loop
 execute format('alter table %I enable row level security',rel);
 execute format('alter table %I force row level security',rel);
 execute format('create policy tenant_scope on %I using (tenant_id=nullif(current_setting(''insureai.tenant'',true),'''')::uuid) with check (tenant_id=nullif(current_setting(''insureai.tenant'',true),'''')::uuid)',rel);
 end loop;
end $$;
