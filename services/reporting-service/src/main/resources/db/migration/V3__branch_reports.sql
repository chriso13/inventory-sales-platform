-- Phase 13e: reports per branch and overall.
-- Facts record the branch the sale, return or payment happened in. Existing facts belong to the Main Branch.
alter table sale_facts    add column branch_id uuid not null default '00000000-0000-0000-0000-0000000000b1';
alter table return_facts  add column branch_id uuid not null default '00000000-0000-0000-0000-0000000000b1';
alter table payment_facts add column branch_id uuid not null default '00000000-0000-0000-0000-0000000000b1';

create index idx_sale_facts_branch_date    on sale_facts (branch_id, completed_at);
create index idx_return_facts_branch_date  on return_facts (branch_id, returned_at);
create index idx_payment_facts_branch_date on payment_facts (branch_id, received_at);

-- A report is for one branch, or for the whole business (branch_id null). The currency is the one its amounts are in.
alter table reports add column branch_id   uuid;
alter table reports add column branch_name varchar(120);
alter table reports add column currency    varchar(3) not null default 'USD';
create index idx_reports_branch on reports (branch_id);
