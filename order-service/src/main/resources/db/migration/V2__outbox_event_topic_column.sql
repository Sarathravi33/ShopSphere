-- The outbox now serves more than one topic (order-events for ORDER_COMPLETED,
-- shipment-requests for SHIPMENT_REQUESTED, Phase 7) — each row carries its own
-- destination instead of OutboxPoller assuming a single hardcoded topic.
ALTER TABLE outbox_event ADD COLUMN topic VARCHAR(64);
UPDATE outbox_event SET topic = 'order-events' WHERE topic IS NULL;
ALTER TABLE outbox_event ALTER COLUMN topic SET NOT NULL;
