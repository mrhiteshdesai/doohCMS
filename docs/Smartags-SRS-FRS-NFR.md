# Smartags — Software / Functional / Non-Functional Requirements Specification

| Field | Value |
|-------|--------|
| **Document** | Combined SRS + FRS + NFR |
| **Product** | Smartags DOOH CMS + Players |
| **Version** | 1.0 (as-built / brownfield) |
| **Status** | IN_PROGRESS |
| **Date** | 2026-09-15 |
| **Scope basis** | Codebase at `C:\Projects\Smartags` (backend, frontend, web player, Android native TV player) |
| **Audience** | Product, engineering, QA, partners, vendors |

---

## 1. Introduction (SRS)

### 1.1 Purpose
This document specifies **what Smartags is**, **what it must do** (functional), and **how well it must do it** (non-functional), based on the system as designed and implemented to date. It serves as the technical requirements baseline for delivery, QA, and third-party discussions.

### 1.2 Product overview
**Smartags** is a multi-tenant **Digital Out-of-Home (DOOH)** Content Management System that:

- Lets operators manage screens, media, playlists, layouts, widgets, and schedules.
- Delivers content to **web browsers** and **Android TV / media-player devices** (native Kotlin + ExoPlayer).
- Collects **heartbeats**, **Proof of Play (PoP)**, **Ad Impressions (VAST)**, snapshots, logs, and device health.
- Supports **remote commands**, **kiosk / Device Owner** controls, and **OTA app updates**.

### 1.3 System context

```
┌─────────────────┐     HTTPS      ┌──────────────────┐
│  CMS (React)    │◄──────────────►│  Backend API     │
│  cms.*          │                │  Node + Prisma   │
└─────────────────┘                │  PostgreSQL /    │
                                   │  Timescale       │
┌─────────────────┐                └────────┬─────────┘
│  Web Player     │◄─── pair / sync / PoP ──┤
│  /player        │                         │
└─────────────────┘                         │
┌─────────────────┐                         │
│  Native Player  │◄─── same player APIs ───┘
│  Android TV     │     + OTA + VAST + kiosk
└─────────────────┘
         ▲
         │ VAST tag (optional)
┌────────┴────────┐
│  DV360 / SSP    │
└─────────────────┘
```

### 1.4 Definitions

| Term | Meaning |
|------|---------|
| DOOH | Digital Out-of-Home advertising / signage |
| Screen | Logical display endpoint (paired device or browser player) |
| PoP | Proof of Play — record that owned media played |
| Ad Impression | Record of a VAST/programmatic fill attempt/result |
| AD_SLOT | Playlist item type that requests a VAST tag with optional house fallback |
| Device Owner | Android enterprise mode enabling silent install, reboot, lock-task kiosk |
| OTA | Over-the-air APK update via CMS App Releases + `UPDATE_APP` |
| Fingerprint | Hash of playlist content used to detect changes before swap |

### 1.5 Stakeholders

| Stakeholder | Interest |
|-------------|----------|
| Network / CMS operator | Manage fleet, content, uptime |
| Advertiser / agency | PoP and ad delivery evidence |
| Field technician | Pair, unlock, exit, Device Owner, OTA |
| Platform engineering | Reliability, parity, security |
| Third-party vendors | Integration boundaries (VAST, hosting) |

### 1.6 In scope (as built)
- Multi-tenant CMS (auth, RBAC, screens, media, playlists, layouts, widgets, schedules, reports).
- Web player and Android native TV player with content parity goals.
- Offline media cache, heartbeat, remote commands, snapshots, support bundle.
- VAST AD_SLOT + Ad Impressions + PoP reporting.
- App Releases / OTA for native player.
- Linux EC2 production API deployment pattern; Netlify CMS hosting pattern.

### 1.7 Out of scope (unless separately agreed)
- Full SSP / OpenRTB bidder (DV360-class) beyond VAST URL fill.
- iOS player, Windows native player.
- Automatic Device Owner on images without `android.software.device_admin`.

---

## 2. Overall description (SRS)

### 2.1 User classes

| Class | Capabilities |
|-------|----------------|
| Tenant admin | Full CMS within tenant |
| Operator / content manager | Screens, media, playlists, schedules (per RBAC) |
| Reporter | Read reports (PoP, Ad Impressions, uptime, heartbeat) |
| Screen (device role) | Player JWT: content, heartbeat, PoP, snapshot, commands |
| Technician | On-device PIN unlock, exit, API change, recovery (kiosk rules) |

### 2.2 Operating environment
- **CMS UI:** Modern desktop browsers; React SPA.
- **API:** Node.js, Express-style routes, Prisma ORM.
- **DB:** PostgreSQL; Timescale features for analytics where enabled.
- **Web player:** Browser on PC/STB/signage browsers.
- **Native player:** Android 7+ (API 24+), TV / media boxes; ExoPlayer (Media3).
- **Production API example:** `https://dooh.brandeagles.com` (HTTPS).

### 2.3 Design constraints (mandatory)
1. Native player behavior must align with **web player** (`/player`).
2. Background sync: **full playlist download before playback swap** (no black flash on swap).
3. `SystemSettings` includes **cdn** and **traffic** JSONB.
4. Android network I/O on **Dispatchers.IO** only.
5. Strict handling of JSON `sha256` nulls; careful ExoPlayer lifecycle; kiosk/watchdog present.
6. Module-wise delivery with local review gates.

### 2.4 Assumptions
- Screens can reach the API over HTTPS when online.
- Operators publish playlists / schedules intentionally.
- VAST tags (when used) are reachable from the player network.
- OTA silent install requires Device Owner (or equivalent enterprise privilege).

### 2.5 Dependencies
- Object storage or local `/uploads` for media and snapshots (S3-compatible optional).
- Android SDK / signing keystore for release APKs.
- Optional: Google/DV360 or other VAST-producing ad servers.

---

## 3. Functional Requirements (FRS)

Requirements are numbered **FR-xxx**. Priority: **M** = Must (implemented or required), **S** = Should, **C** = Could.

### 3.1 Tenancy, authentication & access (M01)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-001 | System shall support multiple **tenants** with isolated data. | M |
| FR-002 | Users shall authenticate to the CMS; sessions/tokens authorize API calls. | M |
| FR-003 | RBAC shall gate modules (screens, media, playlists, reports, settings, etc.). | M |
| FR-004 | Audit logging shall record significant admin actions where implemented. | S |
| FR-005 | API keys may be issued for machine integrations where supported. | S |

### 3.2 Screens, pairing & telemetry (M02)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-010 | Operator shall create/edit screens (name, orientation, tags, location, player type). | M |
| FR-011 | Unpaired player shall obtain a **pairing code**; operator claims it into a tenant. | M |
| FR-012 | Paired player shall authenticate with a **screen token** for player APIs. | M |
| FR-013 | Player shall send **heartbeats** (~30s) with telemetry (playback, storage, app version, platform, kiosk flags, etc.). | M |
| FR-014 | CMS shall show screen online/offline from `lastSeenAt` / status. | M |
| FR-015 | On native heartbeat (`platform` containing native/android-tv), system shall set **playerType** to Android TV (Native) if not already Android-class. | M |
| FR-016 | Screens may be grouped; groups support bulk operations where implemented. | S |
| FR-017 | CMS shall expose native diagnostics (device owner, download state, PoP-related health, support bundle metadata). | M |

### 3.3 Media library (M03)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-020 | Operators shall upload and organize media in folders. | M |
| FR-021 | Media records shall store URL, mime type, optional size, sha256, duration. | M |
| FR-022 | Players shall resolve absolute media URLs against API/CDN base. | M |

### 3.4 Layouts & widgets (M04)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-030 | Operators shall define layouts with zones (x, y, w, h, z-index). | M |
| FR-031 | Widgets (e.g. weather, news, QR) shall render in web and native per parity rules. | M |
| FR-032 | Widget runtime may use tenant weather keys / news feed URLs from screen content. | S |

### 3.5 Playlists (M05)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-040 | Operators shall build playlists with zones and ordered items (media, widget, AD_SLOT). | M |
| FR-041 | Each item shall have duration (seconds) and ordering. | M |
| FR-042 | AD_SLOT items shall support `vastUrl`, `vastTimeoutMs`, and optional **fallback media**. | M |
| FR-043 | Publishing / assigning playlist to screen shall make content available via player content API. | M |

### 3.6 Schedules (M06)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-050 | Operators shall create schedules binding playlists to screens/time windows. | M |
| FR-051 | Heartbeat path shall resolve active schedule and may issue `PLAY_PLAYLIST` when mismatch detected. | M |

### 3.7 Web player (M07)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-060 | Browser player shall pair, load playlist, play zones, report PoP. | M |
| FR-061 | Web player shall support VAST AD_SLOT fill with fallback. | M |
| FR-062 | Snapshot capture shall include bottom overlay (screen name, ID, location, timestamp). | M |
| FR-063 | Web player shall honor remote commands (reload, snapshot, clear cache, reboot aliases as applicable). | M |

### 3.8 Android native player (M08 + M11)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-070 | Native app shall pair using API base + pairing code; persist token and screen id. | M |
| FR-071 | Native app shall download required media to offline cache **before** swapping to a new playlist fingerprint. | M |
| FR-072 | Playback shall use ExoPlayer (TextureView) for video; images/widgets per zone session. | M |
| FR-073 | Native UI/logic shall aim for parity with web player. | M |
| FR-074 | Settings panel: technician PIN, unlock window (~10 min), kiosk, start-on-boot, change API, clear cache, re-pair, Device Owner help, recovery, **Exit App**. | M |
| FR-075 | Exit App shall appear only when unlocked / kiosk off / recovery; Back shall not exit the app. | M |
| FR-076 | Settings actions shall use a compact **2-column** layout suitable for TV. | M |
| FR-077 | Kiosk / lock-task and guardian/watchdog shall keep player foreground when enabled and Device Owner available. | M |
| FR-078 | App shall process remote commands from heartbeat: RELOAD, SNAPSHOT, CLEAR_CACHE, REBOOT_APP, REBOOT_DEVICE, EXPORT_SUPPORT_BUNDLE, SET_KIOSK, SET_START_ON_BOOT, UPDATE_APP, recovery/unlock resets, etc. | M |
| FR-079 | REBOOT_APP shall ACK COMPLETED via heartbeat **before** recreate to avoid stuck SENT / reboot loops. | M |
| FR-080 | Snapshots shall composite TextureView frames and draw bottom info overlay; upload JPEG to API. | M |
| FR-081 | Support bundle shall zip logs/prefs/state and upload to API. | M |
| FR-082 | Native HTTP shall not block the main thread. | M |

### 3.9 Proof of Play & Ad Impressions (M09 / M13)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-090 | On successful play of **library media**, player shall enqueue PoP (`mediaId`, `playlistId`, `startedAt`, `duration`) and flush periodically. | M |
| FR-091 | Backend shall validate media/playlist FKs; persist valid PoP; reject orphan ids. | M |
| FR-092 | Synthetic VAST media ids (`vast-*`) shall **not** be written as PoP; they use Ad Impression. | M |
| FR-093 | Each AD_SLOT attempt shall create Ad Impression (filled/completed/error, creative ids, URLs, duration). | M |
| FR-094 | CMS Reports shall provide **Proof of Play** and **Ad Impressions** with date/screen filters and CSV/PDF export. | M |
| FR-095 | Report date filters shall treat end date as **end of calendar day** (not midnight-only). | M |

### 3.10 VAST AD_SLOT behavior (M13)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-100 | On each AD_SLOT turn, player shall **re-fetch** VAST XML (no-cache / cache-bust), including wrappers. | M |
| FR-101 | If fill present: play creative; fire impression/start/complete tracking URLs as implemented. | M |
| FR-102 | If empty/timeout/error: play **fallback media** when configured; else safe fallback UI. | M |
| FR-103 | Creative media shall be cached on disk by **identity** = hash(creativeId + adId + stable media path without query). | M |
| FR-104 | If identity unchanged: **reuse** local file (no re-download). If identity changed: download new, remove prior slot creatives. | M |
| FR-105 | Playlist fingerprint shall include item `type`, `vastUrl`, `vastTimeoutMs` so CMS tag edits force content refresh. | M |

### 3.11 Remote ops, OTA (M12)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-110 | CMS Screen Details shall expose remote actions (prefer single action card; no duplicate header buttons). | M |
| FR-111 | Operators shall upload **App Releases** (APK, versionName, versionCode, checksum). | M |
| FR-112 | `UPDATE_APP` shall download APK, verify, and install; Device Owner enables silent install. | M |
| FR-113 | Rollout success/failure shall be reportable via update events / command status. | M |
| FR-114 | Release APKs used for OTA must bump **versionCode** and **versionName** monotonically for targets. | M |

### 3.12 System settings (M10)

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-120 | System settings shall include storage provider config and **cdn** / **traffic** JSON configuration. | M |
| FR-121 | Heartbeat may inject traffic settings into player config. | S |

### 3.13 Reporting & dashboards

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-130 | Uptime and Heartbeat reports shall be available under CMS Reports. | M |
| FR-131 | Dashboard shall summarize fleet online/offline/native counts where implemented. | S |

---

## 4. Non-Functional Requirements (NFR)

### 4.1 Reliability & availability

| ID | Requirement | Priority |
|----|-------------|----------|
| NFR-001 | API production service shall run under process supervision (e.g. systemd) with auto-restart. | M |
| NFR-002 | Native player shall self-heal stuck playback/download within defined timeouts and cooldowns. | M |
| NFR-003 | Playlist swap shall not blank the screen; keep prior content until next playlist is fully ready. | M |
| NFR-004 | PoP queue shall persist locally and retry after transient API failures (e.g. 502 during deploy). | M |
| NFR-005 | Stuck remote commands: REBOOT_APP/REBOOT shall not infinite re-queue; assume complete or ACK before restart. | M |

### 4.2 Performance

| ID | Requirement | Priority |
|----|-------------|----------|
| NFR-010 | Heartbeat interval target: **~30 seconds**. | M |
| NFR-011 | PoP flush interval target: **~60 seconds** (or on batch success). | M |
| NFR-012 | VAST fill timeout: configurable per item (default ~3s, bounded). | M |
| NFR-013 | Snapshot and support-bundle uploads shall not freeze UI thread. | M |
| NFR-014 | Report queries shall be limited (e.g. 1000 rows) to protect API/DB. | M |

### 4.3 Scalability

| ID | Requirement | Priority |
|----|-------------|----------|
| NFR-020 | Multi-tenant data isolation at DB/query layer. | M |
| NFR-021 | Analytics/PoP growth may use Timescale / continuous aggregates where enabled. | S |
| NFR-022 | Media delivery should support CDN configuration via SystemSettings. | S |

### 4.4 Security

| ID | Requirement | Priority |
|----|-------------|----------|
| NFR-030 | All production player/CMS traffic shall use HTTPS. | M |
| NFR-031 | Screen tokens and technician PINs shall not appear in support bundles in clear form (redaction). | M |
| NFR-032 | Kiosk changes require unlock / recovery / non-kiosk mode as designed. | M |
| NFR-033 | PIN policy: 6+ digit technician PIN before enabling enterprise kiosk. | M |
| NFR-034 | Release APKs shall be signed; OTA verifies integrity (e.g. checksum) before install. | M |
| NFR-035 | SSH and admin endpoints shall be IP-restricted in production (ops practice). | S |

### 4.5 Usability

| ID | Requirement | Priority |
|----|-------------|----------|
| NFR-040 | CMS Screen Details remote actions shall avoid duplicate control rows. | M |
| NFR-041 | Native settings shall be usable on TV (2-column controls, Exit visible when allowed). | M |
| NFR-042 | Reports shall support CSV/PDF export for PoP and Ad Impressions. | M |

### 4.6 Compatibility

| ID | Requirement | Priority |
|----|-------------|----------|
| NFR-050 | Native minSdk 24; targetSdk as per current Gradle (34). | M |
| NFR-051 | Device Owner features require `android.software.device_admin` (not available on all TV emulators). | M |
| NFR-052 | Web player supports evergreen Chromium/Firefox/Edge. | S |

### 4.7 Maintainability & operability

| ID | Requirement | Priority |
|----|-------------|----------|
| NFR-060 | Native ops log (`native_ops.log`) shall record VAST fill/cache, PoP flush, command updates, snapshot events. | M |
| NFR-061 | Support bundle export for field debugging. | M |
| NFR-062 | Deploy docs for Linux EC2 backend and OTA/APK runbooks shall be maintained under `docs/`. | S |
| NFR-063 | Module-wise delivery with shared-memory updates for significant changes. | S |

### 4.8 Observability

| ID | Requirement | Priority |
|----|-------------|----------|
| NFR-070 | Screens: heartbeats, logs, snapshots, command history. | M |
| NFR-071 | App update events for OTA fleet tracking. | M |
| NFR-072 | Health endpoints (`/health/live`, `/health/ready`) for load balancers. | M |

### 4.9 Compliance / audit (business)

| ID | Requirement | Priority |
|----|-------------|----------|
| NFR-080 | PoP and Ad Impression records retained per tenant retention settings where configured. | S |

---

## 5. Data requirements (summary)

Primary entities (see also `shared-memory/entity-dictionary.md` and Prisma schema):

Tenant, User, Role, Screen, ScreenPairingCode, MediaFile, Playlist (+ zones/items), Layout, Widget, Schedule, ProofOfPlay, AdImpression, ScreenSnapshot, ScreenLog, SystemSettings (cdn, traffic), AppRelease, AppUpdateEvent.

---

## 6. External interfaces

### 6.1 Player HTTP (illustrative)
- `POST` register / pair  
- `GET` screen content / playlist  
- `POST` `/player/heartbeat` (+ commandUpdates, receives commands)  
- `POST` `/player/pop`  
- `POST` `/player/ad-impression`  
- `POST` `/player/snapshot`  
- `POST` `/player/support-bundle`  

### 6.2 CMS HTTP
- Screens, library, playlists, schedules, reports (`/reports/proof-of-play`, `/reports/ad-impressions`, uptime, heartbeat), app-releases, settings.

### 6.3 VAST
- Outbound HTTP(S) GET to configured tag URL; parse XML; MediaFile progressive download/play.

---

## 7. Acceptance criteria (high level)

1. Pair native or web player → appear ONLINE with correct player type within one heartbeat cycle after native telemetry.  
2. Publish playlist with media → plays without black swap; PoP rows appear for library media with correct date filter.  
3. AD_SLOT with fill → Ad Impression filled; creative identity change → new download; unchanged → cache hit.  
4. AD_SLOT without fill → fallback media plays.  
5. Snapshot shows non-black video + overlay.  
6. OTA: higher versionCode installs; command reaches terminal state without reboot loop.  
7. Unlock settings → Exit visible; Back does not kill app.

---

## 8. Traceability to modules

| Module | FR / NFR clusters |
|--------|-------------------|
| M01 Tenancy/Auth | FR-001–005, NFR-020, NFR-030 |
| M02 Screens | FR-010–017, NFR-010, NFR-070 |
| M03 Media | FR-020–022 |
| M04 Layouts/Widgets | FR-030–032 |
| M05 Playlists | FR-040–043 |
| M06 Schedules | FR-050–051 |
| M07 Web player | FR-060–063 |
| M08 Native player | FR-070–082, NFR-002–004, NFR-041 |
| M09 PoP | FR-090–095, NFR-014, NFR-080 |
| M10 SystemSettings | FR-120–121 |
| M11 Kiosk/offline | FR-071, FR-077, NFR-003 |
| M12 OTA | FR-110–114, NFR-034 |
| M13 VAST | FR-100–105, FR-093 |

---

## 9. Document control

| Version | Date | Notes |
|---------|------|--------|
| 1.0 | 2026-09-15 | Initial as-built combined SRS/FRS/NFR for Smartags canonical tree |

*End of SRS / FRS / NFR*
