CREATE TABLE payments (
    id                    BIGSERIAL PRIMARY KEY,
    order_id              BIGINT NOT NULL,
    amount                NUMERIC(12, 2) NOT NULL CHECK (amount >= 0),
    status                VARCHAR(16) NOT NULL,
    gateway_transaction_id VARCHAR(64),
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_payments_order_id ON payments (order_id);
