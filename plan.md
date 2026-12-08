# RIF is fun 5.6.22 — Morphe Patch Bundle Plan (`rifpatch`)

## 1. Goal & Scope

Build a clean, standalone Morphe patch repository (`rifpatch`) targeting **RIF is fun 5.6.22** (`com.andrewshu.android.reddit`, versionCode `4622`; optionally `com.andrewshu.android.redditdonation` for Platinum) compatible with **Morphe Manager v2.10.2**, using [`wchill/patcheddit`](https://github.com/wchill/patcheddit) as a technical reference (not a GitHub fork), while resolving current crashes and verifying every patch through automated and on-device testing before publishing live.

### Target Artifacts
| Component | Reference |
| --- | --- |
| Stock APK | RIF is fun `5.6.22` (`com.andrewshu.android.reddit`, APKMirror release `5-6-22`) |
| Patcher App | Morphe Manager `v2.10.2` (`morphe-manager-2.10.2.apk`) |
| Patcher Toolchain | `app.morphe.patches` Gradle plugin `2.1.1`, `morphe-patcher` `2.4.0`, `morphe-patches-library` `2.2.0`, `morphe-cli` fat JAR |
| Reference Codebase | `wchill/patcheddit` (`patches/.../redditisfun`, `extensions/redditisfun`, shared `customclients` hooks) |

### Licensing & Identity Requirements
Because `wchill/patcheddit` is licensed under **GPLv3 with Section 7 additional terms** (`NOTICE` file):
1. **No Fork / Distinct Identity (Section 7c):** Keep `rifpatch` as a standalone repository and never brand it as "Patcheddit".
2. **Attribution (Section 7b):** Any code derived from `wchill/patcheddit` must remain GPLv3 and display the required user-facing attribution in the app's Morphe Settings / About screen:
   > `This app uses code from Patcheddit. To learn more, visit https://reddit.com/r/patcheddit`
3. **Morphe Branding:** Retain `LICENSE_MORPHE.TXT` and offline license notices in the About/Credits screen.

---

## 2. Architecture & Repository Layout

Strip out all non-RIF Reddit clients (Boost, Sync, Relay, Infinity, Joey, BaconReader, Slide) to minimize build times, dependency surface, and crash blast radius.

```text
rifpatch/
├── build.gradle.kts
├── settings.gradle.kts                  # app.morphe.patches plugin + GitHub Packages MorpheApp registry
├── gradle.properties                    # AndroidX, Kotlin official style, Gradle caching
├── gradle/libs.versions.toml            # Pinned Morphe, OkHttp, Guava, Re2j, YouTube player, AndroidX versions
├── LICENSE / NOTICE                     # GPLv3 + Section 7 attribution
├── patches/
│   ├── build.gradle.kts                 # Builds *.mpp bundle + prepares HTTP/YouTube/license resources
│   ├── stub/                            # Compile-only Android API stubs
│   └── src/
│       ├── main/kotlin/app/morphe/patches/reddit/customclients/
│       │   ├── shared/                  # Shared patch abstractions (settings, crash log, HTTP, filters, links)
│       │   └── redditisfun/             # RIF 5.6.22 fingerprints, bytecode hooks, resources, bindings
│       └── test/kotlin/app/morphe/patches/reddit/customclients/redditisfun/
│                                        # JVM unit + DEX bytecode verification tests against stock APK
├── extensions/
│   ├── proguard-rules.pro
│   ├── shared/library/                  # Shared runtime helpers (HTTP, settings, crash logger, filters, links)
│   └── redditisfun/                     # RIF-specific Android runtime extension + JUnit unit tests
├── test/
│   ├── apks/                            # Gitignored local stock APK(s): rif-free-5.6.22.apk (+ optional platinum)
│   ├── device/                          # On-device instrumentation runner & suites
│   ├── test_patch_apk.py                # Builds .mpp, downloads morphe-cli, patches APK matrices
│   └── run_device_tests.py              # Compiles & runs instrumentation tests + logcat crash gate
├── .github/workflows/
│   ├── ci.yml                           # PR/push: buildAndroid, unit tests, string/list checks
│   └── release.yml                      # Tagged pre-release (-dev.N) & stable release (.mpp + patches-bundle.json)
└── plan.md
```

---

## 3. Environment & Tooling Prerequisites

The local build and test toolchain is **installed and verified** on this host:

| Tool | Status | Path / Version |
| --- | --- | --- |
| JDK 17 (Eclipse Temurin) | Installed | `JAVA_HOME=/home/ramon/.local/jdk-17` (`17.0.21.1+2`, Gradle/Android builds) |
| JDK 21 (Eclipse Temurin) | Installed | `/home/ramon/.local/jdk-21` (`21.0.13.1+2`, `~/.local/bin/java21` — required by `morphe-desktop` CLI) |
| Android SDK | Installed | `ANDROID_HOME=/home/ramon/.local/android-sdk` (`ANDROID_SDK_ROOT` set to same) |
| Android Platform & Build Tools | Installed | `platforms;android-36`, `build-tools;36.1.0` |
| Platform Tools (`adb`) | Installed | `/home/ramon/.local/android-sdk/platform-tools/adb` (`37.0.3`, symlinked in `~/.local/bin`) |
| Morphe Manager & CLI (gitignored) | Cached & verified | `test/.cache/morphe-manager-2.10.2.apk`, `test/.cache/morphe-desktop-2.6.4-dev.1-all.jar` |
| Stock RIF `5.6.22` APK (gitignored) | Verified | `test/apks/rif-free-5.6.22.apk` (`com.andrewshu.android.reddit`, `4622`, SHA-256 `88d39f85...`) |
| CLI Helpers | Installed | `gh` (authenticated as `nullfieldloop`, verified `HTTP 200` on `maven.pkg.github.com/MorpheApp/registry`), `curl`, `python3`, `tar` |

Remaining per-run / local-only prerequisites (do **not** commit to git):
1. **GitHub Packages Credentials:** Export `GITHUB_ACTOR=nullfieldloop` and `GITHUB_TOKEN=$(gh auth token)` when running Gradle so it can resolve `app.morphe` artifacts from `https://maven.pkg.github.com/MorpheApp/registry`.
2. **Android Test Target:** Connect a USB/Wi-Fi `adb` device (or Android Emulator AVD API 34–36) with `morphe-manager-2.10.2.apk` installed for Tier 3/4 testing.

---

## 4. Crash Diagnosis & Stabilization Strategy (Phase 0)

Because the current `wchill/patcheddit` base is reported as **crashing**, we will **not** port all 20 patches blindly at once. Instead, we will isolate and fix crashes systematically:

### Known RIF 5.6.22 Crash & Failure Vectors to Audit Immediately
1. **Startup / DEX Verification Crashes (`VerifyError`, `NoSuchMethodError`, `NoSuchFieldError`, `AbstractMethodError`):**
   - Caused by mismatched Smali register allocation, extension class desugaring/R8 stripping, or Morphe patcher `2.4.0` vs Morphe Manager `2.10.2` bundle compatibility.
2. **Morphe Settings Screen Crash (ref: `patcheddit#172`):**
   - Crashes when opening Morphe Settings inside RIF's Settings menu (often resource ID inflation, theme/AppCompat attribute mismatch, or SDK-level API calls).
3. **Inline Media Fast-Scroll Video Detach Crash (ref: `patcheddit#163`):**
   - Removing/detaching an active inline video player during `RecyclerView` / `ListView` layout or scroll state transitions.
4. **Post-Reply / Comment Submit Crash (ref: `patcheddit#161`):**
   - Crash immediately after submitting a reply (verify hooks on comment submission / refresh callbacks and ensure no stacked third-party patch conflicts).
5. **OAuth / `Forbidden` API Errors (ref: `patcheddit#156`):**
   - Differences in User-Agent, OAuth token/client spoofing headers, or WebView login redirect handling.
6. **Known Open Bug — `r/randnsfw` via RedditRand (ref: `patcheddit#176`):**
   - `RandomSubreddit.java` sends `nsfw=true`/`false`, whereas `api.redditrand.com` expects `nsfw=1`. Fix during P2 implementation.

### Incremental Bring-Up & Bisection Protocol
1. **Stage 0 (Baseline):** Build a minimal bundle containing **only** `RIF Morphe settings` + `Log exceptions` + `Reddit API fixes`. Patch stock RIF 5.6.22 via `morphe-cli`, install, launch, open Morphe Settings, log in, load feed, and inspect `adb logcat`.
2. **Capture Any Crash:** If the baseline or any subsequent patch crashes, capture the full `adb logcat` stack trace + Morphe fatal crash log, add a regression test reproducing the exact failure, and fix before moving to the next priority tier.
3. **Layer by Priority (P0 → P1 → P2 → P3):** Add patches one tier (or one patch) at a time, re-running Tier 2 bytecode tests and Tier 3 smoke tests after each addition.

---

## 5. Priority List (All 21 Patches)

### P0 — Foundation, Crash Diagnostics & Core Reddit API (Blocking)
Must be 100% crash-free before layering any other patch.

| # | Patch Name | Default | Category | Dependencies / Notes | Key Risks |
| :-: | --- | :-: | --- | --- | --- |
| 1 | **RIF Morphe settings** | On | Interface | Foundation menu + resource injection for all patch toggles and About/Credits | Theme/resource inflation crashes on Android 7–16 (`#172`) |
| 2 | **Log exceptions** | On | Diagnostics | Depends on `RIF Morphe settings`; hooks fatal crashes & Android error/warning logs | Must not recurse or crash inside uncaught exception handler |
| 3 | **Reddit API fixes** | On | Login & API | Bundles OAuth spoof hook, WebView login fix, guest listings, API lookups, gallery image recovery, more comments, `/s/` share links, `r/all` JSON endpoint | `Forbidden` 403 errors (`#156`), login redirect loops, gallery cache regressions |
| 4 | **Explain Reddit blocks** | On | Feed | Runs silently in background (no Morphe Settings row); explains signed-in feed blocks without altering requests or other API errors | Must pass through non-block API errors untouched |

### P1 — Next Up (`Change app name`) & High-Impact Daily-Driver Fixes (Ads, Core Media & Links)
Implement **#5 `Change app name` first**, then proceed through the remaining P1 daily-driver fixes.

| # | Patch Name | Default | Category | Dependencies / Notes | Key Risks |
| :-: | --- | :-: | --- | --- | --- |
| 5 | **Change app name** *(Next)* | **Off** | Interface | Opt-in Morphe patch with a string option (`app-name`) to customize the launcher/app label (`app_name` / `android:label`) when enabled; leaves stock `"rif is fun"` untouched when off | Resource string/manifest label update must not break `aapt2` or multi-locale `strings.xml` |
| 6 | **Block ads** | On | Ads & tracking | Blocks native ad slots, feed, banner, and image-album ads; must keep Platinum safeguard | Ad slot removal breaking list adapter item types/view recycling |
| 7 | **Fake reddit premium** | On | Ads & tracking | Unlocks pro/premium features without ads | Interactions with `Block ads` and free vs Platinum SKU checks |
| 8 | **Fix Redgifs API** | On | Media | Restores native Redgifs playback + graceful handling of unavailable/deleted videos | Auth token refresh, HTTP 404/410 unavailable video handling |
| 9 | **Use public imgur API** | On | Media | Fixes Imgur albums, galleries, thumbnails, and links with titles | Rate limits, missing album metadata, thumbnail fallback |
| 10 | **Fix comment video links** | On | Media | Native playback of `v.redd.it` videos embedded in comments | Target method bytecode matching (`CommentVideoTargetsTest`) |
| 11 | **Fix escaped URLs** | On | Links | Repairs backslash-escaped punctuation (`\_`, etc.) in posts & comments; toggleable in settings | Avoid corrupting intentional backslashes in code blocks |
| 12 | **Fix broken markdown links** | On | Links | Repairs malformed user (`u/`) & subreddit (`r/`) links while preserving code & normal links; toggleable | Regex edge cases / Re2j performance on long comments |

### P2 — Rich Media, Posting, Discovery & UX Improvements
Higher UI complexity; test thoroughly for lifecycle and layout crashes.

| # | Patch Name | Default | Category | Dependencies / Notes | Key Risks |
| :-: | --- | :-: | --- | --- | --- |
| 12 | **Inline media** | On | Media | Renders images, albums, GIFs, and videos inline in comments/text posts (`preview.redd.it`, `i.redd.it`, `v.redd.it`, and **Giphy** comment GIFs `giphy.com` / `media*.giphy.com` / `![gif](giphy\|...)`) + width/alignment settings | **High crash risk:** fast-scroll video detach (`#163`), memory/bitmap OOM |
| 13 | **Fix embedded YouTube playback** | On | Interface | Bundles `android-youtube-player` HTML (`13.1.0`) for in-app YouTube/Shorts without altering external link settings | WebView JS bridge errors, fullscreen rotation, Shorts URLs |
| 14 | **Post to profile** | On | Comments & posting | Adds account-aware `u/<user>` destinations to Submit and own-profile menu | Multi-account switching, logged-out state, post-submit crash (`#161`) |
| 15 | **Fix random subreddit** | On | Feed | Restores `r/random` & `r/randnsfw` via RedditRand (default) or Reddit search | **Fix open bug `#176`:** pass `nsfw=1` instead of `nsfw=true` to RedditRand |
| 16 | **Prefer high refresh rate** | On | Interface | Requests highest supported refresh rate on adaptive-refresh displays | No-op safety on API < 30 / fixed-60Hz devices |
| 17 | **Fix history import** | On | Advanced | Merges missing visited links from backups without overwriting existing browsing history | SQLite transaction safety, duplicate key handling, large backup imports |

### P3 — Advanced Filtering & Expert Mode Patches
Opt-in or complex configuration patches; verify zero side effects when disabled.

| # | Patch Name | Default | Category | Dependencies / Notes | Key Risks |
| :-: | --- | :-: | --- | --- | --- |
| 19 | **Universal content filtering** | On (filters off by default) | Content filtering | Local post & comment branch filters (keywords, regex, flair, domain, community, karma, comment count, post type, controversial; collapse vs hide) | Filter UI crashes, regex DoS (use Re2j), accidentally hiding all posts when off |
| 20 | **Permanently disable NSFW** | **Off (Expert)** | Content filtering | Adds irreversible NSFW lock checkbox in settings; must **not** activate automatically | Verify unselected patch leaves no UI; verify enabled patch stays off until user opts in |
| 21 | **Spoof client** | **Off (Expert)** | Login & API | Depends on `Reddit API fixes`; restores legacy pre-2.3.0 OAuth options so user can launch once to migrate into API settings | Verify clean migration + no crash when subsequently deselected |

---

## 6. Four-Tier Test Plan (Required Before Pushing Live)

Every change must pass all 4 tiers before a release is promoted to live.

### Tier 1 — Build & Static Verification (Automated, CI + Local)
- [ ] `./gradlew :patches:buildAndroid --no-daemon` succeeds cleanly and outputs `patches/build/libs/*.mpp`.
- [ ] `./gradlew :patches:checkStringResources` passes (valid XML string formatting, no broken placeholders).
- [ ] `./gradlew :patches:generatePatchesList` regenerates `patches-list.json` with exactly the expected 20 RIF patches, accurate descriptions, defaults, options, and target version `5.6.22`.
- [ ] Verify ProGuard/R8 rules do not strip reflection-invoked extension entrypoints or Morphe hook targets.

### Tier 2 — JVM Unit & Bytecode Patching Tests (Automated, No Device Needed)
- [ ] **Extension Unit Tests (`./gradlew :extensions:redditisfun:test :extensions:shared:library:test`):**
  - Escaped URL unescaping (normal URLs, backslash-escaped punctuation, code blocks).
  - Broken markdown link repair (`u/`, `r/`, nested brackets, fenced/inline code preservation).
  - Universal content filtering engine (wildcard, `exact:`, `regex:`, domain/subdomain, karma min/max, comment count, post types, collapse vs hide).
  - Random subreddit URL builder (verify `nsfw=1` for `r/randnsfw` on RedditRand + fallback error handling).
  - Redgifs & Imgur API JSON parsers (valid video, unavailable/404 video, Imgur album with/without titles, incomplete gallery metadata).
  - History import merge logic (preserves existing visits, inserts missing visits, idempotent on re-import).
  - Reddit block explanation classifier (recognizes signed-in feed blocks, leaves unrelated HTTP 4xx/5xx untouched).
- [ ] **Bytecode & Fingerprint Tests (`RIF_FREE_APK=test/apks/rif-free-5.6.22.apk ./gradlew :patches:test`):**
  - All 20 patches resolve every fingerprint against stock RIF `5.6.22` with zero `PatchException`s.
  - `CommentVideoTargetsTest` and `PlatinumAdSlotSafeguardTest` pass.
  - Add per-patch bytecode integrity tests verifying patched DEX methods pass verification and have no invalid register references.

### Tier 3 — End-to-End CLI Patching & On-Device Instrumentation Tests (Automated via `morphe-cli` + `adb`)
Run via `test/test_patch_apk.py` and `test/run_device_tests.py` against an Android Emulator or USB device:

1. **Patch Matrix Verification (via `morphe-cli`):**
   - **Matrix A (Minimal Core):** `RIF Morphe settings` + `Log exceptions` + `Reddit API fixes` — must patch, sign, install, and cold-launch cleanly.
   - **Matrix B (Default User Selection — 18 patches):** All default-on patches — must patch, sign, install, and pass full smoke suite.
   - **Matrix C (Full Expert Mode — all 20 patches):** All 20 patches including `Permanently disable NSFW` and `Spoof client` — must patch, sign, install, and pass smoke suite.
2. **Automated Runtime Crash Gate (`adb logcat`):**
   - Clear `logcat`, install patched APK, launch main activity, navigate Settings → Morphe Settings → About/Crash Logs, open a subreddit feed, open a thread, scroll aggressively.
   - **Fail build immediately** if `logcat` contains any `FATAL EXCEPTION`, `AndroidRuntime`, `VerifyError`, `NoSuchMethodError`, `NoSuchFieldError`, `ClassNotFoundException`, `Resources$NotFoundException`, or non-empty Morphe fatal crash log.
3. **Instrumentation Fixtures (`run_device_tests.py`):**
   - Verify HTTP hooks, Reddit API probe, Redgifs/Imgur handlers, and extension preferences persistence inside the Morphe-signed APK.

### Tier 4 — Morphe Manager v2.10.2 & Manual QA Checklist (Pre-Live Gate)
Before publishing a stable release, test the **exact user flow** on a real Android device (or emulator with Morphe Manager `v2.10.2` installed):

1. **Morphe Manager Integration:**
   - Install `morphe-manager-2.10.2.apk`.
   - Point Morphe Manager at the pre-release `patches-bundle.json` / `.mpp` source.
   - Select stock RIF `5.6.22` APK, verify all 20 patches appear with correct names, descriptions, and default/Expert Mode states.
   - Patch and install directly through Morphe Manager (both default selection and Expert Mode selection).
2. **Feature-by-Feature QA Matrix:**
   - [ ] **P0 — RIF Morphe settings:** Opens without crash; all included patch toggles appear; deselected patches do not leave dead options; About screen shows version + Patcheddit GPLv3 Section 7b attribution.
   - [ ] **P0 — Log exceptions:** Trigger/check error log viewer & fatal crash log viewer in Morphe Settings; copy/export works.
   - [ ] **P0 — Reddit API fixes:** OAuth sign-in succeeds (WebView login), `r/all` loads, galleries load, "load more comments" works, `/s/` share links open in-app, replying to a thread succeeds without crash.
   - [ ] **P0 — Explain Reddit blocks:** Block explanation surfaces cleanly on recognized signed-in feed blocks; normal network/API errors remain unchanged.
   - [ ] **P1 — Block ads & Fake reddit premium:** Zero native/feed/banner/album ads; pro features accessible.
   - [ ] **P1 — Fix Redgifs API:** Plays Redgifs video natively with audio; unavailable Redgifs shows clean error without crash.
   - [ ] **P1 — Use public imgur API:** Imgur single images, albums, galleries, thumbnails, and titled links load properly.
   - [ ] **P1 — Fix comment video links:** `v.redd.it` link inside a comment plays natively.
   - [ ] **P1 — Fix escaped URLs & Fix broken markdown links:** Test posts/comments with `\_` URLs, malformed `[r/sub]` / `u/user` links, and code blocks (code blocks untouched); verify settings toggles work.
   - [ ] **P2 — Inline media:** Images, albums, GIFs, and videos render inline in comments & text posts; width slider (25%–100%) and alignment work; **stress-test fast scrolling away from a playing inline video** (zero crash).
   - [ ] **P2 — Fix embedded YouTube playback:** YouTube standard video and Shorts play in-app; external link preferences respected.
   - [ ] **P2 — Post to profile:** Submit screen and own-profile menu show active account profile destination; switches properly with accounts.
   - [ ] **P2 — Fix random subreddit:** Both `r/random` and `r/randnsfw` load via RedditRand and via Reddit search; error shown cleanly on failure.
   - [ ] **P2 — Prefer high refresh rate:** Verify 90/120Hz requested on adaptive-refresh device (via Developer Options "Show refresh rate").
   - [ ] **P2 — Fix history import:** Import backup containing both overlapping and new history entries; existing history preserved and missing entries merged.
   - [ ] **P3 — Universal content filtering:** Filters inactive by default; test post filter (domain/flair/karma/type) and comment filter (collapse mode vs hide mode); refresh shows expected filtering.
   - [ ] **P3 — Permanently disable NSFW (Expert):** Inactive by default after patching; once user explicitly locks it, cannot be turned off in app settings.
   - [ ] **P3 — Spoof client (Expert):** Restores legacy OAuth values into API settings on launch; app continues working after repatching without this patch.
   - [ ] **P3 — Change app name (Opt-in):** Disabled by default (stock `"rif is fun"` preserved); when enabled with a custom `app-name` option, `aapt2 dump badging` and Android launcher show the custom app label.

---

## 7. Execution Milestones & Release Gate

| Milestone | Deliverable | Exit Gate |
| --- | --- | --- |
| **M1: Repo & Toolchain Setup** | Gradle project, Morphe plugin `2.1.1`, CI workflow, local JDK 17 + Android SDK + stock RIF `5.6.22` APK | Empty/stub `.mpp` builds cleanly |
| **M2: P0 Bring-Up & Crash Fix** | `RIF Morphe settings`, `Log exceptions`, `Reddit API fixes`, `Explain Reddit blocks` | Tier 1–3 pass; zero crashes on launch, settings, login, feed, reply |
| **M3: `Change app name` + P1 Daily-Driver Patches** | **First:** `Change app name` (opt-in, default off); **then:** Ads, Premium, Redgifs, Imgur, Comment video, Escaped URLs, Broken markdown | Tier 1–3 pass; unit + bytecode tests added for all 8 patches |
| **M4: P2 Rich Media & UX** | Inline media, YouTube, Post to profile, Random subreddit (`#176` fixed), High refresh rate, History import | Tier 1–3 pass + inline video fast-scroll stress test passes |
| **M5: P3 Filtering & Expert Mode** | Universal content filtering, Permanently disable NSFW, Spoof client | Tier 1–3 pass across Matrices A, B, and C |
| **M6: Pre-Release & Live Push** | Tagged `-dev.1` pre-release tested end-to-end in **Morphe Manager v2.10.2** (Tier 4) | All Tier 4 QA checkboxes green → tag stable `v1.0.0` release |

---

## 8. Agent Implementation & Review Handoff Contract

This section defines the handoff between the **implementing agent** (writing code from `plan.md`) and the **reviewing/testing agent** (reviewing PRs/commits and executing the verification suite before anything goes live).

### Rules for the Implementing Agent
1. **Work in Milestones (M1 → M5) in Priority Order (P0 → P3):** Do not dump all 20 patches in one unverified commit. Keep commits/PRs scoped per milestone (or per logical patch group) so any crash can be bisected cleanly.
2. **Never Fork or Copy Non-RIF Clients:** Only port/adapt code needed for RIF is fun `5.6.22` (`com.andrewshu.android.reddit` / optional `com.andrewshu.android.redditdonation`). Omit Boost, Sync, Relay, Infinity, Joey, BaconReader, and Slide.
3. **Respect GPLv3 Section 7b & 7c:**
   - Use `rifpatch` branding (never "Patcheddit" as project name).
   - Include `LICENSE`, `NOTICE`, and the required user-facing attribution string in the Morphe Settings About screen.
4. **Do Not Commit Secrets or APKs:** Ensure `.gitignore` excludes `test/apks/`, `test/.cache/`, `test/output/`, `local.properties`, `*.apk`, `*.p12`, and `*.jks`.
5. **Verify Before Handoff:** Before passing work back for review/testing, run and include output summaries for:
   - `./gradlew :patches:buildAndroid --no-daemon`
   - `./gradlew :patches:checkStringResources`
   - `./gradlew :patches:generatePatchesList`
   - `./gradlew :extensions:redditisfun:test :extensions:shared:library:test`
   - `RIF_FREE_APK=test/apks/rif-free-5.6.22.apk ./gradlew :patches:test` (if the stock APK is present locally)
6. **Document Fixes & Known Risks:** In your handoff summary, list:
   - Which patches/milestones were implemented
   - Any crash fixes applied (especially for Morphe settings inflation, inline video detach, post-reply, OAuth/Forbidden, and RedditRand `nsfw=1`)
   - Exact test commands run and their pass/fail status
   - Any open caveats or items requiring on-device Tier 3/4 verification

### Review & Verification Checklist (Reviewer / Testing Agent)
When the implementing agent hands work back:
1. Audit diff for license/attribution compliance, non-RIF bloat, ProGuard/R8 rules, and Smali register/signature safety.
2. Re-run **Tier 1** (build, string resources, `patches-list.json` schema for all 20 patches) and **Tier 2** (extension unit tests + DEX bytecode tests against stock RIF `5.6.22` APK).
3. Run **Tier 3** (`morphe-cli` patching across Matrices A, B, C + `adb logcat` crash gate + instrumentation fixtures).
4. Execute **Tier 4** (Morphe Manager `v2.10.2` pre-release test + manual QA checklist) before approving a live release.
