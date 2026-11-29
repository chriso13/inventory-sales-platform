-- Phase 13d: customers and credit accounts stay shared by the whole business, but every credit purchase,
-- repayment and ledger line records the branch where it happened. Existing rows belong to the Main Branch.
-- (credit_transactions is append-only: a column default is a catalog change, it does not update any row.)
ALTER TABLE credit_sale_refs     ADD COLUMN branch_id UUID DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE credit_purchases     ADD COLUMN branch_id UUID DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE credit_payments      ADD COLUMN branch_id UUID DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE credit_transactions  ADD COLUMN branch_id UUID DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE credit_sale_refs     ALTER COLUMN branch_id DROP DEFAULT;
ALTER TABLE credit_purchases     ALTER COLUMN branch_id DROP DEFAULT;
ALTER TABLE credit_payments      ALTER COLUMN branch_id DROP DEFAULT;
ALTER TABLE credit_transactions  ALTER COLUMN branch_id DROP DEFAULT;   -- stays NULL for account-level changes
CREATE INDEX idx_credit_purchases_branch ON credit_purchases (branch_id, purchased_at DESC);
CREATE INDEX idx_credit_payments_branch  ON credit_payments (branch_id, created_at DESC);
