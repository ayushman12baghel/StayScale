-- StayScale Part 4: Transactional Outbox, Idempotent Consumer Registry, Async Receipts & DLT Log

CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(120) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload JSONB NOT NULL,
    trace_id VARCHAR(64),
    published BOOLEAN NOT NULL DEFAULT FALSE,
    attempts INTEGER NOT NULL DEFAULT 0,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at TIMESTAMPTZ
);

-- Covering partial index keeps the 500ms relay poll query fast even as historical rows grow.
CREATE INDEX idx_outbox_unpublished_created
    ON outbox_events (created_at ASC)
    WHERE published = FALSE;

CREATE INDEX idx_outbox_created_desc
    ON outbox_events (created_at DESC);

CREATE TABLE processed_events (
    event_id UUID NOT NULL,
    consumer_group VARCHAR(100) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (event_id, consumer_group)
);

CREATE TABLE booking_receipts (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL UNIQUE REFERENCES bookings(id) ON DELETE CASCADE,
    event_id UUID NOT NULL,
    user_id VARCHAR(120) NOT NULL,
    recipient_email VARCHAR(180) NOT NULL,
    subject VARCHAR(220) NOT NULL,
    receipt_summary TEXT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DISPATCHED',
    dispatched_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_booking_receipts_user_dispatched
    ON booking_receipts (user_id, dispatched_at DESC);

CREATE TABLE dlt_events (
    id UUID PRIMARY KEY,
    topic VARCHAR(160) NOT NULL,
    original_topic VARCHAR(160),
    partition_id INTEGER,
    offset_id BIGINT,
    event_key VARCHAR(120),
    event_type VARCHAR(64),
    error_message TEXT,
    payload JSONB NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_dlt_events_received_desc
    ON dlt_events (received_at DESC);
