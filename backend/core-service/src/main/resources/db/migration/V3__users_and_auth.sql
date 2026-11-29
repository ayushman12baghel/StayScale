-- StayScale Multi-User Authentication: Traveler & Admin Accounts
-- Kept compatible with bookings.user_id (VARCHAR(120)) from V2.

CREATE TABLE users (
    id VARCHAR(120) PRIMARY KEY,
    email VARCHAR(180) NOT NULL UNIQUE,
    full_name VARCHAR(160) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(32) NOT NULL DEFAULT 'TRAVELER' CHECK (role IN ('TRAVELER', 'ADMIN')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_users_email_lower
    ON users (LOWER(email));
