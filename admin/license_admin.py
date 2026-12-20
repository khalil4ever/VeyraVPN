#!/usr/bin/env python3
"""
Veyra VPN — License Administration Utility

Secure CLI for generating and managing categorized one-device license keys.

Plan Tiers (--plan):
  1d  -> 1 Day Pass    (prefix VEYRA1D, 1 day from first activation)
  2d  -> 2 Days Pass   (prefix VEYRA2D, 2 days from first activation)
  3d  -> 3 Days Pass   (prefix VEYRA3D, 3 days from first activation)
  1w  -> 1 Week Pass   (prefix VEYRA1W, 7 days from first activation)
  1m  -> 1 Month Pass  (prefix VEYRA1M, 30 days from first activation)
  2m  -> 2 Months Pass (prefix VEYRA2M, 60 days from first activation)
  3m  -> 3 Months Pass (prefix VEYRA3M, 90 days from first activation)

Examples:
  python3 admin/license_admin.py generate --plan 1d --count 10 --export ./private/1day.csv
  python3 admin/license_admin.py generate-tiers --per-tier 5 --export-csv ./private/tiers.csv --export-md ./private/tiers.md
  python3 admin/license_admin.py list --status unused
  python3 admin/license_admin.py status lic_abc123
  python3 admin/license_admin.py reset-device lic_abc123 --reason "Customer replaced phone"
  python3 admin/license_admin.py revoke lic_abc123 --reason "Refund"
"""

import argparse
import csv
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

PLAN_TIERS = {
    "1d": {"label": "1 Day Pass", "days": 1, "prefix": "VEYRA1D"},
    "2d": {"label": "2 Days Pass", "days": 2, "prefix": "VEYRA2D"},
    "3d": {"label": "3 Days Pass", "days": 3, "prefix": "VEYRA3D"},
    "1w": {"label": "1 Week Pass (7 Days)", "days": 7, "prefix": "VEYRA1W"},
    "1m": {"label": "1 Month Pass (30 Days)", "days": 30, "prefix": "VEYRA1M"},
    "2m": {"label": "2 Months Pass (60 Days)", "days": 60, "prefix": "VEYRA2M"},
    "3m": {"label": "3 Months Pass (90 Days)", "days": 90, "prefix": "VEYRA3M"},
}

TIER_ORDER = ["1d", "2d", "3d", "1w", "1m", "2m", "3m"]


def api_request(base_url: str, secret: str, method: str, path: str, body=None):
    url = base_url.rstrip("/") + path
    headers = {
        "Authorization": f"Bearer {secret}",
        "Accept": "application/json",
        "User-Agent": "VeyraLicenseAdmin/1.1",
    }
    data = None
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"

    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=25) as resp:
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


def write_csv_export(path: str, rows: list):
    out_path = os.path.abspath(path)
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    fieldnames = [
        "category",
        "duration_days",
        "license_key",
        "license_id",
        "key_hint",
        "status",
        "expiry_mode",
        "expires_at",
        "created_at",
        "customer_ref",
    ]
    with open(out_path, "w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        for r in rows:
            writer.writerow({k: r.get(k, "") for k in fieldnames})
    os.chmod(out_path, 0o600)
    print(f"Private CSV exported (chmod 600): {out_path}")


def write_md_export(path: str, grouped: list):
    out_path = os.path.abspath(path)
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    lines = [
        "# Veyra VPN — Categorized One-Device License Keys",
        "",
        "> **PRIVATE FILE — DO NOT COMMIT TO GIT OR SHARE PUBLICLY**",
        "> Each key binds to **1 device only**. Countdown starts automatically on **first activation**.",
        "",
    ]
    for tier_label, days, prefix, items in grouped:
        lines.append(f"## {tier_label} (`{prefix}-XXXX-XXXX-XXXX` • {days} Day{'s' if days != 1 else ''})")
        lines.append("")
        lines.append("| # | Category | Duration | License Key | License ID | Status |")
        lines.append("|---|---|---|---|---|---|")
        for idx, item in enumerate(items, 1):
            lines.append(
                f"| {idx} | {tier_label} | {days} day{'s' if days != 1 else ''} | "
                f"`{item['license_key']}` | `{item['license_id']}` | unused (starts on activation) |"
            )
        lines.append("")

    with open(out_path, "w", encoding="utf-8") as f:
        f.write("\n".join(lines))
    os.chmod(out_path, 0o600)
    print(f"Private Markdown catalog exported (chmod 600): {out_path}")


def cmd_generate(args):
    base_url, secret = require_config(args)
    prefix = args.prefix
    days = args.days
    category_label = args.customer_ref

    if args.plan:
        tier = PLAN_TIERS[args.plan]
        prefix = tier["prefix"]
        days = tier["days"]
        category_label = f"{tier['label']} — {args.customer_ref}" if args.customer_ref else tier["label"]

    payload = {"count": args.count, "prefix": prefix}
    if args.expires_at:
        payload["expires_at"] = args.expires_at
    elif days:
        payload["expires_in_days"] = days
        if args.fixed_expiry:
            payload["fixed_expiry"] = True
    if category_label:
        payload["customer_ref"] = category_label

    status, res = api_request(base_url, secret, "POST", "/v1/admin/licenses/generate", payload)
    if status not in (200, 201):
        sys.exit(f"Failed ({status}): {json.dumps(res, indent=2)}")

    licenses = res.get("licenses", [])
    print(f"Generated {len(licenses)} license key(s) [{category_label or 'Custom'}]:")
    rows = []
    for item in licenses:
        exp_desc = item.get("expires_at") or (
            f"{item.get('duration_days')}d from first activation" if item.get("duration_days") else "Never"
        )
        print(f"  {item['license_id']}  |  {item['license_key']}  |  {exp_desc}")
        rows.append(
            {
                **item,
                "category": category_label or f"{item.get('duration_days') or 'Custom'} Days",
                "expiry_mode": "fixed" if item.get("expires_at") else "starts_on_activation",
            }
        )

    if args.export:
        write_csv_export(args.export, rows)


def cmd_generate_tiers(args):
    base_url, secret = require_config(args)
    tiers = [t.strip().lower() for t in args.tiers.split(",") if t.strip()]
    for t in tiers:
        if t not in PLAN_TIERS:
            sys.exit(f"Unknown tier '{t}'. Valid tiers: {', '.join(TIER_ORDER)}")

    all_rows = []
    grouped = []
    for t in tiers:
        spec = PLAN_TIERS[t]
        payload = {
            "count": args.per_tier,
            "prefix": spec["prefix"],
            "expires_in_days": spec["days"],
            "customer_ref": spec["label"],
        }
        status, res = api_request(base_url, secret, "POST", "/v1/admin/licenses/generate", payload)
        if status not in (200, 201):
            sys.exit(f"Failed generating {t} ({status}): {json.dumps(res, indent=2)}")
        items = res.get("licenses", [])
        grouped.append((spec["label"], spec["days"], spec["prefix"], items))
        print(f"\n=== {spec['label']} ({spec['days']} day(s), prefix {spec['prefix']}) ===")
        for item in items:
            print(f"  {item['license_key']}  |  {item['license_id']}")
            all_rows.append(
                {
                    **item,
                    "category": spec["label"],
                    "expiry_mode": "starts_on_activation",
                }
            )

    if args.export_csv:
        write_csv_export(args.export_csv, all_rows)
    if args.export_md:
        write_md_export(args.export_md, grouped)


def cmd_list(args):
    base_url, secret = require_config(args)
    qs = urllib.parse.urlencode({"status": args.status, "limit": args.limit})
    status, res = api_request(base_url, secret, "GET", f"/v1/admin/licenses?{qs}")
    if status != 200:
        sys.exit(f"Failed ({status}): {json.dumps(res, indent=2)}")

    items = res.get("licenses", [])
    print(f"Found {len(items)} license(s) [filter={args.status}]:")
    header = f"{'LICENSE ID':<22} {'KEY HINT':<24} {'STATUS':<9} {'DAYS':<5} {'EXPIRES':<22} {'CATEGORY / REF'}"
    print(header)
    print("-" * len(header))
    for item in items:
        days = str(item.get("duration_days") or "-")
        exp = (item.get("expires_at") or "On activation")[:19]
        print(
            f"{item['license_id']:<22} {item['key_hint']:<24} {item['status']:<9} "
            f"{days:<5} {exp:<22} {item.get('customer_ref') or '-'}"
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
    p_gen.add_argument("--plan", choices=TIER_ORDER, help="Preset duration tier (1d, 2d, 3d, 1w, 1m, 2m, 3m)")
    p_gen.add_argument("--count", type=int, default=1, help="Number of keys to generate (1-500)")
    p_gen.add_argument("--days", type=int, help="Custom expiration period in days (starts on first activation)")
    p_gen.add_argument("--fixed-expiry", action="store_true", help="Expire N days from creation instead of activation")
    p_gen.add_argument("--expires-at", help="Explicit ISO-8601 expiration timestamp (UTC)")
    p_gen.add_argument("--customer-ref", default="", help="Optional category or customer reference")
    p_gen.add_argument("--prefix", default="VEYRA", help="Key prefix (default: VEYRA)")
    p_gen.add_argument("--export", help="Optional path to export private CSV (chmod 600)")
    p_gen.set_defaults(func=cmd_generate)

    p_tiers = sub.add_parser("generate-tiers", help="Generate categorized keys across all duration tiers")
    p_tiers.add_argument("--per-tier", type=int, default=5, help="Number of keys per tier (default: 5)")
    p_tiers.add_argument(
        "--tiers",
        default=",".join(TIER_ORDER),
        help=f"Comma-separated tier list (default: {','.join(TIER_ORDER)})",
    )
    p_tiers.add_argument("--export-csv", help="Optional path to export private categorized CSV")
    p_tiers.add_argument("--export-md", help="Optional path to export private categorized Markdown catalog")
    p_tiers.set_defaults(func=cmd_generate_tiers)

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
