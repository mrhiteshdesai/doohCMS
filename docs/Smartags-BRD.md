# Smartags — Business Requirements Document (BRD)

| Field | Value |
|-------|--------|
| **Document** | Business Requirements Document |
| **Product** | Smartags DOOH CMS + Players |
| **Version** | 1.0 |
| **Date** | 2026-09-15 |
| **Related** | `docs/Smartags-SRS-FRS-NFR.md` |
| **Purpose** | Problem statements, business goals, and solution approach for stakeholders and vendors |

---

## 1. Executive summary

Smartags is a **Digital Out-of-Home (DOOH) content and player platform**. Businesses need to run media and ads on many screens (malls, retail, transport, offices), prove that content played, take remote screenshots, keep devices online, and optionally fill ad slots from programmatic tags (e.g. DV360 via VAST)—without sending technicians for every change.

This BRD states the **business problems**, the **solutions Smartags provides (as built)**, and **boundaries** for future proposals.

---

## 2. Business objectives

| ID | Objective | Business value |
|----|-----------|----------------|
| BO-1 | Centralize content & screen management | Lower ops cost; faster campaigns |
| BO-2 | Reliable playback on Android TV / STB and browsers | Revenue continuity; brand experience |
| BO-3 | Proof of Play & ad delivery evidence | Billing, compliance, advertiser trust |
| BO-4 | Remote operations (reload, snapshot, reboot, OTA) | Fewer site visits |
| BO-5 | Programmatic ad slots with house fallback | Monetization without black screens |
| BO-6 | Multi-tenant SaaS readiness | Serve multiple brands/networks from one platform |

---

## 3. Stakeholders & needs

| Stakeholder | Needs | Pain if unmet |
|-------------|-------|----------------|
| Network operator | Fleet view, publish once, remote fix | Manual USB visits, blind screens |
| Content manager | Media library, playlists, schedules | Slow campaign changes |
| Advertiser / agency | PoP / impression reports | Disputes, unpaid or clawed-back spend |
| Field technician | Pairing, PIN unlock, Exit, Device Owner, OTA | Bricked kiosk, no recovery |
| Platform owner | Stable API, tenancy, deployable stack | Outages, data bleed across tenants |

---

## 4. Problem statements and solutions

Each item: **Problem → Impact → Solution (Smartags) → Outcome**.

---

### P1 — Fragmented screen control

**Problem:** Screens are managed with USB sticks, local folders, or one-off player apps. No single view of what is playing where.

**Impact:** Slow updates, inconsistent branding, high travel cost.

**Solution:** Multi-tenant **CMS** (React) + **API** (Node/Prisma/PostgreSQL). Screens paired by code; playlists/schedules pushed centrally. Web player and **Android native TV player** consume the same player APIs.

**Outcome:** One place to manage content and see online/offline status.

---

### P2 — Black screens or flicker when content updates

**Problem:** Players swap playlists while media is still downloading → blank or broken playback.

**Impact:** Lost impressions, venue complaints, SLA breaches.

**Solution:** Native **offline media manager**: download/verify all required assets, then **swap only when fingerprint is ready**. Prior content keeps playing until swap.

**Outcome:** Continuous picture during updates.

---

### P3 — “Did the ad actually play?”

**Problem:** Operators and advertisers cannot reliably prove owned creatives played on a given screen.

**Impact:** Billing disputes, weak audit trail.

**Solution:**
- **Proof of Play** for library media (player enqueue → `POST /player/pop` → DB).
- CMS **Proof of Play** report (date/screen filters, CSV/PDF).
- Date-range end-of-day fix so “today” returns real rows.

**Outcome:** Queryable play evidence for owned media.

---

### P4 — Programmatic ads (VAST) without killing the loop

**Problem:** Networks want DV360/third-party tags in the playlist, but empty auctions or timeouts leave dead air. When the tag’s creative changes, players may keep showing an old file.

**Impact:** Lost revenue or wrong creative on air.

**Solution:**
- Playlist **AD_SLOT** with `vastUrl`, timeout, and **fallback media**.
- Each slot: **re-fetch VAST** (cache-bust); if fill → play; if not → fallback.
- **Creative cache by identity** (creativeId + adId + stable media path): unchanged → reuse file; changed → re-download.
- **Ad Impressions** report separate from PoP.

**Outcome:** Monetized slots with no empty screen; creative swaps follow the tag when media path/ids change.

---

### P5 — Remote proof the screen is showing the right thing

**Problem:** Operators cannot visit every site; need visual confirmation.

**Impact:** Undetected wrong content, hardware failures, legal exposure.

**Solution:** Remote **SNAPSHOT** command; native capture composites **TextureView** video frames (not black canvas); **bottom overlay** (name, ID, location, time); stored and viewable in CMS.

**Outcome:** Remote visual audit.

---

### P6 — Devices go stale or apps need upgrades in the field

**Problem:** Installing APKs via USB at scale is impractical.

**Impact:** Security lag, bug fixes delayed, version sprawl.

**Solution:** **App Releases** in CMS + `UPDATE_APP` command. Player downloads, verifies, installs. **Device Owner** enables silent install/reboot policies where hardware supports it.

**Outcome:** Controlled OTA fleet rollout (versionName/versionCode gated).

---

### P7 — Kiosk devices that users (or OS) can escape

**Problem:** Public screens leave the player app; content stops.

**Impact:** Dead air, support tickets.

**Solution:** Optional **kiosk / lock-task**, start-on-boot, guardian/watchdog. Technician **PIN unlock** (time-boxed), **Exit App** only when unlocked (2-column TV settings). Recovery mode for field escape.

**Outcome:** Locked playback with controlled technician access.

---

### P8 — Wrong “Player Type” and ops confusion

**Problem:** Native devices showed as “Browser,” hiding native controls and confusing ops.

**Impact:** Wrong remote commands offered; poor fleet metrics.

**Solution:** Heartbeat `platform: android-tv-native` auto-sets **Android TV (Native)**; CMS lists/details use diagnostics + playerType.

**Outcome:** Correct fleet classification and native control surfaces.

---

### P9 — Unreliable remote reboot / command status

**Problem:** REBOOT_APP left commands **SENT** forever and could re-queue into reboot loops; support bundle / MIME edge cases failed uploads.

**Impact:** Ops distrust of remote control; unstable devices.

**Solution:** Flush command ACK before activity recreate; backend assumes stuck reboot complete; support-bundle MIME allowances; richer native logging.

**Outcome:** Stable remote ops and clearer command history.

---

### P10 — Field debugging without SSH to the device

**Problem:** Failures in the wild lack logs.

**Impact:** Long MTTR.

**Solution:** **EXPORT_SUPPORT_BUNDLE** (zip of state/logs/redacted prefs) uploaded to backend; downloadable from screen diagnostics.

**Outcome:** Faster root-cause analysis.

---

### P11 — Multi-site / multi-brand operation

**Problem:** One physical platform must serve many customers without data leak.

**Impact:** Compliance and commercial blockers.

**Solution:** **Tenant** model across screens, media, playlists, PoP, impressions; RBAC in CMS.

**Outcome:** SaaS-ready isolation.

---

## 5. Solution architecture (business view)

| Layer | Role |
|-------|------|
| **CMS** | Human control plane: content, screens, reports, releases |
| **API + DB** | System of record: tenancy, PoP, impressions, commands |
| **Web player** | Browser endpoints; reference behavior |
| **Native TV player** | Production edge: offline, kiosk, OTA, VAST cache |
| **Ad server (external)** | Optional VAST supply (DV360 etc.) |

---

## 6. Success metrics (suggested KPIs)

| KPI | Target direction |
|-----|------------------|
| % screens ONLINE (7-day) | High / improving |
| Time from publish → on-air | Minutes, not days |
| PoP coverage for scheduled owned media | High match to expected plays |
| AD_SLOT fill rate vs fallback rate | Tracked in Ad Impressions |
| OTA success rate | High on Device Owner fleet |
| MTTR with support bundle | Down vs pre-bundle baseline |
| Site visits for “content update only” | Down |

---

## 7. Risks and mitigations

| Risk | Mitigation |
|------|------------|
| Android boxes without Device Admin feature | Document limitation; kiosk/OTA silent install degraded |
| VAST CDN stickiness / same ids new creative | Identity includes stable media path; XML always re-fetched |
| API deploy blips drop PoP | Local PoP queue + retry |
| Emulator ≠ production TV | QA on real media players for DO/ADB |
| Scope creep (full SSP / OpenRTB) | Park behind explicit BRD addenda |

---

## 8. In-scope vs out-of-scope (business)

### In scope (current product)
- CMS + API + web player + Android native player  
- Pairing, heartbeats, commands, snapshots, support bundle  
- PoP + Ad Impressions + reports  
- VAST AD_SLOT + fallback + creative cache policy  
- OTA App Releases  
- Kiosk / technician unlock / Exit  

### Out of scope (unless new BRD)
- Full SSP/OpenRTB exchange  
- Non-Android native clients  
- Creative production / trafficking inside DV360 (external)

---

## 9. Dependencies & assumptions

- Reliable HTTPS connectivity for sync (offline play continues from cache).  
- Operators maintain correct API base on devices.  
- Ad tags reachable from venue networks when AD_SLOT is used.  
- Production hosting (e.g. Linux API + Netlify CMS) operated with basic security hygiene (SSH lockdown, backups).

---

## 10. Approval / next steps

| Step | Owner |
|------|--------|
| Review BRD + SRS/FRS/NFR | Product / business |
| Freeze requirements for a release train | Product + eng |
| Gap backlog (SSP Phase 2, etc.) | Product |

---

## 11. Document control

| Version | Date | Notes |
|---------|------|--------|
| 1.0 | 2026-09-15 | Initial BRD reflecting as-built Smartags + recent native/VAST/OTA/ops work |

*End of BRD*
