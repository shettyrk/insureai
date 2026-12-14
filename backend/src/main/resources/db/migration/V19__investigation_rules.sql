create table fraud_rules (
 tenant_id uuid primary key references tenants,frequency_limit int not null,lookback_days int not null,
 duplicate_weight int not null,frequency_weight int not null,amount_threshold numeric(15,2)
);
create table invoice_fingerprints (
 tenant_id uuid not null,document_id uuid not null references documents,claim_id uuid not null,fingerprint varchar(64) not null,
 primary key(tenant_id,document_id),foreign key(tenant_id,claim_id) references claims(tenant_id,id)
);
create index ix_invoice_fingerprint on invoice_fingerprints(tenant_id,fingerprint);
