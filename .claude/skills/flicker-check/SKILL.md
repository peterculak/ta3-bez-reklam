---
name: flicker-check
description: Record the Android app on the phone and find flicker, layout shifts and blank moments between screens, frame by frame. Use when the user asks to check for flicker, jumps, layout shifts, blank flashes or smoothness in ta3-android, and after any change to screens, transitions, the player or pictures.
---

# Flicker check

1. Build and install a **release** build (debug is several times slower): `./gradlew assembleRelease` in `ta3-android`, then `adb install -r app/build/outputs/apk/release/app-release.apk`. Never uninstall: that deletes the user's downloads.
2. Ask the user to leave the phone alone while it runs; if it is locked, ask them to unlock it.
3. Run **only what the change touches**, as with unit tests: one test (`run.sh cards`), several (`run.sh cards mini`) or a group by pattern (`run.sh 'grow*'`), about half a minute each. `run.sh` without names lists them. For something no scenario covers: `run.sh --do 'K; sleep 1; t 258 552; sleep 2; E Relácie'` (helpers are explained in `scenarios.txt`). `run.sh all` takes minutes: only before a release or after a change to navigation or motion as a whole, in the background. With `--compare <folder of an earlier run>` the earlier totals are printed below the new ones.
   Which one: show page cards `cards`, `cardsjoj`; a picture growing into its page `grow`, `growjoj`, `growback`, `growhome`; small player `mini`; Stiahnuté `pills`; tabs `tabs`, `fast`, `back`; loading `cold`, `first`, `browse`, `shows`, `channels`; Hľadať `search`; Domov `homeload`, `homelive`, `homepills`, its switches `homesections`, its YouTube chip `homeyoutube`, its Televízie chip `hometv`, its link to the settings `homeedit`; TV program `guide`.
   Each ends with `PASS`, `FAIL` + why, or `NO RESULT` + why (the taps missed, or nothing checks the screen): that is not a pass; fix the steps and run it again. Exit code 0 / 1 / 3.
   `FAIL` = BLANK, JUMP, BACK AND FORTH, EMPTY, a check that isn't so, or the app crashed. `PASS` does not cover shifts: those are only counted as "to look at" (video playing is counted there too), so look at the pictures.
   **Fixing a bug:** first a test for it, with `--do`: steps that lead to the bug and a check of what should be (`HAS 'text'`, `NOT 'text'`, `PLAYS`, `QUIET`; tap with `T 'text'`). It must say `FAIL` before the fix and `PASS` after it; run only that one meanwhile. If it is worth keeping, add it to `scenarios.txt` as `bug-<name>`; `run.sh 'bug*'` runs all of those. A test that plays an episode changes the user's place in it: avoid it, or tell the user first.
4. Look at the pictures in `shots/` of every change that is reported. The numbers only say where to look.

## Reading the report
- Each `b<n>` is one change on the screen. Every frame in it should be a mix of the page before and the page after.
- `BLANK`: the page went almost empty between two pages with content. Always a fault.
- `detour` / `bad`: a frame shows something that is neither page: a shift, a flash, a late picture. Below about 10 it is usually the tab's ripple or rounding.
- Not faults: the app's own start (home screen, splash), the keyboard sliding in, the small player moving to or from the corner, video playing, the cursor blinking.
- A spinner while something is fetched for the first time is real loading: what follows may replace it but must not push other things around.

- `GROWS`: the picture of a tile growing into its page or back (intended). Each frame is then measured against that movement: `way` is how far it is, 0 = in the tile, 1 = on the page. `JUMP` (too far in one frame), `BACK AND FORTH` and `EMPTY` (nothing in the box) are faults. The tiles' places are the `@tile` lines in `scenarios.txt`.
- **What the numbers can't see:** two pages that have the same kind of thing (title, logo, button, back arrow) in slightly different places. Every frame is then a clean mix, and it still looks like a shift. Compare the first and last picture of each change for that.
- **False alarms:** a channel's top picture plays highlights about a second after the page opens, and its picture is also its first show's. Both can be taken for a picture growing (`JUMP`, `EMPTY`, `BACK AND FORTH` in `grow`): look at the frames.
- `opening.py` measures how long opening a show and going back take; run it before and after.

## Fixing
- Fix the cause: the final layout from the first frame. No delays, no longer fades, no slower taps.
- Then run the same scenarios again and compare.

## Rules
- Never tap "Vymazať všetko" (Stiahnuté, about x 610-1030, y 1030) and never delete or re-download anything.
- `run.sh` mutes the phone, and pauses playback and restores the volume at the end, also when it is stopped.
- Positions in `scenarios.txt` are for the user's Pixel 6. If the layout changed, a tap can miss: check in the pictures that each step reached its screen.
