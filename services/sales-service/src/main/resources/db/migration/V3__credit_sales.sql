-- Phase 12: sales paid with the customer's credit line
ALTER TABLE sales ADD COLUMN on_credit BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE sales ADD COLUMN credit_due_date DATE;
