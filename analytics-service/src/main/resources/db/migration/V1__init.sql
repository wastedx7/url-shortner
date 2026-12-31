CREATE TABLE IF NOT EXISTS click_events (
    id BIGSERIAL PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    short_code VARCHAR(30) NOT NULL,
    clicked_at TIMESTAMPTZ NOT NULL,
    ip_hash VARCHAR(64) NOT NULL,
    user_agent TEXT,
    referrer TEXT
);

CREATE INDEX IF NOT EXISTS idx_click_events_short_code_time ON click_events (short_code, clicked_at);

CREATE TABLE IF NOT EXISTS daily_stats (
    short_code VARCHAR(30) NOT NULL,
    day DATE NOT NULL,
    clicks BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (short_code, day)
);
