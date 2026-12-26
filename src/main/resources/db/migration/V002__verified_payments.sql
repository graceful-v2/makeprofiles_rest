ALTER TABLE payment_orders
    ADD COLUMN provider_payment_id VARCHAR(100) NULL,
    ADD UNIQUE INDEX mp_payment_provider_id (provider_payment_id);
