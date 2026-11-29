-- Phase 16: accounts receivable. A head-office write-off clears an overdue purchase as a bad debt.
DO $$
DECLARE c text;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'credit_purchases'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%REVERSED%'
    LOOP
        EXECUTE format('ALTER TABLE credit_purchases DROP CONSTRAINT %I', c);
    END LOOP;
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'credit_transactions'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%PAYMENT_FAILED%'
    LOOP
        EXECUTE format('ALTER TABLE credit_transactions DROP CONSTRAINT %I', c);
    END LOOP;
END $$;
ALTER TABLE credit_purchases ADD CONSTRAINT credit_purchases_status_check
    CHECK (status IN ('OPEN','PAID','REVERSED','WRITTEN_OFF'));
ALTER TABLE credit_transactions ADD CONSTRAINT credit_transactions_type_check
    CHECK (type IN ('ACCOUNT_OPENED','LIMIT_CHANGE','PURCHASE','REPAYMENT','REVERSAL','STATUS_CHANGE',
                    'PAYMENT_FAILED','WRITE_OFF'));

ALTER TABLE credit_purchases ADD COLUMN written_off        NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (written_off >= 0);
ALTER TABLE credit_purchases ADD COLUMN written_off_at     TIMESTAMPTZ;
ALTER TABLE credit_purchases ADD COLUMN written_off_by     VARCHAR(120);
ALTER TABLE credit_purchases ADD COLUMN write_off_reason   VARCHAR(300);
ALTER TABLE credit_accounts  ADD COLUMN total_written_off  NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (total_written_off >= 0);
