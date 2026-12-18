# The app's look and movement, measured on YouTube

Measured frame by frame on YouTube 21.50.522, 2026-12-18, Pixel 6 (1080×2400, 2.875 px to the dp, font scale 1.5).
Grey text `#AAAAAA` and red `#FF0033` are approximations, not sampled.

## Colours
Page and bars `#0F0F0F`, divider `#2B2B2B`, card panel `#212121` going over into a little of the picture's colour at its foot,
glass `#272727`, menu `#282828`, light `#F1F1F1`. Chosen pill: `#272727` with a red glow at its left end (`#3A2328`).

## Home
- Header: status bar + 48 dp (name, icons) + 48 dp (pills, 36 dp capsules). It goes up with the list and comes back on the way down.
- Card: 16:9 picture from edge to edge, panel with 12 dp bottom corners, 36 dp logo, 20 dp gap. Length badge 8 dp from the corner.

## Bottom tabs
- 48 dp of icons above the gesture line's strip; no names.
- A quick flick up the list slides them down behind the strip, which stays; a quick flick back brings them up. 225 ms,
  cubic-bezier(0.4, 0, 0.2, 1), both ways, starting as the finger lets go.
- They moved at 2000 px/s and not at 1500 (ours: 600 dp/s = 1725 px/s). A slow drag moves them neither way, however long.
- The list runs on to the strip while they are away.
- Not measured: a flick with the small player open. Ours takes the small player down with the tabs.

## Touch
Ground fades in within 100 ms to about 19 % white, drains over 400 ms, with a 1 dp lighter edge for 400-450 ms.

## Player
- Sheet with 12 dp top corners, the video's colour glowing at its top. Title on one line fading out at the right.
- Controls: in 190 ms, out 160 ms; time pill bottom left, red bar on the picture's lower edge.
- Cinema mode only by a swipe down on the text; a swipe on the picture takes it to the corner. The sheet falls faster than
  the picture and fades; the glow over and under the picture comes after.

## The preview that rises into the large card

Recorded 2026-12-18 on the phone (Home, sound off).

- **What starts it:** nothing but time. A preview left alone rises by itself after 11 s of playing (one recording: time left
  21:34 -> 21:23; again 11 s in a second one). Scrolling doesn't: a preview scrolled away earlier just ends.
- **The way:** the picture goes straight up from its card to 8 dp under the status bar in 350-400 ms, getting as narrow as the
  large card (1080 -> 1034 px); the panel comes out under it on the way. The sound stays off.
- **The list:** the card leaves it at once and the next one moves up into its place.
- **Then:** the list scrolls under it, slowly or with a flick, and it stays. Dragged down by hand it goes to the bottom.
  X closes it.

Ours: `LiftsAfterAWhile` (CardPreview.kt) and `MiniPicture.lift`, on Home only. It isn't remembered as watched, and is paused
when the app is left, until its sound is turned on or its page is opened. Its card is back in the list once it no longer plays.
Not measured: whether YouTube puts the card back.

**Tapped** (recorded 2026-12-18): the buttons and the panel are gone at once, so the list shows under the picture, which grows
to the page's full width in about 0.3 s while the page fades in over the list; the sound was not checked (ours comes on). Back: the picture goes to the small player at
the bottom right, not to the large card, and about 450 ms after it sets off Home's header slides in within about 170 ms.

**With a window over other apps (PiP)**
- Another app's window: the card rises and plays silently all the same. Ours too.
- YouTube's own: never together with the card. Opened from its icon, YouTube turns its window into the video's whole page, also
  when the video was in the small player before. Ours: `PipActivity.onEnlarged`.

## Pull to refresh
Recorded 2026-12-18. Android's SwipeRefreshLayout with its own distances (`RefreshDisc.kt`, test `refreshDiscGoesAsOnYouTube`).
- Disc 40 dp `#0D0D0D`, arc `#F1F1F1` 2.5 dp thick on an 8.7 dp radius, arrow 10x5 dp. It comes from under the header: its centre
  starts 25 dp above the header's lower edge.
- Let go after 64 dp of the finger's way it refreshes, and rests 107 dp from its start; it never goes further than twice that.
- Settling and going back 200 ms, the arc from 30 % to full in 300 ms once far enough, shrinking away 150 ms.

## The current tab pressed again
Runs to the top in 300 ms from however far, even, slower only in the last 55 ms. YouTube refreshes when already there; ours
doesn't (the user's wish). Ours: Domov, Stiahnuté, and Kanály on the YouTube feed, where a press at the top leads back to the channels.

## Shorts in the feed
Two by two from edge to edge, 2:3 each, 3 dp between, 12 dp outer corners, title of two lines on the picture, no heading. They are
where YouTube's answer has them (two blocks in its first page that day).

## Still to build

Measured on the same phone (2026-12-18), not built yet.

**Channel page** (for our channels; show pages follow it)
- Top bar 48 dp: back, search, ⋮. The channel's name fades into it as the page scrolls.
- Banner 344 x 95 dp, rounded 8-12 dp; round logo 72 dp; the name large, bold and condensed; @handle; counts; a grey
  description ending in "…more"; a full-width subscribe pill 40 dp high.
- Text tabs, grey and white when chosen, with a 2 dp line under the chosen one. On Videos, chips 32 dp high with 8 dp corners.
- Rows: picture 160-176 dp wide with about 12 dp corners, length badge and red progress line; title up to 3 lines, a grey line, ⋯.
- The page slides in from the right in about 190 ms, ease-in-out. So does search.

**Search**: back arrow and a round field; suggestions are rows of two lines with a 64 x 36 dp picture and ↖. (The field is built.)

**⋯ menu**: 342 dp wide popup, rows 48 dp, icon 24 dp, text 52 dp from the left. (Built: `GlassMenu`.)

**Stiahnuté**: nothing measured; YouTube's own Downloads or a channel's rows are the model.
