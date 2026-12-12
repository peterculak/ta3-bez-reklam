# Spec: the video keeps playing when minimised (in the app, and over other apps)

Planned with the user on 2026-12-12. Goal, in the user's words: the mini player inside the app should play the video,
not just show a thumbnail; then picture-in-picture (PiP) that works "exactly like that YouTube one".

Three steps, one session each, in this order: 1 measure YouTube, 2 mini player, 3 PiP.

Rules for all of it:
- Measure YouTube from a recording, frame by frame. Never guess motion, sizes or timing.
- Reuse the existing player code (`player/PortraitPlayer.kt`, `player/PagePlayer.kt`, `ui/MiniPlayer.kt`). No look-alikes.
- Test on the phone with a release build, record it, and measure ours the same way before calling it done.

## How it is today (checked in the code on 2026-12-12)
- `ui/MiniPlayer.kt`: a bar above the bottom tabs with the artwork (80x45 dp), title, play/pause and close.
- `PlayerPage.close()` pauses a video when the player page is closed, so the bar only ever holds a paused video.
- `PagePlayer.kt` (ON_STOP) and `PlayerActivity.onStop` pause a video when the app is left.
- The upright player lives in `MainActivity`; full screen is a separate activity, `PlayerActivity`.
- The picture is a `PlayerView` in `PortraitPlayer.kt` and another in `PlayerActivity.kt`; one `MediaController` drives
  whichever was bound last. A sound-only download showing online video uses a second, silent player (`VideoSwap.kt`).
- No PiP anywhere. minSdk 26, targetSdk 36; the test phone runs Android 17.

## Step 1: measure YouTube (done 2026-12-12, except the PiP cases listed under Measurements B)
The user records on the phone (the user says when to start). To capture, slowly and then at normal speed:
- A. In YouTube: swipe the playing video down to its mini player, let go halfway both ways, tap to reopen, swipe the
  mini player away, play/pause and close on it, scroll and change tabs while it plays, double tap/drag/resize if it can.
- B. PiP: swipe home from the upright player, from full screen, and from YouTube's own mini player; drag the window,
  pinch, double tap, hide it at the edge, tap for controls, enlarge, close; lock the phone while it plays.
Free YouTube has PiP for long, non-music videos, rolling out worldwide since 2026-04-29, so use an ordinary long video.
If this phone's free YouTube does not have it yet, measure part A there, and for part B use another app with PiP.

Write the result into "Measurements" below: positions and sizes in dp, the path, fades, timing, what happens on release,
and what every gesture does. Say which parts Android itself does (the PiP window) and which are YouTube's.

## Step 2: built and released 2026-12-12 (see "Step 2 as built"), the plan was:
- A video becomes YouTube's floating picture (size, place, dragging, pause and X: see Measurements A). Sound-only items
  keep today's bar with the artwork. Not asked for: YouTube's large card (double tap / pinch); ask before building it.
- Leaving the player page keeps the video playing in the mini player (this replaces the pause in `PlayerPage.close()`).
  Same for leaving Stiahnuté for another tab, and for leaving a Prehraj.to film or series page while it plays.
- The picture itself moves between the page and the mini player, both ways, with no cut, black frame or artwork flash.
  Handing the player to a different view is what flashes: prefer one video view that moves. Decide after a small
  trial on the phone; `SurfaceView` against `TextureView` matters for clipping, scaling and smoothness.
- How to minimise: see "Decided by the user".
- While on a TV (Cast): the bar stays as it is now.
- `VideoSwap`'s silent picture: show it floating too if it is cheap, otherwise the bar.
- Must still work: the Stiahnuté rule that opening it doesn't replace what is playing, opening the player from the
  bar and the notification, the full-screen round trip, cinema mode, scrolling speed with a video playing.

## Step 3: PiP over other apps (built 2026-12-12, see "Step 3 as built"), the plan was:
- Swiping home while a video plays makes it float, from the upright page, full screen and the mini player (match what
  YouTube does). Paused, sound-only or on a TV: no PiP.
- Android does the moving, resizing, edge hiding and the animation. Ours to do:
  - `supportsPictureInPicture` on both activities. `MainActivity` has no `configChanges` today, so entering PiP would
    rebuild it: add `screenSize|smallestScreenSize|screenLayout|orientation`.
  - Android 12+: `setAutoEnterEnabled`, kept true only while a video plays, and `setSeamlessResizeEnabled(true)`.
    Android 8-11: `onUserLeaveHint`.
  - `setSourceRectHint`: the exact rectangle of the picture on screen (without black bars), updated whenever it
    moves. A wrong one is what makes the picture jump. `setAspectRatio` from the video, within Android's limits.
  - In PiP draw only the picture: no bars, sheet, controls or dialogs. Lay it out before the first PiP frame.
  - Play/pause should come from the media session; check that, and whether it gives next/previous too.
- Pausing: in PiP the activity is paused but not stopped, so the ON_STOP pauses stay right. Closing the window must stop
  the video; enlarging must return to the same page and position. Check what YouTube does when the phone is locked.
- Watch for: tapping the app icon while `PlayerActivity` floats (two players on one controller), the orientation lock and
  turn listener in `PagePlayer`, the next episode starting in PiP, a new video opened from a notification.

## Decided by the user (2026-12-12, after step 1)
1. **Swipe down does both, by distance:** a short swipe gives cinema mode as today, pulling further makes the video small.
2. **The mini player floats like YouTube's** (the picture in the corner, draggable to any corner, as measured below).
   Sound-only items keep today's bar with the title.

To settle in step 2 with a trial on the phone, and show the user before finishing it:
- Where the switch is. Cinema mode rests with the picture's top at 924 px, full width, so the natural split is: up to there
  the picture moves as it does today, past it the picture shrinks towards the corner on YouTube's path. Our swipe can then
  not follow YouTube's finger table from the start; the part after the switch should still end on the measured corner.
- A fast flick down: cinema mode or small? YouTube's flick always makes it small.
- A swipe down that starts in cinema mode should make the video small.

## Step 2 as built (2026-12-12)
- `player/PlayerStage.kt`: one player above the tabs, one picture that only moves. Pages (`PagePlayer`) give it their sheet.
  `player/MiniPicture.kt`: the small picture, its gestures, the side tab and the large card.
- **TextureView**, not SurfaceView: it moves, scales and is clipped in the same frame as the rest. Trap: when a redraw got
  lost during a move the picture froze for good while the sound went on. `KeepDrawing` in `PortraitPlayer.kt` prevents it.
  Check for this by comparing frames over time, never by a single screenshot.
- Changed by the user during the step: **sound-only items float too**, with their thumbnail (the bar is left only for a TV);
  **locking the phone keeps a video's sound going**; **hiding at the side, double tap and pinch** (large card) are in.
- Loaded but never played: nothing floats when its page is left.
- The player page's X is a down arrow (it makes the video small); cinema mode keeps the X. Home still pauses a video (step 3).
- Stiahnuté is the plain list when its video was swiped small, or while something from elsewhere plays.
- A film or series page comes back, as it was, on a tap on its small video.
- The app stays upright while something floats.
- Large card: -10 s and +10 s on the left; TV, download and full screen on the right, the player page's own buttons. TVs are
  looked for while the card is open. The source has its own line, so the card is a little taller than YouTube's.
- While the downloads banner shows, what floats at the bottom rests above it (`MiniPicture.lift`).
- No mute on the card (the page has none to undo it with).
- Swipe down: past cinema mode's place 1:1 with the finger. Let go at 0.3 of the rest of the way or more: small. A flick
  from the page gives cinema mode, a flick from cinema mode small. The user is fine with the 0.3; the flick is for later.

Measured on ours (release build, 90 Hz): small 552 px wide, right edge 1056 (YouTube 551, 1056); top, width and right edge on
a straight line; tap to reopen and Back about 340 ms with a new frame every 11 ms. Late frames: 4 of 1057 while moving,
2 of 479 scrolling Home with a video floating.

Lock, checked with an online film floating: locked for 40 s, the position moved on 10 s every 10 s and it kept buffering.
After a lock of a few seconds the small picture was moving again.

Pinch: the user's two pinches from the YouTube recording, replayed on ours (`docs/measure/Inj.java`): the width differs by
7 px on average, 1 late frame of 212. Picture, panel and buttons are one touch layer: fingers on two layers would each drag.

Not tested: the bar while on a TV, an episode changing while small.
Not measured on YouTube: how hard a throw must be to hide at the side (ours: 2000 px/s), how far a throw carries (ours 0.2 s).

## Step 3 as built (2026-12-12)
- `player/PipActivity.kt`: the base of `MainActivity` and `PlayerActivity`. The screen says whether there is something to float
  and where its picture is (`float`); entering, the window's buttons and its moves are Android's. Previous, pause and next
  come from the media session by themselves.
- **The page isn't laid out again for the window.** `PipFrame` keeps everything at full screen size and only zooms in on the
  picture. Nothing is built again on the way back, and the list is where it was.
- Floats: a playing video, from the page, cinema mode, the small picture and full screen, and a sound-only download while its online
  picture shows. Doesn't: paused, sound only, on a TV, or a video whose picture hasn't come yet (that one pauses, as before).
- X pauses; opening the app shows the same page at the same place. X on a window from full screen closes full screen too.
- The app opened from its icon or the notification while full screen floats: the video moves back into the page.
- Traps:
  - Android ignores a picture rectangle smaller than the window, or a px off its proportions, and shows the app's icon in a box
    for 0.8 s instead (`logcat | grep SwipePipToHomeAnimator` says why). Our small picture is 552 px, the window 593: so it is
    told a little more than the picture, and the window closes in on it in 200 ms. YouTube's small player shows the box.
  - The page under full screen wakes for 0.1 s when full screen leaves it for the window. It paused the video and took its
    picture; now it keeps its hands off until it has the focus (`aside`).
  - Starting the app from adb without `MAIN`/`LAUNCHER` made the icon open a second copy; `MainActivity` is `singleTop` now.

Measured on ours (release build) against YouTube: Android's own log has the flight at 425-440 ms (YouTube 435-454) and enlarging
at 319-341 ms (YouTube 363-487). No black frame, jump or icon box in any frame from the page or the small picture,
nor in the frames looked at from full screen (one in 45 ms).

Tested on the phone: pause, play, next and previous in the window, enlarge, X and the icon after it, home while paused, the small
picture, full screen (home, enlarge, X, icon, notification), cinema mode, a link shared to the app while it floats, an upright
video from the page and from full screen.

Locked while it floats (from full screen), it plays on: 34 s to 49 s of the video over 16 s in the dark, and after unlocking the window is
still there, playing (the user checked). YouTube stops.

Hiding the window at the side works too, by Android itself (the user checked; not compared with YouTube).

Not tested: Android 8-11 (entered from `onUserLeaveHint` there), the window while casting starts.

## Measurements
YouTube 21.49 on the Pixel 6 (1080x2400, 2.875 px per dp, 90 Hz), recorded 2026-12-12. The recordings are on the phone:
`/sdcard/yt-a.mp4` (in the app, 142 s) and `/sdcard/yt-b.mp4` (PiP, 43 s). Finger positions came from `getevent`.
The scripts are in `docs/measure/`; run ours through the same ones. Sizes in px can be off by 1-3 px.

### A. The mini player inside YouTube
It is a small floating picture, **not a bar**: no title, no artwork.

**At rest**
| | px | dp |
|---|---|---|
| Picture | 551 x 310 | 192 x 108 (16:9) |
| Gap to the side of the screen | 24 | 8 |
| Gap above the bottom tabs | 95 | about 32 |
| Gap to the bottom of the screen when the tabs are hidden | 161 | 56 |
| Gap below the status bar, in a top corner | 23 | 8 |
| Rounded corners | about 20 | about 7-8 |
| Pause (top left) and X (top right): dark see-through circles | 104 | 36, 6 from the edges |
| Red progress line inside the bottom edge | 5-6 | 2 |

It also has a soft shadow. It starts in the bottom right corner.

**The path.** One number `p` drives everything: 0 = full player, 1 = mini. The picture's top, width and right edge all
move in a straight line with `p`: top 128 -> 1791 (1929 with the tabs hidden), width 1080 -> 551, right 1080 -> 1056.
It always stays 16:9 and hangs on the right side. The video keeps playing (and it works the same when paused).

**Fades, all tied to `p`, not to time**
| What | When |
|---|---|
| Controls over the picture, if they were showing | gone as soon as the picture starts to move |
| Page under the picture (title, comments) | fades 1 -> 0 over p 0 -> 0.19; moves down with the picture, 1:1 with its top |
| Plain dark layer, #1F1F1F | comes in as the page goes out; alone on screen at p = 0.19 |
| The list behind (already in its place, doesn't move) | fades 0 -> 1 over p 0.19 -> 0.75, straight line |
| Bottom tabs | rise from below the screen while `p` grows, in place at the end |
| Pause and X on the mini player | appear only after it has landed: the white signs at once (within about 150 ms), the dark circles over about 0.8 s |

**Under the finger.** `p` follows the finger's travel, slower at first, then faster:
| Finger travel, dp | 27 | 81 | 117 | 163 | 213 | 276 | 350 | 421 | 435 |
|---|---|---|---|---|---|---|---|---|---|
| p | 0.02 | 0.09 | 0.13 | 0.19 | 0.286 | 0.41 | 0.53 | 0.694 | 0.716 |

The values at 213, 421 and 435 dp were read with the finger still, so they are exact; the rest allow for about 40 ms of
screen delay (error up to about 0.01). The bend is at p = 0.19, where the page has gone.

**Letting go**
| Let go at p | Finger | Goes to | Takes |
|---|---|---|---|
| 0.286 | still | back to full | 146 ms |
| 0.715 | still | mini | 117 ms |
| 0.25 | fast down | mini | 255 ms |
| 0.44 | fast down | mini | 200 ms |
| 0.46 | fast down | mini | 173 ms |

- The motion slows down evenly to the end: what is left = (time left / total time) squared. No bounce.
- Not measured: the exact point where a still finger switches from "back" to "mini". It is between 0.29 and 0.71.

**Tap to reopen.** Starts about 340 ms after the finger lifts (it waits for a possible double tap), then takes
350-400 ms along the same path and fades. Best fit: FastOutSlowIn (0.4, 0, 0.2, 1) over 350 ms.

**Dragging the mini player**
- Follows the finger 1:1 in every direction, also partly off the screen.
- On release it flies to one of the **four corners**, with the throw counted in, and bounces slightly (3-5 % too far).
  Spring: damping ratio 0.71, stiffness about 75 (47-132 measured), starting at the finger's speed. Furthest point after
  about 350 ms, at rest after about 600 ms.
- Dragging up doesn't reopen the video; it only moves to a top corner.
- Thrown down past the bottom: it closes, sliding on and fading for about 200 ms. Seen only on the large card (below).
- Thrown off the left or right side: it hides there, leaving a narrow tab with an arrow. Tap the tab and it comes back.
- X closes it at once, within about 170 ms.

**Double tap or pinch out** turns it into a large card: 1034 px (360 dp) wide, 8 dp from the sides, with sound and
subtitles buttons on the picture and the progress bar, time left, title, channel and buttons below it. Pinch in shrinks it
back, and the size follows the fingers. Double tap on the large card wasn't tried.

The card, read from the recording (px): picture 1034 x 582, panel under it 460 high in #1F1F1F, contents 46 from the sides,
progress line 12 thick with the time left beside it. The bottom edge stays put while it grows. Spring: damping 0.75, stiffness
about 133 (3 % too far after 0.41 s).

Pinch, from the recording with the fingers' own positions: starts after about 25 px (the usual touch slop). The picture is as
many times wider as the fingers are further apart, and what is between them stays between them; it isn't held to its corner.
Past the smallest or largest size it goes about a quarter of the way. The panel keeps its height, blank, until they let go
(pinching out there is none yet). Then size, panel and place go home together on the card's spring, starting at once at about
7 times the rest of the way per second. Which size it goes to when let go halfway wasn't recorded (ours: the nearer).

Hidden at the side: the tab is 67 wide, as tall as the picture, #1F1F1F with a thin grey edge and a white arrow, level with
where the picture was let go. It slides out on the same spring as a throw to a corner.

**Scrolling and changing tabs.** The list scrolls normally behind it, it stays still and keeps playing. When scrolling
hides the bottom tabs it moves down with them. Shorts and the + page hide it; it is back on return, paused.

### B. PiP over other apps
Free YouTube on this phone has PiP. Recorded: swiping home from YouTube's **mini player**, then the window itself.

**What Android does** (nothing for us to build): moving, the corner snap, pinch and turning with two fingers, hiding at the
side, closing on the round X that comes up at the bottom, the dark layer with settings / X / enlarge, and the window sizes:
first 596 x 336 px, smallest 556 x 312, largest 992 x 558.

**What comes from the app**
- Previous, pause and next at the bottom of the window (previous was grey). They should come from the media session.
- Nothing else is drawn in the window, only the video.
- Going home from its mini player, YouTube does **not** do it nicely: the whole app page shrinks, then a dark box with the
  YouTube icon sits there for about 0.8 s, then the video fades in over about 0.35 s. This is what Android shows when the app
  gives no picture rectangle (`setSourceRectHint`). Ours should give it and move the picture straight into the window.

**Recorded at the start of step 3** (2026-12-12, `/sdcard/yt-c.mp4` on the phone, 171 s; YouTube's playback state was logged too)
| Case | What YouTube does |
|---|---|
| Home from the upright page | The page shrinks under the finger. After letting go everything but the picture is cropped away while it travels to the top right corner: in place about 0.35 s after the finger lifts. No icon box, no black frame, the video keeps moving. The subtitles go |
| Pause and play in the window | Work; the window stays, with the same three buttons |
| Enlarge | The buttons fade for about 0.3 s, then the window grows into the same upright page in about 0.25 s, still playing |
| X on the window | Fades out where it is, within about 0.5 s; playback stops |
| Opening from the icon after X | The same page at the same place (16:40), paused, with the controls showing |
| Home while paused (page or mini player) | Nothing floats: the ordinary way home, into the app's icon. Reopening shows it as it was, paused |
| Home from full screen | The first swipe only brings up the bars. The picture turns upright while it shrinks and is in place about 0.3 s after the finger lifts |
| Enlarge a window that came from full screen | Full screen again, turning on the way, about 0.35 s (once it came back upright first and then turned) |
| Home from the mini player | The box with the icon again, for about 0.8 s |
| Locking while it floats | Playback stops within about 0.6 s. After unlocking the window is still there, paused. Ours keeps the sound going (the user's decision in step 2) |

The full screen rows are from a second recording, `/sdcard/yt-d.mp4` (52 s).

**Still to record:** hiding the window at the side (the user: later; Android does that part).

## Prompts, one per new session
`pip-1-measure.md`, `pip-2-mini-player.md`, `pip-3-floating.md` in this folder.
