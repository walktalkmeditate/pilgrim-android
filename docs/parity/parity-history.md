# Parity history

The parity targets of Android 2.1.0 and 2.2.0, as `CLAUDE.md` recorded them while each release was being ported. Both Android releases have shipped; iOS 2.2.0 had not as of 2026-12-24. New features are built on both apps together.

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
