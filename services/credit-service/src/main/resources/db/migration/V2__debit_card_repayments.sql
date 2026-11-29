-- Debit cards are accepted for credit repayments too (same flow as credit cards).
DO $$
DECLARE c text;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'credit_payments'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) LIKE '%CREDIT_CARD%'
    LOOP
        EXECUTE format('ALTER TABLE credit_payments DROP CONSTRAINT %I', c);
    END LOOP;
END $$;
ALTER TABLE credit_payments ADD CONSTRAINT credit_payments_method_check
    CHECK (method IN ('CASH','CHECK','CREDIT_CARD','DEBIT_CARD'));
