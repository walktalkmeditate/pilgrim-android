# Parity Spec: goshuin-seal

| field | value |
|---|---|
| **iOS pin** | `6089500` (pilgrim-ios PR #130, `fix/seal-writing`) |
| **Android HEAD** | `4ba28c6` |
| **Generated** | 2026-12-22 |
| **Type** | port (redraw of an existing slice) |

`S/` is `Pilgrim/Models/Seal/` in pilgrim-ios and `P/` is `app/src/main/java/org/walktalkmeditate/pilgrim/ui/design/seals/` here.

## Why

Android's seal was a sketch of the iOS one: another hash, evenly spaced straight lines, no hills, no weather, no wobble, no words around the edge. The same walk made two different seals. The same numbers now make the same one.

That holds for a walk moved from an iPhone by export, too. The hash reads distance and times to the last decimal, while the import keeps milliseconds and measures the distance again, so the import stores the four numbers the file carries (`walks.seal_*`, schema 14) and the seal is drawn from them. Walks imported by an earlier version have none; importing the iPhone's file again fills them in.

## What decides the shape

- SHA-256 over the route, distance, active time, sitting time, talking time and start (`S/SealHashComputer.swift:8-37@6089500`). Android used FNV-1a over fewer values. → `P/SealHash.kt`
- Radial lines, rings, arcs and dots are read from the hash's bytes, and the share of sitting and talking changes how many there are (`S/SealGeometry.swift:40-133@6089500`). → `P/SealGeometry.kt`
- The dry-brush gaps and the weather marks draw their chance from SplitMix64 in iOS's order, through Swift's closed-range rule, so they land in the same places. → `SealRandom` in `P/SealHash.kt`

## What is drawn, in order

`S/SealRenderer.swift:26-50@6089500` → `P/SealPainter.kt`, one shared drawing in 512 units for the screens, the FAB, the journal and the etegami.

- The hills as the third ring (`:166-216`) → `P/SealElevation.kt`
- The words around the edge, top and bottom, left to right, in the seal's ink (`:299-322`) → `P/SealWriting.kt`
- Rain, snow, wind and the other weather marks (`:52-109`)

## Faults fixed on iOS first

PR #130: the writing was mirrored, off to the sides and black, and rain never drew its marks. Android is ported from the fixed code, never from the faults.

## Deliberate differences

- iOS saves a finished seal as a picture. Android draws it each time from rows that no longer change, so only the unit can differ later: it follows the setting.
- The honored Way's ghost route (`P/SealWatermark.kt`) was at parity already and is untouched.

## How it is held

`app/src/test/resources/seal/seal-reference.json` holds the hash, geometry, hills and words iOS computes for four made-up walks, and `ref-a..d.png` the pictures it draws. `SealReferenceTest` compares the values exactly. `SealPictureTest` compares the pixels, and asks that each seal be closer to its own picture than to any other. The walks lie in the open sea; none is real.
