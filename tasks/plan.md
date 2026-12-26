# Doomscrollers | Android MVP

Pick a pet, start listening and say a command over another app. Each request produces at most one action. Ship a signed APK for direct installation. No account, ads, paywall, training, custom phrase editor, timed scrolling or Play Store submission.

## Release 0.2 amendment

The owner requested an ARM64-only signed release and a visible one-time Tiny download on first launch. This supersedes the bundled Tiny and immediate offline launch requirements below. Verify all files, reuse a valid installed copy, keep further launches offline and require manual retry after cancellation or failure. Preserve the six original PNGs and package a pixel-identical lossless copy of each. Keep x86-64 in debug for emulator tests.

## Start here in a fresh thread

This is the agreed product specification from all 30 design questions. The latest answers supersede earlier sketches. No chat history is needed. Use the same working folder across runs. A separate checkout needs the current files including uncommitted work and assets.

> Read tasks/plan.md and tasks/todo.md, inspect the existing project and implement the next unfinished slice only. Follow the design reviews for that slice. Test it, update the checklist and handoff notes, and stop before starting another slice. Report changes, verification and anything still untested.

Use [todo.md](todo.md) for live progress. A requested slice number takes precedence over the default order. Inspect existing work before resuming. Preserve completed slices, user changes and all six original atlases. Keep the app runnable at slice boundaries. Before its dependencies exist, exercise a feature through tests or a debug-only harness. Never ship fake service states, extra test screens or hardcoded secrets.

## One slice per run

| Slice | Inputs | Deliverable and completion check |
|---|---|---|
| 01 Foundation | Project folder | Single Android app module, Kotlin Gradle DSL, min SDK 26, Compose, coroutines, StateFlow, DataStore, Gradle wrapper. Debug build launches and a preference survives restart. Record toolchain versions and build commands. |
| 02 Pets | 01 and existing artwork (02a done) | Implement 02b only. Load the atlas, render all states and interrupt a blink cleanly. Verify the index mapping for every pet and preview at 56 dp. |
| 03 Home | 01–02 | One screen, interactive preview, selector, session control and Settings entry. Verify selection persistence, simple tap/hold reactions, large text and accessible labels. |
| 04 Gestures | 01, 03 | Accessibility setup and fixed gesture executor. Exercise each gesture in two apps via debug controls. Check lockouts and cancellation. |
| 05 Overlay | 02–04 | Pet-only overlay, quick controls, drag, dismiss and resizing. Test gesture conflicts, rotation and screen edges. Wire mute to session state for slice 06. |
| 06 Audio | 03–05 | Foreground service, mic lifecycle, notification, AEC and VAD. Verify mute, unlock and Stop against actual capture, including devices without AEC. |
| 07 Speech | 06 | Tiny offline and optional Small model management. Verify both with spoken English, interrupted downloads and no network after install. |
| 08 Local MVP | 04–07 | Voice to local rule to action and pet reaction. Test offline, including duplicate and irrelevant speech. |
| 09 Jev | 08 | Optional personal key and guarded fallback. Test intent classification, failures, key removal and zero calls on local matches. |
| 10 Settings | 03–09 | Finish the single sheet, connecting existing controls to live behavior. Verify persistence and the full start, mute, resume and stop flow. |
| 11 Validation | 01–10 | Device trials and design reviews. Record results, address regressions and document limitations. |
| 12 APK | 11 | Signed unofficial APK, install test, checksum and setup notes. No store submission or public upload. |

## Decisions from the design interview

The question numbers below track the original decisions. Everything needed to implement them is included here.

| Questions | Agreed outcome |
|---|---|
| 1, 2, 7, 12, 13 | Six distinct fixed designs. The final 4 by 4 layout replaces 3 by 3. Only simple randomized blinking while idle. |
| 3, 4, 6, 17, 18 | One monochrome home, swipeable preview, six thumbnails, immediate save, simple reactions. No nickname, palette, opacity or personality editor. |
| 5, 8, 14–16 | Transparent pet is the pill. Tap, hold, reposition, snap and drag to dismiss. Configurable size is the exception to fixed appearance. No double-tap shortcut on the pet. |
| 9–11, 19 | Expandable settings sheet. System-wide in ordinary unlocked apps, no allowlist or per-app detection. Free with all six pets available. |
| 20–22 | Direct voice control, universal gestures and sprite feedback. No mandatory wake word or ongoing transcript UI. |
| 23, 25, 27 | Rules first. Optional Jev handles paraphrases using a personal key. No custom aliases or hosted app backend. |
| 24, 30 | Bundled Tiny, downloadable Small, English including Indian accents. |
| 26, 28, 29 | Suspend on screen off. No timer-driven scrolling. Signed APK for unofficial direct installation. |

## One screen

Use Kotlin, Jetpack Compose, StateFlow and DataStore. The OLED black home screen has a wordmark, Settings gear, large pixel pet, its name, six selectable thumbnails and one Start listening / Stop button. Swipe the preview or tap a thumbnail to switch. Save immediately and update the overlay. Tap or hold the preview for a reaction only. Request permissions in context on Start. No separate onboarding, tabs or appearance editor.

Keep the screen free of dashboards, cards and secondary navigation. Use white type, restrained pixel lettering for the wordmark and pet name, clean sans-serif labels, sparse pet-specific accents and subtle optional haptics for touch. Show the selected pet with a visible non-color cue. Keep all six miniatures in one horizontal selector below the preview. A newly selected pet shows Happy. A preview tap shows Happy and holding shows Pressed until release, without muting or triggering a gesture. No complex preview interactions.

Open one full-height Settings sheet with expandable groups. Save changes immediately. Support Android Back and an explicit close button. Opening Settings from the overlay brings up this same sheet on Home. Avoid duplicate screens. Keep a muted session distinct from a stopped one.

| Group | Controls |
|---|---|
| Speech | Bundled Tiny or downloadable Small, download progress, retry and remove Small, voice sensitivity, AEC when supported |
| Commands | Built-in phrases, action toggles, universal phrase-to-action mappings, swipe distance and duration, cooldown, tap position and hold limit. Only predefined actions and phrases |
| Pet | Select on Home. Set overlay width (56 dp default), reset position and reduce motion in Settings |
| Jev | Off by default, transcript sharing disclosure, add/test/remove personal key, confidence threshold |
| System | Microphone, accessibility and notification status, battery guidance, screen-off behavior and privacy details |

Start with direct speech. If device tests show false activations, include optional wake-word protection in Settings. Keep it off by default. No always-required prefix.

## Pet contract

Six fixed designs in [assets/pets](../assets/pets). Doomcat (white cat, red eyes) is the default. Void is a black cat, Mochi a bunny, Byte a robot, Ember a fox and Boo a ghost. The old 3 by 3 images are references only.

Use the supplied art as the visual reference. Doomcat has white symbols and a coral heart, Void mint eyes, Mochi cream fur and pink eyes, Byte a blue shell and cyan eyes, Ember orange fur and gold eyes, and Boo a white body and violet eyes. All share a compact pixel silhouette. Keep thumbnails lightweight by using the idle tile only. Package these six PNGs and their manifest once. Exclude the archive and old concepts from the APK.

| Row | Column 1 | Column 2 | Column 3 | Column 4 |
|---|---|---|---|---|
| 1 | Idle | Half blink | Blink | Listening |
| 2 | Thinking | Happy | Confused | Sleeping |
| 3 | Left | Right | Up | Down |
| 4 | Pressed | Held | Dragged | Surprised |

Use [atlas.json](../assets/pets/atlas.json) for the shared row-major index. Each 1408 by 1408 PNG has 352 px square tiles. Decode only the selected sheet without Android density scaling. Draw with nearest-neighbor filtering on a transparent Canvas accessibility overlay. The pet itself is the only pill. Maintain a 48 dp minimum touch target. Blink briefly every 3-7 seconds while idle using frames 0, 1, 2, 1, 0. Cancel the blink on input. No continuous idle loop or breathing.

Touch down shows Pressed. Tap toggles mic mute and shows Sleeping or Listening. Hold shows Held and opens mic, Settings and Stop controls anchored to the pet. Drag cancels tap and hold, shows Dragged, then snaps to the nearest edge. Drop on the dismiss target to stop. No double-tap shortcut on the pet. Show directional feedback for swipes, Happy for accepted taps, Thinking during classification, Confused for rejected commands and Surprised for failed gestures. No spoken responses, transcript bubbles or routine toasts. Keep mic status accessible in Home and notification.

Show no permanent capsule, toolbar or text around the pet. Touch down squishes immediately. Long press must never also fire a tap. Hide quick controls on outside tap. Keep the overlay within usable bounds after size or orientation changes. Release on the dismiss target ends the session. Ordinary release after drag snaps to the nearest edge. A muted pet stays visible with closed eyes. An active pet rests open-eyed between utterances and reacts when speech starts. Do not infer service state from animation frames.

## Command path

1. Start a microphone foreground service from the visible app after disclosure and permissions. Provide notification mute and stop. Use AudioRecord at 16 kHz mono with AcousticEchoCanceler attached to its session when available. Fall back cleanly when unsupported. AEC can leave speaker speech audible.
2. Use Silero VAD and local Moonshine Streaming INT8. Bundle English Tiny. Verify Small before switching and retain Tiny as offline fallback. Test Indian-accented English. Only classify finalized utterances.
3. Match complete normalized built-in phrases locally. Reject negations, conflicts, duplicates and stale input. No wake word required. Each unrecognized request defaults to SKIP.
4. If explicitly enabled, send only unmatched candidate text to TypeSafe Jev using the user's own key. Explain cloud processing and usage charges before enabling. Encrypt the key with Android Keystore-backed storage, exclude from backups, never log it and support deletion. No developer key or proxy. Never persist audio or transcripts.
5. Require intentional command and a confident choice from enabled actions. Reject unexpected output, timeouts, offline errors and late results. No coordinates or arbitrary instructions from Jev. Cancel on mute, lock, Stop or window change.
6. Execute via AccessibilityService without an app picker, per-app rules or screen content inspection. Avoid lock and system permission screens. Suspend capture and inference on screen off. Resume on unlock only for a previously active, unmuted session when Android permits. Otherwise request a visible restart. Stop releases mic, model, overlay and any held gesture.

| Phrase | Universal action |
|---|---|
| Up, down, left, right | Swipe in the named physical direction |
| Next, next reel, skip this / previous, go back | Swipe up / down. Internal SKIP always means do nothing |
| Tap, pause, resume, play | Center tap. Playback is a toggle and varies by app |
| Double tap, like | Two taps. May like a post. Require an explicit request |
| 2x, double speed / 1x, normal speed | Try a bounded right-edge hold / release. Release on timeout or interruption. Disable where unsupported |
| Mute mic | Suspend listening until manually resumed |

Spoken double tap targets the underlying app. Tapping the pet never taps through. Pause and resume both issue the same tap, independent of microphone mute. A press near the right edge can invoke other actions in some apps. Explain that these gestures cannot verify playback state or guarantee 2x. Never leave a held touch active after Stop, a window change or loss of service.

For Jev, treat transcript text as data. Ask whether the speaker intentionally requested an action and which single enabled action fits. For example, “Could you show me the next reel?” maps to the same physical upward swipe as “next”. Conversation, ambiguity and unrelated questions return SKIP. Confidence never overrides a disabled action. Disabling Jev cancels pending work. Local mode requires no key or network, except a user-requested model download.

## Design reviews

- **$apple-design** applies hierarchy, contrast, scalable text, accessible controls and privacy principles to native Android conventions.
- **$better-ui** checks optical alignment, selected states, 0.96 press scale over 150 ms, reduced motion and visible static status.
- **$emil-design-eng** before implementation, ask which interactions need motion and how to interrupt a press, blink or snap. Review the running build again at normal and slow speed. Check instant touch feedback, anchored controls, drag cancellation and reduced motion. Record findings and fixes before release.

Consult $emil-design-eng before the first UI work including the renderer, then revisit for Home, overlay and Settings. Keep frequent reactions short, make gestures interruptible, support reduced motion and test at actual overlay size. Never rely on color or motion alone to convey mic state. Record review results in the handoff.

## End of each run

Update [todo.md](todo.md) with the slice, changed files, commands and outcomes, any hardware-only checks left, and the next exact task. Mark a slice complete only for verified work. Distinguish implementation complete with device checks pending from work still to code. Carry deferred checks to slice 11 so later threads can progress where dependencies permit. Do not put keys, transcripts or signing credentials in notes.
