/**
 * Veyra VPN — One-Device License Activation Backend (Cloudflare Workers + D1)
 *
 * Environment bindings required:
 *   - env.DB                   (Cloudflare D1 database)
 *   - env.ADMIN_API_SECRET     (Secret: bearer token for /v1/admin/* endpoints)
 *   - env.KEY_PEPPER           (Secret: HMAC pepper for hashing license keys & device IDs)
 *   - env.TOKEN_SIGNING_SECRET (Secret: HMAC-SHA256 signing key for device-bound session tokens)
 */

const KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // Crockford-like unambiguous 32-char alphabet
const TOKEN_TTL_SECONDS = 24 * 60 * 60; // 24 hours; silently refreshed on /v1/license/verify

function jsonResponse(payload, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      "Strict-Transport-Security": "max-age=63072000; includeSubDomains; preload",
      ...extraHeaders,
    },
  });
}

function nowIso() {
  return new Date().toISOString();
}

function normalizeLicenseKey(raw) {
  return String(raw || "")
    .trim()
    .toUpperCase()
    .replace(/\s+/g, "");
}

function toHex(buffer) {
  return Array.from(new Uint8Array(buffer))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function base64UrlEncodeBytes(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function base64UrlEncodeStr(str) {
  return base64UrlEncodeBytes(new TextEncoder().encode(str));
}

function base64UrlDecodeToBytes(b64u) {
  const padded = b64u.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((b64u.length + 3) % 4);
  const bin = atob(padded);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

async function hmacSha256Hex(secret, message) {
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(message));
  return toHex(sig);
}

async function hmacSha256Bytes(secret, message) {
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  return new Uint8Array(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(message)));
}

function timingSafeEqualStrings(a, b) {
  const ba = new TextEncoder().encode(String(a || ""));
  const bb = new TextEncoder().encode(String(b || ""));
  if (ba.length !== bb.length) return false;
  let diff = 0;
  for (let i = 0; i < ba.length; i++) {
    diff |= ba[i] ^ bb[i];
  }
  return diff === 0;
}

async function signDeviceToken(secret, claims) {
  const header = base64UrlEncodeStr(JSON.stringify({ alg: "HS256", typ: "VEYRA-LIC" }));
  const payload = base64UrlEncodeStr(JSON.stringify(claims));
  const data = `${header}.${payload}`;
  const sig = base64UrlEncodeBytes(await hmacSha256Bytes(secret, data));
  return `${data}.${sig}`;
}

async function verifyDeviceToken(secret, token) {
  const parts = String(token || "").split(".");
  if (parts.length !== 3) return null;
  const [header, payload, sig] = parts;
  const data = `${header}.${payload}`;
  const expectedSig = base64UrlEncodeBytes(await hmacSha256Bytes(secret, data));
  if (!timingSafeEqualStrings(sig, expectedSig)) return null;
  try {
    const json = new TextDecoder().decode(base64UrlDecodeToBytes(payload));
    const claims = JSON.parse(json);
    if (!claims || typeof claims.lid !== "string" || typeof claims.dvh !== "string") return null;
    return claims;
  } catch {
    return null;
  }
}

function generateRandomKey(prefix = "VEYRA") {
  const bytes = new Uint8Array(12);
  crypto.getRandomValues(bytes);
  const chars = Array.from(bytes, (b) => KEY_ALPHABET[b % KEY_ALPHABET.length]);
  const g1 = chars.slice(0, 4).join("");
  const g2 = chars.slice(4, 8).join("");
  const g3 = chars.slice(8, 12).join("");
  const cleanPrefix = String(prefix || "VEYRA").toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 8) || "VEYRA";
  return `${cleanPrefix}-${g1}-${g2}-${g3}`;
}

function makeKeyHint(key) {
  const parts = key.split("-");
  if (parts.length >= 2) {
    return `${parts[0]}-****-****-${parts[parts.length - 1]}`;
  }
  return `****${key.slice(-4)}`;
}

function generateLicenseId() {
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  return `lic_${toHex(bytes)}`;
}

function isExpired(expiresAt) {
  if (!expiresAt) return false;
  const ts = Date.parse(expiresAt);
  if (Number.isNaN(ts)) return false;
  return Date.now() >= ts;
}

async function hashClientIp(env, request) {
  const ip = request.headers.get("CF-Connecting-IP") || request.headers.get("X-Forwarded-For") || "unknown";
  return (await hmacSha256Hex(env.KEY_PEPPER, `ip:${ip}`)).slice(0, 24);
}

async function checkRateLimit(env, bucketPrefix, clientIpHash, maxRequests, windowMs) {
  const now = Date.now();
  const windowBucket = Math.floor(now / windowMs);
  const bucketKey = `${bucketPrefix}:${clientIpHash}:${windowBucket}`;
  const resetAt = (windowBucket + 1) * windowMs;

  await env.DB.prepare(
    `INSERT INTO rate_limits (bucket_key, count, reset_at)
     VALUES (?, 1, ?)
     ON CONFLICT(bucket_key) DO UPDATE SET count = count + 1`
  )
    .bind(bucketKey, resetAt)
    .run();

  const row = await env.DB.prepare("SELECT count, reset_at FROM rate_limits WHERE bucket_key = ?")
    .bind(bucketKey)
    .first();

  // Opportunistic cleanup of expired buckets (~5% of requests)
  if ((now & 31) === 0) {
    await env.DB.prepare("DELETE FROM rate_limits WHERE reset_at < ?").bind(now - windowMs).run();
  }

  const count = row?.count || 1;
  return {
    allowed: count <= maxRequests,
    remaining: Math.max(0, maxRequests - count),
    retryAfterSec: Math.max(1, Math.ceil((resetAt - now) / 1000)),
  };
}

async function recordHistory(env, licenseId, eventType, deviceIdHash, clientIpHash, detail) {
  await env.DB.prepare(
    `INSERT INTO activation_history (license_id, event_type, device_id_hash, client_ip_hash, detail, created_at)
     VALUES (?, ?, ?, ?, ?, ?)`
  )
    .bind(licenseId, eventType, deviceIdHash || null, clientIpHash || null, detail || null, nowIso())
    .run();
}

function formatPublicLicense(row) {
  return {
    license_id: row.license_id,
    key_hint: row.key_hint,
    status: row.revoked ? "revoked" : isExpired(row.expires_at) ? "expired" : row.status,
    activated_at: row.activated_at,
    expires_at: row.expires_at,
    duration_days: row.duration_days,
    last_auth_at: row.last_auth_at,
    customer_ref: row.customer_ref || "",
    device_bound: Boolean(row.device_id_hash),
  };
}

function isAdminAuthorized(request, env) {
  if (!env.ADMIN_API_SECRET || env.ADMIN_API_SECRET.length < 16) return false;
  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ")) return false;
  const token = auth.slice("Bearer ".length).trim();
  return timingSafeEqualStrings(token, env.ADMIN_API_SECRET);
}

async function parseJsonBody(request) {
  try {
    return await request.json();
  } catch {
    return null;
  }
}

async function handleActivate(request, env, clientIpHash) {
  const rl = await checkRateLimit(env, "activate", clientIpHash, 15, 5 * 60 * 1000);
  if (!rl.allowed) {
    return jsonResponse(
      { error: "RATE_LIMITED", message: "Too many activation attempts. Please try again later." },
      429,
      { "Retry-After": String(rl.retryAfterSec) }
    );
  }

  const body = await parseJsonBody(request);
  if (!body) {
    return jsonResponse({ error: "BAD_REQUEST", message: "Invalid JSON request body." }, 400);
  }

  const normalizedKey = normalizeLicenseKey(body.license_key);
  const installationId = String(body.installation_id || "").trim();
  const deviceLabel = String(body.device_label || "Android Device").trim().slice(0, 80);

  if (normalizedKey.length < 10 || normalizedKey.length > 64) {
    return jsonResponse({ error: "INVALID_FORMAT", message: "Please enter a valid Veyra license key." }, 400);
  }
  if (installationId.length < 16 || installationId.length > 128) {
    return jsonResponse({ error: "INVALID_DEVICE", message: "Invalid installation identifier." }, 400);
  }

  const keyHash = await hmacSha256Hex(env.KEY_PEPPER, `key:${normalizedKey}`);
  const deviceIdHash = await hmacSha256Hex(env.KEY_PEPPER, `dev:${installationId}`);

  const row = await env.DB.prepare("SELECT * FROM licenses WHERE key_hash = ?").bind(keyHash).first();
  if (!row) {
    return jsonResponse(
      { error: "INVALID_KEY", message: "License key not recognized. Check the key and try again." },
      404
    );
  }

  if (row.revoked === 1 || row.status === "revoked") {
    await recordHistory(env, row.license_id, "rejected_revoked", deviceIdHash, clientIpHash, "Attempt on revoked key");
    return jsonResponse(
      { error: "LICENSE_REVOKED", message: "This license key has been revoked by the administrator." },
      403
    );
  }

  if (isExpired(row.expires_at)) {
    if (row.status !== "expired") {
      await env.DB.prepare("UPDATE licenses SET status = 'expired' WHERE license_id = ?").bind(row.license_id).run();
    }
    await recordHistory(env, row.license_id, "rejected_expired", deviceIdHash, clientIpHash, `Expired at ${row.expires_at}`);
    return jsonResponse(
      { error: "LICENSE_EXPIRED", message: "This license key has expired. Contact support to renew." },
      403
    );
  }

  const now = nowIso();

  // Case 1: Already bound to THIS exact device installation (idempotent re-activation)
  if (row.device_id_hash && timingSafeEqualStrings(row.device_id_hash, deviceIdHash)) {
    await env.DB.prepare("UPDATE licenses SET last_auth_at = ?, device_label = ? WHERE license_id = ?")
      .bind(now, deviceLabel, row.license_id)
      .run();
    await recordHistory(env, row.license_id, "reactivated_same_device", deviceIdHash, clientIpHash, deviceLabel);
    const refreshed = await env.DB.prepare("SELECT * FROM licenses WHERE license_id = ?").bind(row.license_id).first();
    const token = await issueTokenForRow(env, refreshed, deviceIdHash);
    return jsonResponse({
      activated: true,
      rebound: false,
      token,
      license: formatPublicLicense(refreshed),
    });
  }

  // Case 2: Already bound to ANOTHER device
  if (row.device_id_hash) {
    await recordHistory(env, row.license_id, "rejected_other_device", deviceIdHash, clientIpHash, deviceLabel);
    return jsonResponse(
      {
        error: "DEVICE_LIMIT_REACHED",
        message: "This license key is already activated on another device. Each key supports one device only.",
      },
      409
    );
  }

  // Case 3: Unused key -> atomic conditional bind enforcing one-device-only under concurrency
  const computedExpiresAt = row.expires_at
    ? row.expires_at
    : (row.duration_days && Number(row.duration_days) > 0
        ? new Date(Date.now() + Number(row.duration_days) * 24 * 60 * 60 * 1000).toISOString()
        : null);

  const bindResult = await env.DB.prepare(
    `UPDATE licenses
     SET status = 'active',
         device_id_hash = ?,
         device_label = ?,
         activated_at = ?,
         expires_at = ?,
         last_auth_at = ?
     WHERE license_id = ?
       AND status = 'unused'
       AND revoked = 0
       AND device_id_hash IS NULL`
  )
    .bind(deviceIdHash, deviceLabel, now, computedExpiresAt, now, row.license_id)
    .run();

  if (!bindResult.meta || bindResult.meta.changes !== 1) {
    await recordHistory(env, row.license_id, "rejected_other_device", deviceIdHash, clientIpHash, "Atomic race rejected");
    return jsonResponse(
      {
        error: "DEVICE_LIMIT_REACHED",
        message: "This license key was just activated on another device.",
      },
      409
    );
  }

  await recordHistory(env, row.license_id, "activated", deviceIdHash, clientIpHash, deviceLabel);
  const updated = await env.DB.prepare("SELECT * FROM licenses WHERE license_id = ?").bind(row.license_id).first();
  const token = await issueTokenForRow(env, updated, deviceIdHash);
  return jsonResponse({
    activated: true,
    rebound: false,
    token,
    license: formatPublicLicense(updated),
  });
}

async function issueTokenForRow(env, row, deviceIdHash) {
  const nowSec = Math.floor(Date.now() / 1000);
  return signDeviceToken(env.TOKEN_SIGNING_SECRET, {
    lid: row.license_id,
    dvh: deviceIdHash,
    tv: row.token_version,
    kh: row.key_hint,
    iat: nowSec,
    exp: nowSec + TOKEN_TTL_SECONDS,
  });
}

async function handleVerify(request, env, clientIpHash) {
  const rl = await checkRateLimit(env, "verify", clientIpHash, 90, 5 * 60 * 1000);
  if (!rl.allowed) {
    return jsonResponse(
      { error: "RATE_LIMITED", message: "Too many verification requests." },
      429,
      { "Retry-After": String(rl.retryAfterSec) }
    );
  }

  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ")) {
    return jsonResponse({ valid: false, error: "MISSING_TOKEN", message: "Authorization token required." }, 401);
  }
  const token = auth.slice("Bearer ".length).trim();
  const body = await parseJsonBody(request);
  const installationId = String(body?.installation_id || "").trim();
  if (installationId.length < 16) {
    return jsonResponse({ valid: false, error: "INVALID_DEVICE", message: "Missing installation identifier." }, 400);
  }

  const claims = await verifyDeviceToken(env.TOKEN_SIGNING_SECRET, token);
  if (!claims) {
    return jsonResponse({ valid: false, error: "INVALID_TOKEN", message: "Invalid license session token." }, 401);
  }

  const deviceIdHash = await hmacSha256Hex(env.KEY_PEPPER, `dev:${installationId}`);
  if (!timingSafeEqualStrings(claims.dvh, deviceIdHash)) {
    return jsonResponse({ valid: false, error: "DEVICE_MISMATCH", message: "Token does not match this device." }, 403);
  }

  const row = await env.DB.prepare("SELECT * FROM licenses WHERE license_id = ?").bind(claims.lid).first();
  if (!row) {
    return jsonResponse({ valid: false, error: "NOT_FOUND", message: "License record no longer exists." }, 401);
  }
  if (row.revoked === 1 || row.status === "revoked") {
    return jsonResponse({ valid: false, error: "LICENSE_REVOKED", message: "License has been revoked." }, 403);
  }
  if (isExpired(row.expires_at)) {
    if (row.status !== "expired") {
      await env.DB.prepare("UPDATE licenses SET status = 'expired' WHERE license_id = ?").bind(row.license_id).run();
    }
    return jsonResponse({ valid: false, error: "LICENSE_EXPIRED", message: "License has expired." }, 403);
  }
  if (!row.device_id_hash || !timingSafeEqualStrings(row.device_id_hash, deviceIdHash)) {
    return jsonResponse(
      { valid: false, error: "DEVICE_RESET", message: "Device binding was reset. Please re-activate your license." },
      403
    );
  }
  if (row.token_version !== claims.tv) {
    return jsonResponse(
      { valid: false, error: "SESSION_REVOKED", message: "License session invalidated. Please re-activate." },
      403
    );
  }

  const now = nowIso();
  await env.DB.prepare("UPDATE licenses SET last_auth_at = ? WHERE license_id = ?").bind(now, row.license_id).run();
  const refreshedRow = { ...row, last_auth_at: now };
  const freshToken = await issueTokenForRow(env, refreshedRow, deviceIdHash);

  return jsonResponse({
    valid: true,
    token: freshToken,
    license: formatPublicLicense(refreshedRow),
  });
}

async function handleAdminGenerate(request, env, clientIpHash) {
  const body = await parseJsonBody(request);
  if (!body) return jsonResponse({ error: "BAD_REQUEST", message: "Invalid JSON body." }, 400);

  const count = Math.min(500, Math.max(1, Number.parseInt(body.count ?? 1, 10) || 1));
  const prefix = body.prefix || "VEYRA";
  const customerRef = String(body.customer_ref || "").trim().slice(0, 120);

  let expiresAt = null;
  let durationDays = null;
  if (body.expires_at) {
    const parsed = Date.parse(body.expires_at);
    if (Number.isNaN(parsed)) {
      return jsonResponse({ error: "INVALID_DATE", message: "Invalid expires_at ISO-8601 date." }, 400);
    }
    expiresAt = new Date(parsed).toISOString();
  } else if (body.expires_in_days !== undefined && body.expires_in_days !== null) {
    const days = Number.parseInt(body.expires_in_days, 10);
    if (!Number.isFinite(days) || days <= 0 || days > 3650) {
      return jsonResponse({ error: "INVALID_DAYS", message: "expires_in_days must be between 1 and 3650." }, 400);
    }
    durationDays = days;
    // Start countdown on first device activation by default so short passes (1-day, 3-day, etc.)
    // do not expire while sitting unused in inventory. Set fixed_expiry: true to expire from creation.
    if (body.fixed_expiry === true) {
      expiresAt = new Date(Date.now() + days * 24 * 60 * 60 * 1000).toISOString();
    }
  }

  const created = [];
  const createdAt = nowIso();

  for (let i = 0; i < count; i++) {
    const plaintextKey = generateRandomKey(prefix);
    const licenseId = generateLicenseId();
    const keyHash = await hmacSha256Hex(env.KEY_PEPPER, `key:${plaintextKey}`);
    const keyHint = makeKeyHint(plaintextKey);

    await env.DB.prepare(
      `INSERT INTO licenses (
        license_id, key_hash, key_hint, status, created_at, expires_at, duration_days, revoked, customer_ref, token_version
      ) VALUES (?, ?, ?, 'unused', ?, ?, ?, 0, ?, 1)`
    )
      .bind(licenseId, keyHash, keyHint, createdAt, expiresAt, durationDays, customerRef || null)
      .run();

    await recordHistory(
      env,
      licenseId,
      "generated",
      null,
      clientIpHash,
      `expires_at=${expiresAt || "never"}; customer_ref=${customerRef || "-"}`
    );

    created.push({
      license_id: licenseId,
      license_key: plaintextKey,
      key_hint: keyHint,
      status: "unused",
      created_at: createdAt,
      expires_at: expiresAt,
      duration_days: durationDays,
      customer_ref: customerRef,
    });
  }

  return jsonResponse({ count: created.length, licenses: created }, 201);
}

async function handleAdminList(request, env) {
  const url = new URL(request.url);
  const statusFilter = (url.searchParams.get("status") || "all").toLowerCase();
  const limit = Math.min(500, Math.max(1, Number.parseInt(url.searchParams.get("limit") || "200", 10) || 200));

  let stmt;
  if (statusFilter === "all") {
    stmt = env.DB.prepare("SELECT * FROM licenses ORDER BY created_at DESC LIMIT ?").bind(limit);
  } else if (statusFilter === "revoked") {
    stmt = env.DB.prepare("SELECT * FROM licenses WHERE revoked = 1 ORDER BY created_at DESC LIMIT ?").bind(limit);
  } else {
    stmt = env.DB.prepare("SELECT * FROM licenses WHERE status = ? AND revoked = 0 ORDER BY created_at DESC LIMIT ?")
      .bind(statusFilter, limit);
  }

  const { results } = await stmt.all();
  const licenses = (results || []).map((row) => ({
    license_id: row.license_id,
    key_hint: row.key_hint,
    status: row.revoked ? "revoked" : isExpired(row.expires_at) ? "expired" : row.status,
    device_bound: Boolean(row.device_id_hash),
    device_id_prefix: row.device_id_hash ? row.device_id_hash.slice(0, 12) : null,
    device_label: row.device_label,
    created_at: row.created_at,
    activated_at: row.activated_at,
    expires_at: row.expires_at,
    duration_days: row.duration_days,
    revoked: Boolean(row.revoked),
    revoked_at: row.revoked_at,
    revoke_reason: row.revoke_reason,
    last_auth_at: row.last_auth_at,
    customer_ref: row.customer_ref,
  }));

  return jsonResponse({ count: licenses.length, licenses });
}

async function handleAdminDetail(licenseId, env) {
  const row = await env.DB.prepare("SELECT * FROM licenses WHERE license_id = ?").bind(licenseId).first();
  if (!row) return jsonResponse({ error: "NOT_FOUND", message: "License not found." }, 404);

  const hist = await env.DB.prepare(
    "SELECT id, event_type, substr(device_id_hash, 1, 12) AS device_id_prefix, detail, created_at FROM activation_history WHERE license_id = ? ORDER BY id DESC LIMIT 100"
  )
    .bind(licenseId)
    .all();

  return jsonResponse({
    license: {
      license_id: row.license_id,
      key_hint: row.key_hint,
      status: row.revoked ? "revoked" : isExpired(row.expires_at) ? "expired" : row.status,
      device_bound: Boolean(row.device_id_hash),
      device_id_prefix: row.device_id_hash ? row.device_id_hash.slice(0, 12) : null,
      device_label: row.device_label,
      created_at: row.created_at,
      activated_at: row.activated_at,
      expires_at: row.expires_at,
      duration_days: row.duration_days,
      revoked: Boolean(row.revoked),
      revoked_at: row.revoked_at,
      revoke_reason: row.revoke_reason,
      last_auth_at: row.last_auth_at,
      customer_ref: row.customer_ref,
      token_version: row.token_version,
    },
    history: hist.results || [],
  });
}

async function handleAdminRevoke(licenseId, request, env, clientIpHash) {
  const body = (await parseJsonBody(request)) || {};
  const reason = String(body.reason || "Revoked by administrator").trim().slice(0, 200);
  const now = nowIso();
  const res = await env.DB.prepare(
    `UPDATE licenses
     SET revoked = 1, status = 'revoked', revoked_at = ?, revoke_reason = ?, token_version = token_version + 1
     WHERE license_id = ?`
  )
    .bind(now, reason, licenseId)
    .run();

  if (!res.meta || res.meta.changes === 0) {
    return jsonResponse({ error: "NOT_FOUND", message: "License not found." }, 404);
  }
  await recordHistory(env, licenseId, "revoked", null, clientIpHash, reason);
  return jsonResponse({ ok: true, license_id: licenseId, status: "revoked", revoked_at: now, reason });
}

async function handleAdminResetDevice(licenseId, request, env, clientIpHash) {
  const body = (await parseJsonBody(request)) || {};
  const reason = String(body.reason || "Admin device reset").trim().slice(0, 200);
  const row = await env.DB.prepare("SELECT * FROM licenses WHERE license_id = ?").bind(licenseId).first();
  if (!row) return jsonResponse({ error: "NOT_FOUND", message: "License not found." }, 404);
  if (row.revoked === 1) {
    return jsonResponse({ error: "LICENSE_REVOKED", message: "Cannot reset device binding on a revoked key." }, 400);
  }

  await env.DB.prepare(
    `UPDATE licenses
     SET status = 'unused',
         device_id_hash = NULL,
         device_label = NULL,
         activated_at = NULL,
         token_version = token_version + 1
     WHERE license_id = ?`
  )
    .bind(licenseId)
    .run();

  await recordHistory(env, licenseId, "device_reset", row.device_id_hash, clientIpHash, reason);
  return jsonResponse({ ok: true, license_id: licenseId, status: "unused", message: "Device binding cleared." });
}

async function handleAdminHistory(request, env) {
  const url = new URL(request.url);
  const limit = Math.min(200, Math.max(1, Number.parseInt(url.searchParams.get("limit") || "50", 10) || 50));
  const { results } = await env.DB.prepare(
    `SELECT h.id, h.license_id, l.key_hint, h.event_type, substr(h.device_id_hash, 1, 12) AS device_id_prefix, h.detail, h.created_at
     FROM activation_history h
     LEFT JOIN licenses l ON l.license_id = h.license_id
     ORDER BY h.id DESC
     LIMIT ?`
  )
    .bind(limit)
    .all();
  return jsonResponse({ count: (results || []).length, events: results || [] });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";

    if (request.method === "GET" && path === "/health") {
      return jsonResponse({ ok: true, service: "veyra-license-api", version: "1.0.0", time: nowIso() });
    }

    const clientIpHash = await hashClientIp(env, request);

    if (request.method === "POST" && path === "/v1/license/activate") {
      return handleActivate(request, env, clientIpHash);
    }

    if (request.method === "POST" && path === "/v1/license/verify") {
      return handleVerify(request, env, clientIpHash);
    }

    if (path.startsWith("/v1/admin/")) {
      if (!isAdminAuthorized(request, env)) {
        return jsonResponse({ error: "UNAUTHORIZED", message: "Administrator authentication required." }, 401);
      }

      if (request.method === "POST" && path === "/v1/admin/licenses/generate") {
        return handleAdminGenerate(request, env, clientIpHash);
      }
      if (request.method === "GET" && path === "/v1/admin/licenses") {
        return handleAdminList(request, env);
      }
      if (request.method === "GET" && path === "/v1/admin/history") {
        return handleAdminHistory(request, env);
      }

      const detailMatch = path.match(/^\/v1\/admin\/licenses\/([a-zA-Z0-9_-]+)$/);
      if (request.method === "GET" && detailMatch) {
        return handleAdminDetail(detailMatch[1], env);
      }

      const revokeMatch = path.match(/^\/v1\/admin\/licenses\/([a-zA-Z0-9_-]+)\/revoke$/);
      if (request.method === "POST" && revokeMatch) {
        return handleAdminRevoke(revokeMatch[1], request, env, clientIpHash);
      }

      const resetMatch = path.match(/^\/v1\/admin\/licenses\/([a-zA-Z0-9_-]+)\/reset-device$/);
      if (request.method === "POST" && resetMatch) {
        return handleAdminResetDevice(resetMatch[1], request, env, clientIpHash);
      }
    }

    return jsonResponse({ error: "NOT_FOUND", message: "Endpoint not found." }, 404);
  },
};
