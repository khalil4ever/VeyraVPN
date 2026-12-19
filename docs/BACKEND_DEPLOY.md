# Veyra VPN — Licensing Backend Deployment & Administration Guide

The Veyra VPN one-device licensing backend runs on **Cloudflare Workers + Cloudflare D1 (SQLite)**, providing globally distributed HTTPS-only license activation, atomic one-device binding, HMAC-SHA256 session tokens, rate limiting, and authenticated administration endpoints.

---

## 1. Live Production Instance

- **Base URL:** `https://veyra-license-api.astrova-khalil.workers.dev`
- **Worker Name:** `veyra-license-api`
- **D1 Database:** `veyra-licenses-db` (UUID: `d0ce4827-1b15-484e-95ba-d870ee05e079`)
- **Observability:** Workers Logs & Traces enabled (`backend/wrangler.jsonc`)

---

## 2. Architecture & Security Properties

- **Zero Plaintext Keys Stored:** Every license key is hashed via `HMAC-SHA256(KEY_PEPPER, "key:" + normalizedKey)` before storage. Only the last-4-character hint (`VEYRA-****-****-XXXX`) is stored for operator visibility.
- **Atomic One-Device Enforcement:** Activation executes a conditional SQL update:
  ```sql
  UPDATE licenses
  SET status = 'active', device_id_hash = ?, device_label = ?, activated_at = ?, last_auth_at = ?
  WHERE license_id = ? AND status = 'unused' AND revoked = 0 AND device_id_hash IS NULL
  ```
  If `changes !== 1`, concurrent activation races are rejected with `409 DEVICE_LIMIT_REACHED`.
- **Immediate Revocation & Device Reset:** Both `revoke` and `reset-device` increment `token_version` and invalidate existing signed device tokens on the very next `/v1/license/verify` call.
- **Rate Limiting:** D1-backed sliding window limits per hashed client IP (`15 req / 5 min` on `/activate`, `90 req / 5 min` on `/verify`).
- **Admin Auth:** All `/v1/admin/*` endpoints require a constant-time verified `Authorization: Bearer <ADMIN_API_SECRET>` header. No admin secret is ever compiled into the Android APK.

---

## 3. Redeploying or Migrating to a New Cloudflare Account

1. Install Wrangler (`npm i -g wrangler`) and sign in (`wrangler login`).
2. Create a D1 database:
   ```bash
   wrangler d1 create veyra-licenses-db
   ```
3. Put the resulting `database_id` into `backend/wrangler.jsonc`.
4. Apply the SQL schema:
   ```bash
   wrangler d1 execute veyra-licenses-db --remote --file=backend/schema.sql
   ```
5. Provision the three encrypted Worker secrets (never commit these values):
   ```bash
   cd backend
   wrangler secret put ADMIN_API_SECRET
   wrangler secret put KEY_PEPPER
   wrangler secret put TOKEN_SIGNING_SECRET
   ```
6. Deploy:
   ```bash
   wrangler deploy
   ```
7. Verify health:
   ```bash
   curl -s https://<your-worker>.workers.dev/health
   ```

---

## 4. Using the License Administration CLI (`admin/license_admin.py`)

Export your private admin credentials (stored outside git in `/home/antigravity/private/license_backend_admin.env`):

```bash
export VEYRA_LICENSE_API_URL="https://veyra-license-api.astrova-khalil.workers.dev"
export VEYRA_ADMIN_SECRET="<your-private-admin-secret>"
```

### Generate Keys (Custom Batch Sizes & Expirations)
```bash
# Generate 10 keys valid for 30 days
python3 admin/license_admin.py generate --count 10 --days 30 --export ./private/batch_30d.csv

# Generate 50 keys valid for 90 days
python3 admin/license_admin.py generate --count 50 --days 90 --customer-ref "Q1-Reseller" --export ./private/batch_90d.csv

# Generate 100 keys with an explicit UTC expiration date
python3 admin/license_admin.py generate --count 100 --expires-at 2027-12-31T23:59:59Z --export ./private/batch_2027.csv
```

### Inspect, Reset Device Binding, and Revoke
```bash
# List all keys (or filter: unused | active | revoked | expired)
python3 admin/license_admin.py list --status active

# Inspect single license + full activation history
python3 admin/license_admin.py status lic_d08fddf2df27d232

# Authorize a device reset (when a customer changes phones or reinstalls)
python3 admin/license_admin.py reset-device lic_d08fddf2df27d232 --reason "Customer upgraded phone"

# Revoke a license immediately
python3 admin/license_admin.py revoke lic_d08fddf2df27d232 --reason "Refund / abuse"

# View global recent activation & admin events
python3 admin/license_admin.py history --limit 50
```
