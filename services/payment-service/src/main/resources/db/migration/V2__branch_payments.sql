-- Phase 13d: every payment and refund belongs to the branch of the sale it pays.
ALTER TABLE sale_accounts    ADD COLUMN branch_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE payments         ADD COLUMN branch_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE payment_refunds  ADD COLUMN branch_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE sale_accounts    ALTER COLUMN branch_id DROP DEFAULT;
ALTER TABLE payments         ALTER COLUMN branch_id DROP DEFAULT;
ALTER TABLE payment_refunds  ALTER COLUMN branch_id DROP DEFAULT;
-- the sale's branch is authoritative: align payments with their sale (existing data is all Main Branch anyway)
CREATE INDEX idx_payments_branch ON payments (branch_id, created_at DESC);
CREATE INDEX idx_refunds_branch  ON payment_refunds (branch_id, created_at DESC);
