> *The road is made by walking.*
> — Antonio Machado

# Pilgrim

A pilgrimage app for Android. Walk three ways: wander, seek the unknown, or honor a path someone else laid down. Capture voice reflections, sit in meditation. No accounts. No leaderboards. Your walks stay on your device.

[pilgrimapp.org](https://pilgrimapp.org) · [Google Play](https://play.google.com/store/apps/details?id=org.walktalkmeditate.pilgrim)

---

<table>
<tr>
<td><img src="docs/store-assets/storyboard/screens/1.png" alt="Path tab with a quote, the moon's phase, and the Wander, Honor, and Seek modes" /></td>
<td><img src="docs/store-assets/storyboard/screens/2.png" alt="Active walk with the map, the timer, stats, and the Meditate, Talk, and End controls" /></td>
<td><img src="docs/store-assets/storyboard/screens/4.png" alt="Meditation breathing circle" /></td>
<td><img src="docs/store-assets/storyboard/screens/5.png" alt="Walk summary with the route, the intention, and the elevation profile" /></td>
</tr>
<tr>
<td><img src="docs/store-assets/storyboard/screens/3.png" alt="A voice recording with its transcript, AI prompts, and the walk in its moon's ink painting" /></td>
<td><img src="docs/store-assets/storyboard/screens/8.png" alt="Journal ink path in dark mode, on the winter solstice" /></td>
<td><img src="docs/store-assets/storyboard/screens/6.png" alt="Goshuin seal collection" /></td>
<td><img src="docs/store-assets/storyboard/screens/7.png" alt="Emaki, one moon's walks as an ink painting" /></td>
</tr>
</table>

---

## What Pilgrim Is

Walking is thinking. It always has been. Aristotle walked while he taught. Wordsworth composed poems on foot. Matsuo Bashō walked the narrow road to the deep north and came back with haiku.

Pilgrim treats a walk as a creative practice — a moving meditation, a thinking space, a way of being in the world. The app holds your walk lightly: GPS route, pace, steps, elevation. It records your voice so you can speak thoughts without stopping. It offers a breathing circle when you want to pause and be still. When you return, it offers back what you gave it: a map of where you went, a transcript of what you said, writing prompts drawn from your own words.

That's the whole thing. No more, no less.

### What Pilgrim Is Not

- Not a fitness app. There are no calorie counters, no personal bests, no badges for streaks.
- Not a social platform. There is no feed, no following, no comparison.
- Not a data business. No analytics, no advertising, no behavioral profiling.
- Not a subscription. No paywall mid-walk, no features gated behind recurring payments.
- Not a cloud service. Your walks live on your phone. When you delete the app, they're gone with it — unless you exported them first.

---

## Features

**The walk itself**

GPS tracking with live pace sparkline, step counting, altitude gain, and waypoint marking. Three-way time breakdown shows how each walk split between walking, talking, and meditating — because those are genuinely different states of attention. A foreground service keeps tracking alive with the screen off for the length of a long walk, flushing data to disk on every significant sample so nothing is lost if the app is interrupted. Its notification shows the walk as it goes, and you can mark a waypoint or finish from there. Live weather via Open-Meteo is logged with each walk.

**Three ways to walk**

*Wander* has no aim: walk, talk, meditate. *Seek* follows the unknown. *Honor* follows a path someone else laid down.

**Seek**

Pick a duration and Seek shapes a one-way journey to fit it, then hides clearings in fog around you. They aren't random and aren't chosen: they grow from a one-way seed of your intention exactly as you typed it, the moment you set out, the ground you stood on, and a throw of entropy, so nothing about you can be read back out of it. As you near one, a sonar ping quickens, the haptic pulse rises, and a crescent of light on your position leans toward the hidden place. The walk's notification carries the distance and direction. Reach the fog and be still, and the way continues. Found places return on the summary map as halos in the light of the hour you reached them.

**Honor**

Follow a Way: the line another walk laid down, drawn faint beneath your own. Voices, cards, and arrival keep working with the screen off and the phone in a pocket.

- *A walk someone shared.* Open its honor.pilgrimapp.org link, or paste the address of its page, and walk the same ground, a faint companion keeping the sharer's pace beside you. Their voices arrive where they were spoken, their photos wait where they were taken, and you can answer them in the same place. Your answers stay on your phone.
- *Your own walk, again.* Walk one of your own walks a second time and meet what you said the first time, at the spot you said it.
- *A pilgrimage, a stage at a time.* The Camino de Santiago, the Kumano Kodō, and Shikoku's eighty-eight temples, downloaded from the open [open-pilgrimages](https://github.com/walktalkmeditate/open-pilgrimages) dataset. Each morning a stage opens with its own words, its distance, and its climb; at its end it closes with a line you can answer. Water announces itself a few hundred meters ahead, at most once an hour. Shelter, food, and a way out sit on the map as quiet pins that appear only when you zoom in close. On Shikoku, a temple ahead says once that its stamp office shuts at five, while there is still time to decide.
- *Maps with no signal.* Save the maps for a pilgrimage before you go and every stage renders with no reception at all: paths, water, place names, and contours. The route page says how much it will take before you tap. Settings → Data → Maps shows and removes what's saved.

**Voice**

Tap to record a voice note at any moment on the walk. Each recording is timestamped and pinned to a location. After the walk, whisper.cpp transcribes everything on-device — no audio is ever sent to a server. Auto-transcription runs after each walk when enabled, and skips gracefully when battery is low. Edit transcriptions inline to fix what the model got wrong. The transcriptions become the raw material for writing prompts.

**Meditation**

A dedicated meditation mode with an animated breathing circle. Set the rhythm (inhale, hold, exhale, rest). Meditation time is tracked separately and shown alongside walk time in the summary.

**Voice guides and soundscapes**

Downloadable meditation guide packs with spoken prompts during walks and meditation. Ambient soundscapes — forest, rain, ocean, stream, birds, fire, crickets — play seamlessly in the background with crossfade looping. Customizable bells mark the start and end of walks and meditation sessions.

**Whispers and cairns**

Leave a whisper, an ephemeral audio gift, at your location for others to find. Choose its mood, and whether it lingers for a day, a week, or a month. Walk within 42 meters of anyone's whisper and Pilgrim tells you it is there, or plays it softly if you've asked it to. The catalog is served from a live manifest, so new whispers arrive without an app update.

Place a stone to start a cairn, or add one to a cairn left by someone who passed before you. Cairns are permanent and grow through seven tiers, each with its own kanji, from a faint mark to the eternal cairn of 108 stones. Pass within 108 meters of one and Pilgrim lets you know.

**The Walk Reliquary**

Photos you happened to take along a walk appear in a quiet carousel on your walk summary — gathered passively from your device's media library by time and GPS. Nothing is copied, nothing is uploaded, nothing is stored; the app holds only a reference back to MediaStore. Long-press a photo and tap the pin to commit it as a relic: it becomes a circular thumbnail anchored to exactly where you stood when you took it. Scroll the carousel and the corresponding map pin glows. Tap a map pin and the carousel scrolls to meet it. Opt-in, default off. Photos without GPS are excluded. Screenshots are filtered out.

**AI writing prompts**

Six prompt styles — contemplative, reflective, creative, gratitude, philosophical, journaling — or one you write yourself, generated from your transcriptions, walk context, and pinned photos. The app reads your photos on-device via ML Kit — detecting landscapes, text, people, colors — and weaves what it finds into the prompts. All analysis is local. Copy them into your favorite AI and turn a walk into writing.

**Themes across walks**

Pilgrim notices the words you return to without meaning to: when something you spoke of weeks ago surfaces again, how long it has been walking with you, and when you first said it aloud. Recurring themes appear as chips on the intention screen — tap one and it becomes the intention you carry, in your words, never renamed. A few quiet noticings are woven into your prompts — a theme that surfaces near the same stretch of ground, a moon cycle closing — at most three lines, and most walks say nothing at all.

**Goshuin seals**

In Japan, pilgrims collect *goshuin* — vermilion ink stamps given at temples along a route. Pilgrim generates a digital seal for each walk, derived from its unique data: distance, duration, weather, elevation. Milestones mark the seal they fall on: a first walk and every tenth, your longest walk and longest sit, the first walk of a season, a first unknown found and a first Way walked to its end, then the tenth, twenty-fifth, fiftieth, and hundredth of both. The collection grows with your practice.

**Emaki**

Each moon you walk becomes one ink painting, made on your phone from your own walks. Their shapes become mountains and water; the hour and the weather set the sky. Turn back through every moon on one long scroll, touch a ridge to find its walk, or share a painting as a picture.

**The journal**

Your walks become an ink path down a scroll, and the landscape along it remembers them. Vermilion gates stand at your first walk and every tenth; weathered stone gates mark the walks where seeking found its thresholds. A seek that found places raises a small cairn, and a Way walked to its end leaves two staffs. The moon beside a walk shows that night's true phase, lanterns glow only for walks that met the dark, and petals, fireflies, dragonflies, or snow drift through with the season.

**Celestial awareness**

The Path tab opens with tonight's moon and a line to carry with you. Turn on *Celestial awareness* and the zodiac sign and planetary hour join each walk's summary. Share a walk and its summary gives back a light reading: one true sentence about the sky at the moment you set out. On the solstices and equinoxes, walks are quietly marked as you walk them, on the summary, and on the seal.

**Sharing**

Share a walk as a goshuin seal image, a hand-painted etegami postcard, or an ephemeral HTML walk page (no login required). Shared pages render on Mapbox's outdoors style with terrain contours and trail markings. Optionally include waypoints and pinned photos — both off by default, per-share opt-in. The walk is yours to keep or share as you see fit.

**Walk with me**

Turn on *Interactive* when sharing and the page becomes a living walk: the camera glides your route across a real map under your walk's true sun and weather, your voice recordings play at the places you spoke them, photographs appear where you took them, and meditations become breathing pools with your own soundscape playing low underneath. Viewers can take the guided walk or replay it minute for minute — *as it happened* — with the walker's own clock. Whoever reaches the end may leave one anonymous stone on the walk's cairn, which grows through the same tiers as the cairns on the trail. Recordings and full-size photos upload only when you choose Interactive, transcripts never leave the device, and pages expire — taking everything with them.

→ **[Walk one yourself](https://walk.pilgrimapp.org/9mYhRL7GWx)** — a real walk, shared from the app.

**Walk with the collective**

Opt-in anonymous counter that tracks total walks, distance, and meditation time across all pilgrims. Your Settings screen shows the collective progress mapped to real pilgrimage routes — from the Kumano Kodo to the Camino de Santiago. Sacred number milestones ring a temple bell. A streak flame tracks consecutive days someone, somewhere, has walked. The logo gently pulses when another pilgrim walked in the last hour.

**Appearance**

Colors shift with the seasons, calibrated to your hemisphere. Constellation mode turns the app starlit: deep indigo paper, drifting points of light, and an app icon of its own. Set it from Settings → Appearance. A home-screen widget (Jetpack Glance) shows your latest walk at a glance, or a daily mantra until you've taken one.

**Your data**

See all your walks rendered on [view.pilgrimapp.org](https://view.pilgrimapp.org) — right from the app, nothing uploaded. Tend them in a quiet browser editor at [edit.pilgrimapp.org](https://edit.pilgrimapp.org): edit reflections, archive what's done, and bring it all back as a single `.pilgrim` file. Export as `.pilgrim` packages (full data, importable). Export voice recordings separately as a zip. Import on a new device anytime.

---

## Privacy

Pilgrim is anonymous: there are no accounts, and nothing it sends says who you are. Everything you make on a walk lives on your device. The calls it does make are below; the [privacy policy](https://pilgrimapp.org/privacy) has the full account.

- Walk data: stored in a local Room database on the device
- Transcription: on-device via whisper.cpp (JNI); the model downloads once from cdn.pilgrimapp.org
- Writing prompts: made on-device; opening them looks up the start and end place names through the phone's own geocoder, usually Google's
- Image understanding: on-device via ML Kit
- Weather: Open-Meteo, with the walk's location at its start, and again when you open an Honor walk's overview
- Maps: Mapbox tiles, with Mapbox's usage telemetry turned off; saved pilgrimage maps render with no network at all
- Whispers and cairns: each walk asks walk.pilgrimapp.org for those near you, sending your location with no ID. Placing one stores its position; whispers expire, cairns are public and permanent
- Honor: a shared walk is fetched by its link from walk.pilgrimapp.org, and pilgrimages come from the public open-pilgrimages dataset on jsDelivr. Your answers to a shared walk stay on your device. A link tapped before the app was installed reaches it once, through the Play install referrer
- Audio: soundscapes, voice guides, and whispers download from cdn.pilgrimapp.org
- Sharing: a page anyone with the link can open. Route, distance, durations, and weather always; a note, elevation, steps, photos, and waypoints if you add them; transcripts never. *Interactive* uploads the recordings and full-size photos you pick and, unless you turn it off, trims 150 m from each end. The server asks Mapbox for a map image and DeepSeek for a haiku from the place, weather, and distance. Pages expire
- Dictating an intention: uses the phone's speech recognizer, which on some phones processes audio on Google's servers
- Feedback: a Trail Note becomes a public issue on GitHub
- Collective counter: opt-in, sends only totals (walk count, distance, meditation and talk time)

Shares, whispers, stones, feedback, and the counter carry an anonymous app ID, made on the device and used to limit abuse. There is no backend that knows who you are. There is no account to create. The Play Store data safety form declares every data type the app touches and why.

---

## Building

### Requirements

- JDK 17 (Temurin recommended)
- Android SDK with platform 36 installed (the app runs on Android 9, API 28, and later)
- Android NDK 28.2.13676358 (for the whisper.cpp JNI build)
- A physical device or arm64 emulator

### Setup

```bash
git clone https://github.com/walktalkmeditate/pilgrim-android.git
cd pilgrim-android
```

Copy the local-properties template and add your Mapbox tokens:

```bash
cp local.properties.example local.properties
# Edit local.properties:
#   MAPBOX_ACCESS_TOKEN=pk.xxx       (public token, baked into the build)
#   MAPBOX_DOWNLOADS_TOKEN=sk.xxx    (secret token, for the Mapbox Maven repo)
```

Build and run:

```bash
./gradlew assembleDebug
```

The app functions without a Mapbox token (maps will not render), but all other features work.

### Running Tests

```bash
./gradlew testDebugUnitTest        # unit tests (JUnit4 + Turbine + Robolectric)
./gradlew lintDebug                # Android lint
```

### Releasing

Releases run through GitHub Actions, mirroring the iOS two-track shape. Both workflows are manual (`workflow_dispatch`) and sign with the upload keystore via repository secrets.

```bash
# Publish to Play Internal Testing (TestFlight equivalent)
gh workflow run internal.yml --field version=1.0.1

# Promote to Play Production at 20% staged rollout
gh workflow run production.yml --field version=1.0.1
```

`production.yml` also commits the version bump back to `main`, tags `vX.Y.Z`, and creates a GitHub Release with the AAB + APK attached. Release notes are generated from conventional-commit history by `scripts/release-notes.sh`:

```bash
scripts/release-notes.sh            # buckets feat/fix/style since the last tag into
                                    #   build/changelog.md  (GitHub Release body)
                                    #   app/src/main/play/release-notes/en-US/default.txt
                                    #     (Play "What's new", <=500 chars)
```

`versionCode` is computed per-commit as `git rev-list --count HEAD`. A committed `whatsnew.txt` next to `default.txt` overrides the auto-generated Play note for a given release.

---

## Architecture

### Technology

- **Jetpack Compose + StateFlow** — UI and reactive state throughout (Material 3, heavily themed)
- **MVVM** — `ViewModel` + `StateFlow`, the direct analogue of the iOS `@Published` model
- **Hilt** — dependency injection
- **Room** — local persistence, with its own migration chain
- **DataStore (Preferences)** — settings
- **whisper.cpp via JNI** — on-device speech recognition
- **Mapbox Android SDK** — maps, and the offline tile regions saved for pilgrimages
- **ML Kit** — on-device image labeling, text, and face detection for prompt context
- **Media3 / ExoPlayer + AudioRecord** — soundscapes, voice guides, recording
- **Jetpack Glance** — home-screen widget
- **Foreground service** (`foregroundServiceType="location"`) — survives long, screen-off walks

### Structure

```
app/src/main/java/org/walktalkmeditate/pilgrim/
├── ui/
│   ├── home/         — journal scroll, walk list, ink/calligraphy path renderer
│   ├── walk/         — active walk, waypoints, intention, live stats, Seek and Honor on the walk
│   ├── honor/        — Ways, shared-walk import, pilgrimage catalog and routes, stage overview
│   ├── meditation/   — breathing circle, rhythm picker
│   ├── goshuin/      — seal collection + generative renderer
│   ├── emaki/        — the painted scroll, one ink painting per moon
│   ├── settings/     — preferences, data export, voice guides, soundscapes
│   ├── path/         — Path tab (start screen, celestial greeting)
│   ├── recordings/   — voice recording list + playback
│   ├── etegami/      — postcard share rendering
│   ├── onboarding/   — first-run permissions + welcome ritual
│   ├── navigation/   — Navigation Compose graph (single Activity)
│   ├── theme/        — seasonal color engine, typography
│   └── design/       — shared components, design system
├── walk/             — WalkController + recording orchestration; walk/honor: the Honor session in :tracker
├── honor/            — Honor links, the install-referrer handoff, the Ways sweep
├── data/             — Room entities/DAOs, .pilgrim package import/export; data/honor: the Ways store, pilgrimage packages, offline tiles; data/whisper, data/cairn: placement and tiers
├── domain/           — use cases, models
├── audio/            — capture + playback primitives
├── location/         — GPS source, foreground tracking
├── sensor/           — step counter
├── service/          — foreground walk service
├── permissions/      — runtime permission flows
├── widget/           — Glance widget
├── core/             — celestial calculator, AI prompts, themes across walks (core/threads), the Emaki painter (core/emaki)
└── di/               — Hilt modules
```

### Navigation

Single-Activity, Navigation Compose. First-run permission flow in `ui/onboarding`. MVVM with `ViewModel` + `StateFlow` / `SharedFlow` throughout (no LiveData, no RxJava).

### Design System

Typography uses Cormorant Garamond (display, headings, body) and Lato (timer, stats, captions) — variable-font TTFs with explicit weight axes. Never use Material defaults for type.

Colors: stone (accent), ink, parchment, moss, rust, fog, dawn. Seasonal vignettes shift the palette across spring, summer, autumn, winter, calibrated to hemisphere.

### Long-session reliability

The hardest part of this app is surviving a 45–90 minute walk with the screen off, battery saver on, and the device in a backpack. The tracking pipeline is built with explicit teardown: a `START_REDELIVER_INTENT` foreground service in its own `:tracker` process, with an ongoing notification, a battery-optimization exemption flow, structured concurrency scoped to the service lifecycle, writes flushed to Room on every significant sample, and exhaustive audio-session cleanup.

---

## Contributing

Pilgrim is open source under GPLv3. Contributions are welcome.

The app is built for long walks — sessions that last 30, 60, 90 minutes without interruption. The highest obligation when contributing is to not break that. A memory leak that manifests after 45 minutes, an audio player that doesn't clean up after itself, a coroutine that outlives its scope — these are not minor bugs. They are the app failing at the moment it matters most.

Before contributing:

- Read the resource safety guidelines in `CLAUDE.md`
- Study 2–3 existing screens before writing a new one — patterns exist for a reason
- Coroutines, audio players, `Flow` collectors, and location updates all require explicit cleanup paths
- Any PR that constructs platform builder objects (`WorkRequest`, `AudioFocusRequest`, `NotificationChannel`, `MediaItem`) must include a Robolectric test that calls `.build()` on the production class — runtime-validated builders fail on-device, not in faked unit tests
- Code should be self-documenting; comments that explain *what* the code does signal a refactor, not a note

Open an issue before starting significant work. Not for permission — for conversation.

---

## License

GNU General Public License v3. See [LICENSE](LICENSE).

    Pilgrim for Android
    Copyright (C) 2026 Walk Talk Meditate contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

---

[pilgrimapp.org](https://pilgrimapp.org)
