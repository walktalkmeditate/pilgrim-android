# Pilgrim Android — Claude Code Notes

Native Kotlin + Jetpack Compose port of `../pilgrim-ios`. See `/Users/rubberduck/.claude/plans/so-we-want-to-merry-scroll.md` for the phased port plan.

## Project facts

- **Application ID**: `org.walktalkmeditate.pilgrim` (same namespace as iOS).
- **License**: GPL-3.0-or-later. **No OutRun mention anywhere** — this is framed as a fresh project, not a fork, per direct user instruction.
- **Copyright**: `Walk Talk Meditate contributors`.
- **Versioning**: Android's major.minor tracks the iOS release it is at parity with (Android 2.0.0 is iOS v2.0.0 parity); patch numbers are per-platform, so an Android-only hotfix is 2.0.1 whatever iOS does. versionCode follows the release pipeline (commit count). Releases 0.1.0 through 1.5.x predate this rule.
- **Min SDK**: 28. **Target SDK**: 36. **Java toolchain**: 17.

## iOS and Android

- Build each feature on iOS and Android together. Before calling it done, compare screenshots of both and list anything one has that the other doesn't.

## Parity scope (frozen)

**Next parity target: pilgrim-ios 2.2.0, `main` @ `6b112a5`** (in TestFlight, not yet tagged), for **Android 2.2.0** (owner decision 2026-12-22). Its KDoc cites iOS at `@6b112a5`. The iOS pull requests since `v2.1.0`:
- **#127** (`d920f27`, Emaki, one ink painting a moon) and **#129** (`be7c8d3`, its crash fix, an iOS compiler matter): plan `docs/plans/2026-12-22-001-feat-emaki-port-plan.md`, PR #304 and the two after it.
- **#128** (`a9bfbe9`, "walk this again" on the summary's map): ported, PR #302.
- **#130** (`6b112a5`, the seal's writing): ported with the seal itself, PR #301. PR #303 brought Light Reading to parity in the same release.
- **#126** (`77cb84c`, WeatherKit wind speed): no port, Android reads Open-Meteo.

The section below is the shipped 2.1.0.

**Parity target: pilgrim-ios `v2.1.0` @ `b76e640`** (released 2026-10-31), for **Android 2.1.0** (Phase 22, owner decision 2026-10-29). The tag is `3b78728` (the stage-links merge) plus two build-number bumps, so `3b78728..v2.1.0` leaves nothing for the fold-in rule below, and `3b78728` stays the code pin the specs and KDoc cite. The iOS work since the 2.0.0 anchor (`v2.0.0` @ `7c200bf`, 2026-09-16, the Honor release) is four PRs (`git log --first-parent 7c200bf..3b78728`):
- **#91** (`e551b11`, "a temple ahead says it stamps until five", temple stamp hours): ported in 2.1.0, spec `docs/parity/2026-10-28-stamp-closing-port.md` and plan `docs/plans/2026-10-29-002-feat-temple-stamp-hours-port-plan.md`, both committed with that plan's branch.
- **#125** (`3b78728`, stage links): ported in 2.1.0, spec `docs/parity/2026-10-28-stage-links-port.md`, plan `docs/plans/2026-10-29-001-feat-stage-links-port-plan.md`.
- **#92** (`10540d0`, Mapbox telemetry off): no port, Android already matches it (`ui/walk/PilgrimMap.kt`).
- **#90** (`ab3f821`, App Store copy): no port, docs only.

KDoc written for 2.1.0 cites iOS at `@3b78728`; existing KDoc keeps its `@7c200bf` pins. Phase 21 (Android 2.0.0) targeted `v2.0.0` @ `7c200bf`, retargeted from `33b0dbc`, the Android v1.5.0 anchor (iOS later re-pointed its `v1.11.0` tag to `bcdf538`, which is `33b0dbc` plus a build bump). iOS closed `pilgrim-ios` #80 (`intentionEcho`) on 2026-09-16 without a code change, so it stays unfixed on both platforms and Android stays parity-exact. Anything iOS shipped AT OR BEFORE `3b78728` is in scope for the Android port. Anything iOS ships AFTER `3b78728` is OUT OF SCOPE, with one bounded exception, the fold-in rule (R2 in `docs/brainstorms/2026-09-28-ios-v200-parity-retarget-requirements.md`): iOS deltas landing before Android 2.1.0 ships are re-diffed and triaged. Chores, hotfixes, and incremental refinements to a surface this release touches fold in; new headline features, reverts of ported work, or redesigns require explicit user re-triage. The fold-in window closes when the parity gate starts; later iOS deltas are triaged the same way into the next Android release, so the gate runs once against a fixed pin. iOS PR #91 was re-triaged to Android 2.0.1 by the owner on 2026-10-13, then moved into 2.1.0 with stage links on 2026-10-29.

To list in-scope iOS history, and the post-pin deltas the fold-in rule triages:
```bash
cd ../pilgrim-ios && git log --oneline 3b78728
cd ../pilgrim-ios && git fetch && git log --oneline 3b78728..origin/main
```

Comparing to a future iOS HEAD past `3b78728` is fine for context, but parity work targets `3b78728` only.

## Architecture

- Jetpack Compose (Material 3 base, heavily themed).
- MVVM with `ViewModel` + `StateFlow` (direct Combine/`@Published` analogue).
- Hilt for DI.
- Room for persistence — **own migration chain (schema v8+, manual `MIGRATION_N_N+1` pattern); no schema import from iOS**.
- DataStore (Preferences) for settings.
- Navigation Compose, single Activity.
- Foreground service for long walks (`foregroundServiceType="location"`).

## iOS ↔ Android mapping quick-ref

| iOS | Android |
|---|---|
| SwiftUI | Jetpack Compose |
| Combine `@Published` | `StateFlow` |
| CoreData + CoreStore | Room (fresh schema) |
| WhisperKit | `whisper.cpp` via JNI |
| MapKit → Mapbox | Mapbox Android SDK |
| WeatherKit | Open-Meteo |
| Vision | ML Kit |
| Live Activities / Dynamic Island | Foreground-service notification |
| WidgetKit | Jetpack Glance |
| CoreHaptics | `VibrationEffect.Composition` |
| AVFoundation | AudioRecord + ExoPlayer |
| Photos framework | MediaStore |
| UserDefaults | DataStore Preferences |
| Keychain | EncryptedSharedPreferences (likely unused) |

## Backend URLs (reuse iOS endpoints, no changes)

- Collective counter: `https://walk.pilgrimapp.org/api/counter`
- Share worker: `https://walk.pilgrimapp.org` — `POST /api/share`, `PUT /api/share/{id}/{photos|audio}/{n}`, pages served at `/{id}`
- Voice guide / sound manifests: `https://pilgrimapp.org/*`
- Pilgrimage catalog: `https://cdn.jsdelivr.net/gh/walktalkmeditate/open-pilgrimages@main/index.json`, with packages under `https://cdn.jsdelivr.net/gh/walktalkmeditate/open-pilgrimages@<release>/routes/<routeId>/ways/`

Inbound app links (honor host only, manifest `autoVerify`): `https://honor.pilgrimapp.org/{shareId}` and `/{routeId}/{n}`, with n counted from 1 and at most 200; any other path on the honor host shows "this link needs a newer Pilgrim", except the bare root, which opens the app and shows nothing; the walk host is never claimed.

## Conventions

- Package root: `org.walktalkmeditate.pilgrim`.
- File-level license: SPDX header only — `// SPDX-License-Identifier: GPL-3.0-or-later`. No per-file copyright block; copyright lives in `LICENSE` and `README`.
- No OutRun references in code, comments, commit messages, tests, or docs.
- Prefer `StateFlow` / `SharedFlow` over `LiveData`.
- Prefer Coroutines + Flow over RxJava.
- Prefer Compose over XML views (new screens).
- Tests: JUnit 4 + Turbine for Flow assertions + Robolectric where a real Android runtime matters. (Switch to JUnit 5 later if the harness investment pays off.)
- **Platform-object builder tests**: any PR that constructs `WorkRequest`, `AudioFocusRequest`, `Intent`, `NotificationChannel`, `MediaItem`, or other platform objects with runtime-validated builders MUST include at least one Robolectric test that calls `.build()` on the production class. Faking the surrounding scheduler/coordinator is still correct for testing callers, but the builder path itself needs real-world exercise — otherwise runtime rejection only manifests on-device. Precedent: `WorkManagerTranscriptionSchedulerTest` (caught the `Expedited + BatteryNotLow` crash that shipped through 6 review cycles + Stages 2-D and 2-E because every unit test used `FakeTranscriptionScheduler`).
- Commit style: same as iOS (`feat:`, `fix:`, `chore:`, `docs:` scope prefixes).

## Long-session reliability

The hardest part of this app is surviving a 45-90 minute walk with screen off, battery saver on, and the device in a backpack. Design the tracking pipeline with explicit teardown:
- Foreground service returning `START_REDELIVER_INTENT` (after a kill every delivered start replays, so a replayed walk command is never applied), with an ongoing notification that updates live stats.
- Battery-optimization exemption request flow with clear "why" copy.
- Structured concurrency scoped to the service's lifecycle.
- Flush writes to Room on every significant sample, not only on walk finish.
- Audio session cleanup paths must be exhaustive.

## Dev environment notes

- Android SDK at `~/Library/Android/sdk` (platforms 34/35/36 installed).
- JDK 17 via asdf (`temurin-17.0.18+8`). If `./gradlew` fails on Java version, run `export PATH="$HOME/.asdf/shims:$PATH"`.
- Android Studio is not in `/Applications`. User may be working in VS Code; adjust tooling accordingly.

## Phasing — current state

Phases 0-15 shipped: 0-13 through Stage 13-XZ (PR #83) + v1.7.0 parity sweep (PRs #177–#193); **Phase 14 (Seek Mode) + Phase 15 (Journal Scenery)** landed 2026-07-16 (PRs #198/#199, plan `docs/plans/2026-07-14-001-feat-seek-mode-journal-scenery-plan.md`), released as v1.2.0 at exact parity with `c1745e8`. **Phases 16-18 (v1.9.0 parity) + the clearing-glyph fold-in shipped 2026-07-30** as v1.3.0 (code 590, PRs #203-#210, plan `docs/plans/2026-07-23-001-feat-ios-v190-parity-port-plan.md`) at parity with `b4decad`. **Phase 19 (Walk with Me interactive share, iOS v1.10.0 parity) shipped 2026-08-19** as v1.4.0 (code 650, PR #215 + active-walk map parity PR #227, plan `docs/plans/2026-08-14-001-feat-walk-with-me-interactive-share-plan.md`) at exact parity with `2ee1185` = the shipped iOS `v1.10.0` tag. See the port plan + autopilot memory entries for stage-level history. **Phase 20 (Thought Threads, iOS v1.11.0 parity) shipped 2026-08-31** as v1.5.0 (code 733, PR #229 plus #230–#232, plan `docs/plans/2026-08-25-001-feat-thought-threads-port-plan.md`) at parity with `33b0dbc`, reached through two pre-release fold-in hops (iOS PRs #72/#74, then #79). **Phase 21 (Honor, iOS v2.0.0 parity) shipped 2026-10-13** as v2.0.0 (code 912, Play Production at 20% staged; the flip is PR #294) per plan `docs/plans/2026-09-29-001-feat-honor-groundwork-own-shared-walks-plan.md` + requirements `docs/brainstorms/2026-09-28-ios-v200-parity-retarget-requirements.md`: Stage 21-0 (groundwork) merges to main first, with no release of its own (there is no 1.5.1; everything ships together as 2.0.0, and an emergency fix to 1.5.0 is cut from the `v1.5.0` tag); Stage 21-1 (Honor on your own and shared walks, Seek onto `:tracker`) lands on main behind the release flag; Stage 21-2 (pilgrimage stages, plan `docs/plans/2026-10-02-001-feat-honor-pilgrimage-stages-plan.md`) merged 2026-10-05 (PRs #271–#283), device pass 2026-10-06 (#284); Stage 21-3 (offline maps per stage, plan `docs/plans/2026-10-06-001-feat-honor-offline-maps-plan.md`, spec `docs/parity/2026-10-06-honor-offline-maps-port.md`) merged 2026-10-07 (PRs #285–#292), device pass signed off 2026-10-13 (`docs/qa/2026-10-07-honor-offline-maps-qa.md`); iOS PR #91 moved to 2.0.1 (owner, 2026-10-13). The owner released 2.0.0 on the 2026-10-13 sign-off, without a separate parity gate; the walk-based device rows waived in Stages 21-1 to 21-3 were never re-checked on a release build. **Phase 22 (Android 2.1.0, iOS `v2.1.0` parity) shipped 2026-10-30** as v2.1.0 (code 947, Play Production at 20% staged, raised to 100% by 2026-10-31) from PR #296 (stage links, iOS #125, plan `docs/plans/2026-10-29-001-feat-stage-links-port-plan.md`, U1–U12) and PR #297 (temple stamp hours, iOS #91, `e551b11`, spec `docs/parity/2026-10-28-stamp-closing-port.md`, plan `docs/plans/2026-10-29-002-feat-temple-stamp-hours-port-plan.md`, U20–U29, Room schema 13). Device pass 2026-10-30 on a OnePlus CPH2655 (Android 16): the temple checklist's § D (a route 2.0.0 installed, the launch hand-down, schema 13) passed D1–D4; the owner closed the pass there and released, so the walk rows and the stage-links checklist were not run on a device (`docs/qa/2026-10-29-temple-stamp-hours-qa.md`, `docs/qa/2026-10-29-stage-links-qa.md`).
