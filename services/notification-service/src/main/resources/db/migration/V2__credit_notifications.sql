-- Phase 12: emails about customer credit
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_type_check
    CHECK (type IN ('REPORT','LOW_STOCK','RECEIPT','REFUND','TEST','CREDIT'));
