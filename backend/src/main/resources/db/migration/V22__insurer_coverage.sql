alter table policies alter column product_id drop not null;
alter table policies alter column price drop not null;
alter table policies add column external_ref varchar(64);
alter table policies add column external_vertical varchar(8);
alter table policies add constraint coverage_source check (
 (external_ref is null and external_vertical is null and product_id is not null and price is not null)
 or (external_ref is not null and external_vertical is not null and external_vertical in ('MOTOR','HEALTH') and product_id is null and price is null)
);
create unique index policy_partner_reference on policies(tenant_id,owner_id,external_ref);
create index assessment_by_document on ai_assessment_records(tenant_id,document_id,created_at desc,id desc);
