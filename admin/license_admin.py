#!/usr/bin/env python3
"""
Veyra VPN — License Administration Utility

Secure CLI for managing one-device license keys via the Veyra Licensing Backend.

Environment variables (or pass --url / --secret):
  VEYRA_LICENSE_API_URL   e.g. https://veyra-license-api.astrova-khalil.workers.dev
  VEYRA_ADMIN_SECRET      Administrator bearer secret (never commit to git)

Examples:
  python3 admin/license_admin.py generate --count 20 --days 60 --export /path/to/private/keys.csv
  python3 admin/license_admin.py generate --count 50 --days 30 --customer-ref "Batch-Jan"
  python3 admin/license_admin.py generate --count 10 --expires-at 2027-06-30T23:59:59Z
  python3 admin/license_admin.py list --status active
  python3 admin/license_admin.py status lic_abc123
  python3 admin/license_admin.py reset-device lic_abc123 --reason "Customer replaced phone"
  python3 admin/license_admin.py revoke lic_abc123 --reason "Chargeback"
  python3 admin/license_admin.py history --limit 30
"""

import argparse
import csv
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request


def api_request(base_url: str, secret: str, method: str, path: str, body=None):
    url = base_url.rstrip("/") + path
    headers = {
        "Authorization": f"Bearer {secret}",
        "Accept": "application/json",
        "User-Agent": "VeyraLicenseAdmin/1.0",
    }
    data = None
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"

    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        try:
            parsed = json.loads(raw)
        except Exception:
            parsed = {"raw": raw}
        return e.code, parsed


def require_config(args):
    base_url = (args.url or os.environ.get("VEYRA_LICENSE_API_URL", "")).strip()
    secret = (args.secret or os.environ.get("VEYRA_ADMIN_SECRET", "")).strip()
    if not base_url:
        sys.exit("Error: Set VEYRA_LICENSE_API_URL or pass --url.")
    if not secret:
        sys.exit("Error: Set VEYRA_ADMIN_SECRET or pass --secret.")
    return base_url, secret


def cmd_generate(args):
    base_url, secret = require_config(args)
    payload = {"count": args.count, "prefix": args.prefix}
    if args.expires_at:
        payload["expires_at"] = args.expires_at
    elif args.days:
        payload["expires_in_days"] = args.days
    if args.customer_ref:
        payload["customer_ref"] = args.customer_ref

    status, res = api_request(base_url, secret, "POST", "/v1/admin/licenses/generate", payload)
    if status not in (200, 201):
        sys.exit(f"Failed ({status}): {json.dumps(res, indent=2)}")

    licenses = res.get("licenses", [])
    print(f"Generated {len(licenses)} license key(s):")
    for item in licenses:
        print(f"  {item['license_id']}  |  {item['license_key']}  |  expires: {item.get('expires_at') or 'Never'}")

    if args.export:
        out_path = os.path.abspath(args.export)
        os.makedirs(os.path.dirname(out_path), exist_ok=True)
        with open(out_path, "w", newline="", encoding="utf-8") as f:
            writer = csv.DictWriter(
                f,
                fieldnames=[
                    "license_id",
                    "license_key",
                    "key_hint",
                    "status",
                    "created_at",
                    "expires_at",
                    "duration_days",
                    "customer_ref",
                ],
            )
            writer.writeheader()
            for item in licenses:
                writer.writerow(item)
        os.chmod(out_path, 0o600)
        print(f"\nPrivate CSV exported (chmod 600): {out_path}")


def cmd_list(args):
    base_url, secret = require_config(args)
    qs = urllib.parse.urlencode({"status": args.status, "limit": args.limit})
    status, res = api_request(base_url, secret, "GET", f"/v1/admin/licenses?{qs}")
    if status != 200:
        sys.exit(f"Failed ({status}): {json.dumps(res, indent=2)}")

    items = res.get("licenses", [])
    print(f"Found {len(items)} license(s) [filter={args.status}]:")
    header = f"{'LICENSE ID':<22} {'KEY HINT':<22} {'STATUS':<9} {'DEVICE':<16} {'EXPIRES':<22} {'CUSTOMER'}"
    print(header)
    print("-" * len(header))
    for item in items:
        dev = item.get("device_label") or ("unbound" if not item.get("device_bound") else item.get("device_id_prefix"))
        exp = (item.get("expires_at") or "Never")[:19]
        print(
            f"{item['license_id']:<22} {item['key_hint']:<22} {item['status']:<9} "
            f"{str(dev)[:15]:<16} {exp:<22} {item.get('customer_ref') or '-'}"
        )


def cmd_status(args):
    base_url, secret = require_config(args)
    status, res = api_request(base_url, secret, "GET", f"/v1/admin/licenses/{args.license_id}")
    if status != 200:
        sys.exit(f"Failed ({status}): {json.dumps(res, indent=2)}")
    print(json.dumps(res, indent=2))


def cmd_revoke(args):
    base_url, secret = require_config(args)
    status, res = api_request(
        base_url,
        secret,
        "POST",
        f"/v1/admin/licenses/{args.license_id}/revoke",
        {"reason": args.reason},
    )
    if status != 200:
        sys.exit(f"Failed ({status}): {json.dumps(res, indent=2)}")
    print(json.dumps(res, indent=2))


def cmd_reset_device(args):
    base_url, secret = require_config(args)
    status, res = api_request(
        base_url,
        secret,
        "POST",
        f"/v1/admin/licenses/{args.license_id}/reset-device",
        {"reason": args.reason},
    )
    if status != 200:
        sys.exit(f"Failed ({status}): {json.dumps(res, indent=2)}")
    print(json.dumps(res, indent=2))


def cmd_history(args):
    base_url, secret = require_config(args)
    status, res = api_request(base_url, secret, "GET", f"/v1/admin/history?limit={args.limit}")
    if status != 200:
        sys.exit(f"Failed ({status}): {json.dumps(res, indent=2)}")
    for ev in res.get("events", []):
        print(
            f"[{ev['created_at'][:19]}] {ev['license_id']} ({ev.get('key_hint') or '-'}) "
            f"{ev['event_type']} dev={ev.get('device_id_prefix') or '-'} detail={ev.get('detail') or ''}"
        )


def main():
    parser = argparse.ArgumentParser(description="Veyra VPN License Administration CLI")
    parser.add_argument("--url", help="Licensing API base URL (or VEYRA_LICENSE_API_URL)")
    parser.add_argument("--secret", help="Admin API bearer secret (or VEYRA_ADMIN_SECRET)")
    sub = parser.add_subparsers(dest="command", required=True)

    p_gen = sub.add_parser("generate", help="Generate single or batch license keys")
    p_gen.add_argument("--count", type=int, default=1, help="Number of keys to generate (1-500)")
    p_gen.add_argument("--days", type=int, help="Expiration period in days (e.g. 30, 60, 90)")
    p_gen.add_argument("--expires-at", help="Explicit ISO-8601 expiration timestamp (UTC)")
    p_gen.add_argument("--customer-ref", default="", help="Optional customer or batch reference")
    p_gen.add_argument("--prefix", default="VEYRA", help="Key prefix (default: VEYRA)")
    p_gen.add_argument("--export", help="Optional path to export private CSV (chmod 600)")
    p_gen.set_defaults(func=cmd_generate)

    p_list = sub.add_parser("list", help="List issued/activated/revoked licenses")
    p_list.add_argument("--status", default="all", choices=["all", "unused", "active", "revoked", "expired"])
    p_list.add_argument("--limit", type=int, default=200)
    p_list.set_defaults(func=cmd_list)

    p_stat = sub.add_parser("status", help="Inspect single license status and activation history")
    p_stat.add_argument("license_id", help="License ID (e.g. lic_...)")
    p_stat.set_defaults(func=cmd_status)

    p_rev = sub.add_parser("revoke", help="Revoke a license key")
    p_rev.add_argument("license_id", help="License ID")
    p_rev.add_argument("--reason", default="Revoked by administrator")
    p_rev.set_defaults(func=cmd_revoke)

    p_rst = sub.add_parser("reset-device", help="Clear device binding so customer can activate on a new device")
    p_rst.add_argument("license_id", help="License ID")
    p_rst.add_argument("--reason", default="Administrator-authorized device transfer")
    p_rst.set_defaults(func=cmd_reset_device)

    p_hist = sub.add_parser("history", help="View recent license activation & admin events")
    p_hist.add_argument("--limit", type=int, default=50)
    p_hist.set_defaults(func=cmd_history)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
