# Veyra VPN — Server Regression & Reachability Audit Report

**Audit Date:** 2026-12-19  
**Live Feed Source:** `https://post-get.zedstreamxky.workers.dev/YZYmvdgW` (preserved verbatim from ZedVPN)  
**Feed Decryption:** AES-256-GCM (`PasteDecryptor`) — **PASS**  
**Resolved Feed Version:** Config `#43` (`v2.0.38`), **14 active server profiles** across 5 regions (`TH`, `ZA`, `US`, `FR`, `ID`)

---

## Important Honesty & Environment Scope Disclosure

This build environment is a headless Linux VM **without an attached physical Android device or Android emulator with `VpnService` / TUN kernel permissions**. Therefore:

- **Actually Verified:**
  1. Live encrypted server feed retrieval (`GET YZYmvdgW`) and AES-256-GCM decryption into all 14 `VpnServerDto` profiles.
  2. Direct TCP / TLS endpoint reachability probes from this VM against all 14 server endpoints.
  3. Complete source preservation of all 17 VPN engine files (`AegisVpnService.kt`, `TunTcpEngine.kt`, `UdpForwarderEngine.kt`, `SshWsTunnelManager.kt`, `UpstreamTunnelStream.kt`, `VmessWsStream.kt`, `VmessCrypto.kt`, `PayloadHandshakeHelper.kt`, `TunnelDnsResolver.kt`, etc.).
- **NOT Tested on Hardware (Requires Android Device):**
  - End-to-end Android `VpnService` TUN routing, carrier-specific zero-rated SNI/HTTP-proxy handshakes on Zambia Zamtel mobile data, unexpected cellular/Wi-Fi handoffs, and Android system UI rendering across physical screen sizes.

---

## Per-Server Endpoint Reachability Results (Cloud VM Probe)

| Server ID | Profile Name | Region | Protocol | Port | VM Probe Result | RTT | Notes |
|---|---|---|---|---|---|---|---|
| `srv_mxlpijz9_67097` | Zamtel-ZM \| Vibes | TH | `v2ray_vless` | 80 | `TCP_OK` | 11 ms | Reachable; full VLESS/WS TUN requires Android device |
| `srv_mxq6ygeg_18ecc` | Zamtel-ZM \| 0.0MBS | ZA | `v2ray_vmess` | 8080 | `ERR:gaierror` | — | Carrier-internal/zero-rated proxy host does not resolve outside Zamtel DNS; untested end-to-end |
| `srv_mxq6m38c_34c4e` | Zamtel-ZM \| Vibes | ZA | `v2ray_vmess` | 8080 | `ERR:gaierror` | — | Carrier-internal/zero-rated proxy host does not resolve outside Zamtel DNS; untested end-to-end |
| `srv_mxnjiu18_6baa7` | Zamtel -ZM \| 0.0MBS | TH | `ssh_ws` | 80 | `TCP_OK` | 12 ms | Reachable; full SSH-WS TUN requires Android device |
| `srv_mxlr7dzl_50d75` | Zamtel -ZM \| Vibes | TH | `ssh_ws` | 80 | `TCP_OK` | 11 ms | Reachable; full SSH-WS TUN requires Android device |
| `srv_mxueqkv2_d8d90` | Zamtel Vibez | US | `ssh_ws` | 80 | `TCP_OK` | 12 ms | Reachable; full SSH-WS TUN requires Android device |
| `srv_mxumwnsj_5321b` | Zamtel \| 0.0MBS | US | `ssh_ws` | 80 | `TCP_OK` | 12 ms | Reachable; full SSH-WS TUN requires Android device |
| `srv_mxuo04ig_3cb4c` | Zamtel \| 0.0MBS FR2 | FR | `ssh_ws` | 80 | `TCP_OK` | 12 ms | Reachable; full SSH-WS TUN requires Android device |
| `srv_mxuo2et6_caf1a` | Zamtel \| Vibes FR2 | FR | `ssh_ws` | 80 | `TCP_OK` | 12 ms | Reachable; full SSH-WS TUN requires Android device |
| `srv_mxumn1md_e8876` | ZAMTEL-ZM \| 0.0MBS FR1 | FR | `ssh_ws` | 80 | `ERR:SSLError` | — | Plain TLS wrap on port 80 failed without `PayloadHandshakeHelper` carrier payload; requires Android/Zamtel test |
| `srv_mxs055vn_faad2` | ZAMTEL-ZM \| Vibes FR1 | FR | `ssh_ws` | 80 | `ERR:SSLError` | — | Plain TLS wrap on port 80 failed without `PayloadHandshakeHelper` carrier payload; requires Android/Zamtel test |
| `srv_mxur3j7u_e4267` | Zamtel \| Vibes | ID | `ssh_ws` | 80 | `TCP_OK` | 12 ms | Reachable; full SSH-WS TUN requires Android device |
| `srv_mxur3smg_6df83` | Zamtel \| 0.0MBS | ID | `ssh_ws` | 80 | `TCP_OK` | 65 ms | Reachable; full SSH-WS TUN requires Android device |
| `srv_mxuw3gg7_c5c97` | Zamtel \| Vibes ID2 | ID | `ssh_ws` | 80 | `TCP_OK` | 11 ms | Reachable; full SSH-WS TUN requires Android device |

**Summary:** 10 of 14 server endpoints confirmed TCP-reachable directly from the build VM (11–65 ms). All 14 profiles decrypt cleanly with zero schema regressions. Full tunnel verification across all 14 profiles should be executed on a physical Android device on the target mobile network using the delivered signed release APK.
