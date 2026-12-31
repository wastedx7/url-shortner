CREATE TABLE IF NOT EXISTS urls (
    id BIGINT PRIMARY KEY,
    short_code VARCHAR(30) NOT NULL UNIQUE,
    long_url TEXT NOT NULL,
    user_id UUID NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX IF NOT EXISTS idx_urls_short_code ON urls (short_code);
CREATE INDEX IF NOT EXISTS idx_urls_user_id ON urls (user_id) WHERE user_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_urls_expires_at ON urls (expires_at) WHERE expires_at IS NOT NULL AND is_active = TRUE;

CREATE TABLE IF NOT EXISTS id_ranges (
    name VARCHAR(64) PRIMARY KEY,
    next_start BIGINT NOT NULL
);

INSERT INTO id_ranges (name, next_start)
VALUES ('url_short_code', 1)
ON CONFLICT (name) DO NOTHING;
