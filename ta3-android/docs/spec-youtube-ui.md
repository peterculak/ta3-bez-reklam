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
- The bar gets lower, its icons don't slide with it: their centre goes half as far as the bar's top line, full size for
  the first 9 dp of the way, then evenly smaller, nothing left at 31 dp of the 48. The same backwards. (The profile
  picture is cut off instead; we have none.) After a player closes the bar slides up whole, icons at full size.
- They moved at 2000 px/s and not at 1500 (ours: 600 dp/s = 1725 px/s). A slow drag moves them neither way, however long.
- The list runs on to the strip while they are away.
- Not measured: a flick with the small player open. Ours takes the small player down with the tabs.

## Touch
Ground fades in within 100 ms to about 19 % white, drains over 400 ms, with a 1 dp lighter edge for 400-450 ms.

## Player
- Sheet with 12 dp top corners, the video's colour glowing at its top. Title on one line fading out at the right.
- Controls: in 190 ms, out 160 ms; time pill bottom left, red bar on the picture's lower edge. In the middle play / pause, on a 56 dp
  disc of 30 % black; with more videos to go to also previous and next, on 40 dp discs 88 dp to its sides, at 40 % where there is none. The picture darkens from the top: 62 % black there, nothing from 78 % of its height on.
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

## Shorts player
Recorded 2026-12-18 (two clips, 60-90 frames a second). Ours: `player/Shorts.kt`.

- **Place:** from under the status bar (black) down to the bottom tabs, which stay. An upright video (9:16) fills that height and
  loses a little at the sides; a square one lies whole in the middle, on black.
- **Opening:** not out of the tile. The page stands at 40 % in the middle of the screen at once and grows to full in 300 ms,
  cubic-bezier(0.4, 0, 0.2, 1); the list darkens behind it as it grows. The same from any tile.
- **Back:** it shrinks towards 40 % in the middle in about 370 ms, slowly first (way = t squared), and fades meanwhile.
  The list is at the same place.
- **Swipe:** the page goes with the finger, title and buttons with it, the top bar stays. 3.5 dp of black between two pages.
  Let go, it settles along 1-(1-t)^2, in 0.31 ms per dp of the way left (187 ms for 1740 px, 122 ms for 1113 px).
  350 px (17 % of the page) at 390 px/s was enough for the next one, both ways. The next one's first frame is there as it comes in.
  Not measured: a release without any speed (ours: the nearer page).
- **Repeats** at the end, at once.
- **Sideways** (seen on screenshots, not measured): a swipe to the left opens the channel's page, and Back from there leads to the same
  Short; to the right does nothing. Ours has only the Kanál button, and Back from the channel leads to the feed.
- **Tap:** pauses. A 73 dp dark disc with the pause sign springs up in the middle in 100 ms (a little too large first, 84 dp), stays
  till 0.85 s and goes in 130 ms, shrinking. The line turns red with a 11 dp dot while paused.
- **Line:** on the page's lower edge, white on grey. Dragged: red, 20 dp dot under the finger wherever it was put down, everything else
  on the picture is gone; the video jumps when let go; the red one goes about 0.4 s later.
- **On the picture:** back 28 dp from the left and 24 dp under the status bar. Buttons in a column 32 dp from the right, 60 dp apart,
  the word 29 dp under its icon. Channel (31 dp picture) 65 dp and title (one line) 28 dp above the lower edge.

Ours differs: the buttons are Stiahnuť, Zdieľať and Kanál; the tile's picture stands in until the video is there (YouTube's is black);
after the last Short of a block come those of the next block in the feed, which is read on in time (the user's choice);
Shorts are not remembered and never in "Pokračovať" (the user's wish).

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

## The line on a feed card (measured 2026-12-20)

- The card whose turn it is has a red dot on its line at all times, 12.5 dp across, its centre on the picture's lower edge; at the
  start it stands fully inside the screen. The length badge counts down what is left. Cards that wait their turn have no dot.
- A drag that began 25 px or more from the line didn't move it. Ours takes a finger from 28 dp above to 12 dp below.

Ours: `CardLine` (Feed.kt) and `seekCard` (CardPreview.kt), the same on every page with picture cards. A card that waits for a tap has the dot too.

## The page under a video (recorded 2026-12-20, YouTube 21.50.522)

**Light of the picture.** Not one colour: the picture itself, far out of focus. Over it (and behind the clock) shine the colours of its
upper edge, at 34 % of their brightness; under it those of its lower edge, at 26 %. Full for the first 70 dp, then fading, gone at
278 dp. On the page's sheet it is stronger, colours more than greys, and shorter (gone at 122 dp). It stood still for 10 s while the video played, and was
another one later. It stays behind the clock while the picture is pulled down, goes in cinema mode, and comes back in about 250 ms
once the picture is back. Ours: `Backlight.kt`, a frame of the video every 10 s.

**The sheet** is black with that light on its top, which stays while the title and buttons scroll over it. The list is black too while the title
is in view; all of it turns `#0F0F0F` in the one frame in which the chips start to come, and black again as they start to go. The strip of the gesture line is black and nothing shows under it.

**The list**: pictures from edge to edge, no panel. 36 dp channel circle 12 dp from the left, the title (2 lines) beside it, a grey line
"channel  when", ⋯ at the right.

**Chips**: none at first. Once the first card is within 57 dp of the picture a row of them comes in under it, and goes at the same place on
the way back: 50 dp high on `#0F0F0F` with a line under it, rising by its own height while it fades in, 100 ms, the same backwards. Chips
32 dp high, 8 dp corners, 8 dp apart, 12 dp from the left; the chosen one white. A tap puts the first card of the new list right under the row.

**About the video**: a tap on the title or the line under it. A panel (`#0F0F0F`, 12 dp corners, 40 dp grip, X) comes up over the sheet
in about 225 ms, slowing down, while the page goes black. Closed: down in 150 ms, the page fades back in over 300 ms.

**A card to the pixel** (font scale 1.5, 2.875 px/dp, from the picture's lower edge; the same video in both apps). Under a video: logo
35–138 px, title (16 sp) on baselines 94 and 168, grey text (12 sp) on 246 and 312, ⋯ centred 69 px down and 104 px from the right, next
picture at 421. On Home: title (18 sp) on 96 and 173, logo 232–335, grey text (13.5 sp) on 266 and 341, ⋯ (a 20 dp icon) 104 px from
the right, the card ends at 399. Ours has the download button left of ⋯, on the same line
(under the ⋯ the user didn't like it), so titles under a video are 40 dp narrower.

**Icons**: about 20 dp in a 24 dp square, lines 1.8 dp with round ends and corners (`YtIcons.kt`). The buttons under the title are 41 dp
from one to the next, up to the right edge. A card's ⋯ is level with the first line of its title, its middle 36 dp from the edge.

**Channel pictures** fill their circle: ours are put on their own ground to do so; followed YouTube channels have their real picture and name.

**No way to the top**: no button, and a tap on the chosen chip does nothing.

**Another video tapped**: its picture is in the player and its title under it at once, the list back at the top.

Ours differs: no comments; the chips are Všetko, the show (or Stiahnuté) and the channel; a card has the download button; the panel has the
date, time, length and size, as our sources give no description.
