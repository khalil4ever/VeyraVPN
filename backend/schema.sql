-- Veyra VPN One-Device Licensing Schema (Cloudflare D1 / SQLite)

CREATE TABLE IF NOT EXISTS licenses (
    license_id TEXT PRIMARY KEY,
    key_hash TEXT NOT NULL UNIQUE,
    key_hint TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'unused',
    device_id_hash TEXT,
    device_label TEXT,
    created_at TEXT NOT NULL,
    activated_at TEXT,
    expires_at TEXT,
    duration_days INTEGER,
    revoked INTEGER NOT NULL DEFAULT 0,
    revoked_at TEXT,
    revoke_reason TEXT,
    last_auth_at TEXT,
    customer_ref TEXT,
    token_version INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_licenses_status ON licenses(status);
CREATE INDEX IF NOT EXISTS idx_licenses_device ON licenses(device_id_hash);
CREATE INDEX IF NOT EXISTS idx_licenses_created ON licenses(created_at DESC);

CREATE TABLE IF NOT EXISTS activation_history (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    license_id TEXT NOT NULL,
    event_type TEXT NOT NULL,
    device_id_hash TEXT,
    client_ip_hash TEXT,
    detail TEXT,
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_history_license ON activation_history(license_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_history_created ON activation_history(created_at DESC);

CREATE TABLE IF NOT EXISTS rate_limits (
    bucket_key TEXT PRIMARY KEY,
    count INTEGER NOT NULL,
    reset_at INTEGER NOT NULL
);
