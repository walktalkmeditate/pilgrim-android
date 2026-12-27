---
title: "feat: Emaki, a painting for every moon, iOS PR #127 port (Android 2.2.0)"
type: feat
status: approved 2026-12-22, parts 1 and 2 done, part 3 waiting for the owner's phone
date: 2026-12-22
origin: ../pilgrim-ios/docs/superpowers/specs/2026-12-21-emaki-design.md
---

# Emaki port plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans, task by task. One branch and one PR for each part. The owner merges.

**Goal:** Each moon becomes one ink painting grown from its walks, on the walk summary and as a scroll beside the goshuin seals, as on iOS 2.2.0.

**Architecture:** The iOS split is kept file for file: a pure painter, a pure composer, a studio that reads, paints one thing at a time and keeps files, and thin screens. iOS's fixtures are copied into the tests, so both apps are held to the same pictures and decisions.

**Tech stack:** Kotlin, `android.graphics` on a scratch bitmap, Room (read only), Hilt, Compose, JUnit 4, Robolectric with native graphics. No new dependency.

**Authority:** (1) the iOS code at the pin, (2) the spec named above, (3) this plan. Pin: iOS `main` at `6b112a5`.

**Paths:** `P/` is `app/src/main/java/org/walktalkmeditate/pilgrim/`, `T/` is `app/src/test/java/org/walktalkmeditate/pilgrim/`, `I/` is `Pilgrim/` in pilgrim-ios.

## Rules for every task

- Read the Swift file whole before writing its Kotlin twin. Cite it in KDoc as `path:line@sha`.
- Copy the iOS test or fixture first and watch it fail.
- No schema change, no network, no analytics, no notification, no setting.
- No real walk enters the repository. Tests use iOS's made-up walks, which lie in the open sea.
- SPDX header on new files. American English. No `--no-verify`.
- Paint only off the main thread, one at a time, and never during a walk or a sitting.

## What differs on Android

| Topic | iOS | Android |
|---|---|---|
| Small shapes | Core Graphics on an 8-bit sheet | `Canvas` on an `ALPHA_8` bitmap, read back as bytes |
| Rows at once | `concurrentPerform` | a small fixed pool that paints whole bands |
| Numbers | `UInt32` wraps, ties round to even | `Int` wraps the same way, `Math.rint` |
| "Is this still wanted?" | task-local | passed to the canvas when it is made |
| Saved picture | HEIC behind the owner map, Caches | WebP (quality 90) behind the owner map, `cacheDir/emaki/` |
| Ledger | Application Support | `filesDir/emaki-ledger.json`: out of cloud backup, moved to a new phone with the walks, as the database is |
| Photos | Photos library ids | the `content://` addresses already kept with a walk |
| Weather | WeatherKit | Open-Meteo, same condition names |
| Scroll's home | second page of the Goshuin sheet | second page of the Goshuin screen |

A painting on Android will look the same but not match iOS pixel for pixel, because the two systems smooth edges differently. iOS and the original study already differ that way, and the same tolerance is used.

---

## Part 1: the brush (`feat/emaki-1-brush`)

Values in, picture out. Nothing visible in the app yet.

- [x] **1. Fixtures.** Copy `UnitTests/Fixtures/Emaki/` (85 cases, `probes.json`, 85 small pictures) to `app/src/test/resources/emaki/`. Port `EmakiFixtures` and `EmakiPictureComparison`.
- [x] **2. Numbers.** `EmakiMath`, random, noise, `EmakiPalette`, `EmakiSVGPath`. Every value in `probes.json` matches.
- [x] **3. Paper.** `EmakiCanvas`, `EmakiCanvas+Land`, `EmakiOwnerMap`, `EmakiPart`. Tests: owner map round trip, an unwanted painting gives nothing.
- [x] **4. First scene, then speed.** `EmakiMonth`, `EmakiStage`, strokes, trees, marks, High range. **Stop and time it** in an optimized build on an emulator. The goal is under 2 seconds on a modest phone. If it misses, fix the slow loop here, before eleven more scenes rest on it. *Measured on the arm64 emulator, release dex, no warm-up: slowest first painting 0.25 s (Meadow), most about 0.1 s, sixty lakes 0.57 s. Still to be timed on a real phone, in part 3.*
- [x] **5. Water.** Lakes, the returning lake and its seven stages, river, places. Scenes: Lake country, River valley, Still water, One great tree.
- [x] **6. Weather and night.** Lanterns, Reeds, Rain, Snow.
- [x] **7. The rest.** Meadow, Gates, Flock, the twelve visitors, stars, and the three rule-breaking moons.
- [x] **8. Proof.** All 85 pictures within iOS's tolerance. Edges: no walks, one walk, sixty walks, absurd numbers. A contact sheet, Android beside iOS, for the owner to look at.

## Part 2: the month (`feat/emaki-2-month`)

Real walks in, decisions out.

- [x] **9. Sky tables.** `AstronomicalEvents` in `P/core/celestial/` came with the Light Reading port (PR #303).
- [x] **10. Lines and places.** `EmakiLine`, `EmakiTrail`, `EmakiPlaces`: loops, streams, and which walks share one place.
- [x] **11. Choices.** `EmakiAlmanac`, `EmakiSceneChoice`, `EmakiVisitorChoice`, `EmakiAccent`. One test per scene, visitor and rule-break, as on iOS.
- [x] **12. Ledger and book.** `EmakiLedger`, `EmakiBook`: every past moon is decided once, oldest first, and later walks never change a finished one.
- [x] **13. Reader.** Room to plain values, one route at a time, so saving a walk never waits. Archived walks give only date, distance and sitting: Android has no talking left for them, because it sums the recordings that archiving deletes.
- [x] **14. Proof.** The same made-up year is run through iOS and Android, and the decisions must be equal: scene, visitor, accents, lake stage, spoken description. Done with three walkers compared in full (397 walks, again after a third were archived) and 200 small ones compared on scene, visitor and accents.

## Part 3: the scroll (`feat/emaki-3-scroll`)

What the walker sees.

- [x] **15. Shelf and studio.** Files, photo colors, the edition counter, one painting at a time, rest during a walk.
- [x] **16. Forgetting.** Hooked after the database change succeeds, in the three places a walk can lose its shape on Android: `deleteWalkById`, archiving through an import, and replacing a walk. (There is no "delete everything" here.) Test: after archiving, no file on disk still holds that route.
- [x] **17. Card on the summary.** Near the end, before sharing. Inks in once when it comes into view, fades with reduced motion, hides if painting fails.
- [x] **18. The scroll.** *Seals | Emaki* on the Goshuin screen, one moon a flick, opens at the present. Only the moon in front and one on each side stay in memory.
- [x] **19. One painting.** Full screen. Touching a lake or ridge names its walk and opens it. A list offers the same walks. TalkBack reads each moon's description. (An earlier wording promised zoom; iOS has none, so neither has Android.)
- [x] **20. Sharing.** One still image with the moon's name and the 歩 seal.
- [x] **21. Proof.** Full suite and lint, then the app on an emulator in light and dark, on a small screen, with large text, and as the shrunk release build. The checklist for the owner's phone is `docs/qa/2026-12-22-emaki-qa.md`.

Where part 3 differs from iOS:

- Painting asked for during a walk or a sitting waits for its end; iOS refuses and asks again later.
- A photo known only by its iPhone name lends no color, as on an iPhone that has lost the photo.
- The one painting is a full-screen dialog, and the scroll opened from a summary is a screen of its own, where iOS uses a pushed page and a sheet. A walk opened from that scroll still closes back onto it.
- The summary's sheet now remembers its place through its page (`SummarySheet`). Before, it came back at its top, opening afresh, from any screen that had taken its place, "share journey" included.

---

## Most likely to go wrong

1. **Slow phones.** Android reaches much weaker phones than an iPhone SE. Task 4 finds out early.
2. **Memory.** One painting needs about 18 MB while it is made and 6 MB to show. The working sheet is freed after each, and a failed allocation hides the card instead of crashing.
3. **A released walk that stays visible** in a saved picture. Task 16 checks the disk, not only the code.
4. **A flick that skips a moon.** It happened on a real iPhone and never in the simulator, so it is on the phone checklist.
5. **The release build behaving differently from tests,** as iOS 2.2.0 (119) did. Task 21 opens the summary and the scroll in the shrunk release build, not only in debug.

## Not in this plan

- Anything iOS left for later: a film of the painting, a widget, one scroll for a whole pilgrimage.
