create extension if not exists vector;
alter table ai_document_chunks add column embedding vector(1536);
do $$
declare rel text;
begin
 foreach rel in array array['customer_profiles','product_versions','policies','inspections','policy_payments','claims','documents','audit_logs','notifications','ai_knowledge_documents','ai_document_chunks','ai_assessment_records']
 loop
   execute format('alter table %I enable row level security',rel);
   execute format('alter table %I force row level security',rel);
   execute format('create policy tenant_scope on %I using (tenant_id = nullif(current_setting(''insureai.tenant'',true),'''')::uuid) with check (tenant_id = nullif(current_setting(''insureai.tenant'',true),'''')::uuid)',rel);
 end loop;
end $$;
