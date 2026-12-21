# YouTube parity: tracker

Goal (user, 2026-12-21): filters, feeds, Shorts, video page and motion the same as the YouTube app; differences found by the
gap checker (`.claude/skills/yt-gap`), not reported by the user. Branch `feat/yt-parity`.

How it runs: Opus decides what to build and how. Opus does the measuring and research for an issue and writes its spec in
full (what, where in the code, the numbers, the check that says done); only then does **one subagent at a time** implement
it, with the model Opus picks. Subagents make no decisions: anything the spec doesn't settle, they stop and report back.
What Opus isn't sure about goes to the user. Opus checks each result (gap checker + phone screenshots) before the next one
starts. Status: `research` (Opus still measuring), `ready` (spec complete), `doing`, `check`, `done`, `decide` (the user).

Rules for every issue: measure YouTube before building, never guess (docs/spec-youtube-ui.md has earlier numbers); reuse our
existing code; test on the phone (release build, `./gradlew clean` first, never uninstall); screenshots of every state
touched; `/flicker-check` after UI changes; run the issue's gap flow before and after; commit on `feat/yt-parity`, never push.

| # | Issue | Model | Status |
|---|-------|-------|--------|
| 1 | Open YouTube links in our app | Opus | done |
| 2 | Gap checker: same video, Shorts, You, Save, explore | Sonnet | done |
| 3a | Filters Domov · Odbery · Hudba · Naživo · Podcasty | Sonnet | done |
| 3b | Filter Viac and its list (Príspevky, Filmy, Rebríčky, …) | Opus | research |
| 4 | Feeds the same as YouTube's app | Opus | research |
| 5 | Shorts tiles play in the feed, by position | Sonnet | done |
| 6 | Odoberať on a YouTube video's page (real subscribe) | Opus | research |
| 7 | Auto-download setup from the video page | Sonnet | research |
| 8 | New-video dots on Odbery's channel pictures | Haiku | research |
| 9 | Opening a video: motion | Opus | research |
| 10 | YouTube page header and text colours | Haiku | research |
| 11 | "Iba zvuk" turns on by itself after a few seconds | Sonnet | research |
| 12 | Notifications and a Shorts tab (user wants both; no Messages, no Comments) | Opus | research |
| 15 | Save to playlists and create playlists (real, through the sign-in) | Opus | research |
| 16 | The glow under the video behaves like YouTube's | Opus | research |
| 17 | Shorts never run out: YouTube's endless sequence after the tapped Short | Sonnet | done |
| 14 | A video opened by link: its page is bare | Opus | research |
| 14a | Channel pictures instead of letters; channel name once (video page + list under it) | Sonnet | done |

## 1. Open YouTube links in our app
YouTube's app opens youtube.com / youtu.be links; ours only offered to download a shared link. Now: a VIEW link (watch, youtu.be,
shorts, live, embed) plays on the video page (`MainActivity.handleIntent`, `youTubeVideoId`, test `YouTubeLinkTest`). Never
default for links (no autoVerify). Also lets the gap checker open the same video in both apps.
Done when: `adb shell am start -a android.intent.action.VIEW -d <link> com.ta3.downloader` plays it on the page, phone-checked.
Done 2026-12-21: https://youtu.be/LXb3EKWsInQ plays on the page (release build, phone). What the page lacks is issue 14.

## 2. Gap checker: same video, Shorts, You, Save, explore
All in `.claude/skills/yt-gap/` (gap.py, glow.py, flows.txt, SKILL.md). Phone: `ANDROID_SERIAL=1C211FDF6000D9`. Python:
`~/.cache/ta3-flicker/venv/bin/python`. Never tap anything that changes the user's YouTube account (list under "explore").

a. **Step `link URL`** in gap.py: `am start -a android.intent.action.VIEW -d URL <package of the side>`, then wait 4 s.
   The test video is `https://www.youtube.com/watch?v=LXb3EKWsInQ` (Costa Rica 4K, moving and colourful; plays in ours, checked).
b. **Flows `open`, `watch`, `glow`** use it instead of the first Odbery video:
   - `watch yt | start; link <video>; skipads; wait 3; snap watch; swipe up; wait 1.5; snap watch2`, ours the same without `skipads`.
   - `open`: the motion of a video opening from a list stays on the Odbery tap as now (rename nothing).
   - `glow yt | start; link <video>; skipads; wait 4; rec glow; endrec 20`, ours the same without `skipads`.
c. **Shorts flow `shorts`** (both sides; ours: Kanály `xy 324 2262`, `tap 'YouTube'`, wait 4). New step `toshorts`: swipe up
   700 px (`input swipe 540 1700 540 1000 400`) up to 12 times until a Shorts block is fully on screen, found in the screenshot:
   a dark vertical gap 4–16 px wide centred within x 530–550, at least 600 px tall, whose top is below y 300 and bottom above
   y 2150, with picture on both sides (mean absolute difference of neighbouring pixels > 8 in the 200 px left and right of it).
   Not found → the step fails (`Off`). Then `rec shorts; endrec 10`. New analysis in a new file `shorts.py`, used by
   `compare` for recordings named `shorts*`: the block's place from the first frame (same rule, at 540x1200 halve the
   numbers), the four tiles (two columns, rows split at the block's middle), and for each tile whether it moves (mean
   absolute difference between frames 1 s apart > 1.5 at 108x240, more than half the seconds). Findings kind `shorts`:
   which tiles move in YouTube and in ours, when they differ. Any of the four can be the one playing, depending on where the
   block is on the screen (user, 2026-12-21; at one position only the top-left played). So the flow records at five
   positions: after `toshorts`, `rec shorts1; endrec 8`, then four times `input swipe 540 1500 540 1200 600; wait 1; rec
   shortsN; endrec 8` (N = 2…5). Each recording is compared separately (tile places from its own first frame), and the
   report adds a table: per position, the block's top y and which tiles moved, YouTube against ours.
d. **Flow `you`**: `you yt | start; tap 'You' bottom; wait 3; snap you; swipe up; wait 1.5; snap you2`;
   `you ours | start; xy 972 2262; wait 2; snap you; swipe up; wait 1.5; snap you2`.
e. **Flow `save`**: `save yt | start; link <video>; skipads; wait 3; tap 'Save' middle; wait 2; snap save`. If 'Save' isn't on
   the screen, the step `tap` already fails: then add before it `swipe left <y of the Share button> ` (find the y in the
   screenshot of the watch snap) and try once more. `save ours | start; link <video>; wait 3; tap 'Uložiť' middle; wait 2; snap save`
   (ours has no Uložiť: this flow is meant to report it as missing).
f. **Explore mode**: `gap.py run --explore [flow ...]`. After every `snap NAME` of a YouTube side (not ours), for each labelled
   clickable node of `read_screen()` (`clickable` true, text non-empty, not inside an advert, in zone middle or top), one at a
   time: tap its centre, wait 1.5 s, screenshot + OCR into `NAME~<n>.yt.png/.json` (n = 1, 2, …), record its label, then
   `back`, wait 1.2 s. Before the next one, compare a fresh screenshot with the snap (mean absolute difference at 108x240 < 12);
   if it differs, run the flow's steps again from `start` up to this snap and go on with the next label. At most 25 labels per
   snap. Never tap a label matching (case-insensitive):
   `subscribe|unsubscribe|like|dislike|create|install|visit|buy|join|report|sign out|delete|remove|not interested|don't recommend|clear|pause history|turn off|upload|go live|post|save|add to|new playlist|download`
   Report: kind `explore`, id `explore:NAME:<label>`, text "YouTube's <label> on <NAME> opens: <first three OCR lines of what
   opened>", unless the label is in words.tsv as `-` or a flow of flows.txt has `tap '<label>'`. In report.html a section
   "Explored" with each one's picture. Exploring is off without `--explore`.
c2. **Shorts rules, decided by Opus after the subagent stopped (2026-12-21).** At the user's font the 2x2 block is 1733 px
   tall (rows 862 px, 9 px between; measured: rows 1050–1912 and 1015–1878 at 1080x2400), so it is rarely whole on screen.
   - Find the block by its **row gap**: 4–14 consecutive rows where the means of x 100–440 and of x 640–980 are both < 25 (grey),
     inside a run of the vertical gap (x 530–550, as before) at least 400 px long. `g` = the row gap's first row.
   - Tiles: top two y [g − 862, g], bottom two [g + 9, g + 871]; columns split at the vertical gap. Only the part between
     y 230 and 2190 counts; a tile with less than 25 % of itself there is `off` in the table. Halve every number for 540x1200.
   - `toshorts`: swipe up 700 px (600 ms) until a row gap is found with g within 300–2150 (at most 12 swipes, else `Off`), then
     drag so that g lands at 1512: `input swipe 540 1700 540 (1700 − (g − 1512)) 1000` (a negative way is a drag down), find it
     again; accept g within 1412–1612, else correct once more, else `Off`.
   - Five positions: shorts1 at g ≈ 1512, then four drags of 300 px up (`drag 540 1500 540 1200 1000`), so g ≈ 1212, 912, 612,
     312. The table gives each position's g as found in its first frame, and per tile moved / still / off, YouTube vs ours.
   - The blocklist addition `turn on|autoplay` is kept.
h2. **Placeholders, concrete rule**: round pictures are found in the screenshot, not the screen dump: on a grid every 8 px, for
   radii 12–28 dp in 2 dp steps, a circle when ≥ 90 % of 32 points at radius r + 2 dp are within ΔE 4 of the page's most
   common colour and ≥ 90 % of 32 points at r − 2 dp are not; keep the biggest per place, drop overlaps. Its colours: quantise
   the disc inside r − 2 dp to 4 bits a channel; fewer than 6 distinct colours = a stand-in. Finding when YouTube has a circle
   with ≥ 6 colours within 40 dp of the same centre and ours a stand-in.
h. **Icons** (user, 2026-12-21: "icons need to be same"), in `compare_snap`: for each YouTube node of `read_screen()` whose
   box is at most 72 dp on both sides and whose label is in words.tsv with an entry for ours, take ours's node with that word
   in the same zone. Crop both boxes, grey, threshold at the middle between the box's darkest and lightest 10 %, resize to
   32x32, and compare the shapes as intersection over union of the light pixels (also try ours inverted; keep the better).
   Below 0.6 → kind `icon`, id `icon:NAME:<label>`, with both crops side by side in report.html.
   **Placeholders**: for each round picture in ours (a node or OCR-free square region whose box is 24–56 dp and whose corners
   are the page's colour) count distinct colours after quantising to 4 bits a channel: fewer than 6 means a letter or plain
   circle. Kind `placeholder`, id `placeholder:NAME:<x>,<y>`: "ours shows a stand-in where YouTube shows a picture" when
   YouTube's screen has a round picture within 40 dp of the same place with 6 or more colours.
i. **SKILL.md**: describe `link`, `toshorts`, `--explore`, the new flows and kinds (`shorts`, `explore`, `icon`,
   `placeholder`), in the file's existing style.

Done when (Opus checks): `gap.py run` of all flows gives no "steps went astray"; `glow.json` has YouTube's `video_rows` from
the Costa Rica video and `glow` read (true or false) without errors; the `shorts` finding or its absence matches the
recording when looked at; `--explore` on `home` lists at least the chips' screens and the header's Search/Notifications. Show
Opus the report.txt of a full run with `--explore`. Commit on feat/yt-parity, don't push.
Stop and report back instead of choosing when anything here doesn't hold on the phone (a label not there, a rule that finds
nothing, a number that doesn't fit).

## 3. Filter chips as YouTube's
YouTube (English UI): Home · Subs · Music · Live · Podcasts · More; More opens a list: Posts, Playables, Films, Charts, Gaming,
Memberships (then YouTube Premium/Studio/Music/Kids/Labs: not needed). Ours: Odporúčané · Odbery (`ui/YouTubeHome.kt`, `YtFeed`).
Find each destination's browse id the way youtube.com reads it (`YouTubeLists.ask`), read their lists with the existing parsers;
labels in Slovak as YouTube's Slovak UI words them (measure: switch only YouTube's app language with
`cmd locale set-app-locales com.google.android.youtube --locales sk`, then back to the system's). Chip size, glass and motion
as the existing `Pill`. Done when: flows `music`, `live`, `podcasts`, `more` pass in the gap checker.
Research 2026-12-21 (Opus): signed out, youtube.com answers `FElive_destination` (= channel UC4R8DWoMoI7CAwX8_LjQHig),
`FEgaming_destination`, `FEstorefront` (films) and the Music channel UC-9-kyTW8ZkZNDHQJ6FgpwQ; `FEmusic_destination`,
`FEpodcasts_destination`, `FEcharts`, `FEtrending`, `FEposts_destination`, `FEplayables` are refused (400). But YouTube's app
shows personal pages under the chips (Music: the user's Mixes; Live: a row of live channels, then streams; Podcasts:
"Continue watching" of podcasts), so they are most likely the chips of the signed-in Home (`feedFilterChipBarRenderer` in
the `header` that `YouTubeLists.walk` leaves out). Next: log the chips' titles (never cookies) from the signed-in Home in a
release build, compare with the app's, then each chip's first page with the app's page (gap checker `feed`).

## 3a. Filters Domov · Odbery · Hudba · Naživo · Podcasty
Measured 2026-12-21 (Opus, release build with a log): the signed-in Home answer (`FEwhat_to_watch`) carries YouTube's
filters as `chipCloudChipRenderer`s: 'All' (chosen, no endpoint) and, each with a `continuationCommand` token: Podcasts, News,
Music, Mixes, Gaming, topics (AI, …), Live, Recently uploaded, Watched, New to you. YouTube's app shows Home · Subs · Music ·
Live · Podcasts · More; its Music/Live/Podcasts pages are personal (Mixes, live channels, Continue watching), i.e. these
chips. Labels (Opus decided; YouTube's app follows the Google account's language, so its Slovak words couldn't be read):
Domov (was Odporúčané), Odbery, Hudba, Naživo, Podcasty.

Build exactly this:
1. `YtFeed` (YouTubeLists.kt): `enum class YtFeed(val label: String, internal val browseId: String, internal val chip: String? = null)`
   with HOME("Domov", "FEwhat_to_watch"), SUBSCRIPTIONS("Odbery", "FEsubscriptions"), MUSIC("Hudba", "FEwhat_to_watch",
   "Music"), LIVE("Naživo", "FEwhat_to_watch", "Live"), PODCASTS("Podcasty", "FEwhat_to_watch", "Podcasts"), in this order.
2. `chipsIn(answer): Map<String, String>`: label (the chip's `text` words) → its `continuationCommand.token`, only chips that
   have one. (Opus's temporary research code was removed again.)
3. `YouTubeLists` keeps the tokens of the last Home answer (`@Volatile private var chips: Map<String, String>`), set in
   every read of HOME's first page. `feed(feed)` for a chip feed: token = `chips[feed.chip]`, reading HOME's first page first
   when there is none; no token after that → `FoundPage(emptyList(), null)`. Its first page:
   `page(ask("browse", mapOf("continuation" to token), own = true), own = true, channel = null)` (the parsers already walk
   continuation answers; check with a test). Its next pages through `page`'s own `more` as now.
   **Check before building on it (stop and report if not so):** the chip answer's videos parse with `videosIn` and its next
   page with `continuationIn`. Log, without cookies, how many videos the first page had.
4. A pull to refresh of a chip feed (`loadYtFeed(feed, again = true)`): read HOME's first page again (fresh tokens), then the
   chip's first page. HOME's own refresh stays as it is (`newRecommendations`).
5. `ui/YouTubeHome.kt`: `YtView` gets an entry per `YtFeed` in the same order; the pills are those whose feed is HOME,
   SUBSCRIPTIONS, or a chip feed whose chip was in the last Home answer (hide the others). Everything else of the page
   (pull to refresh, run to top, header lift, Shorts with `view.feed`, FollowedRow only on Odbery) works for every pill
   the same way. Pills scroll sideways when they don't fit, as `Pill`s in GlassHeader's row already do.
6. Gap checker words.tsv: `Home` → `Domov|Odporúčané` stays; flows.txt `music`, `live`, `podcasts` already tap
   'Hudba'/'Naživo'/'Podcasty' in the top part.
7. Tests: `chipsIn` on a trimmed sample of a real answer, and `videosIn`/`continuationIn` on a chip's first page. Samples (saved by Opus
   from a real signed-in answer, anonymised: titles "Text n", ids made up, tokens TOKEN_n, unknown strings "x"):
   `app/src/test/resources/youtube/home_chips.json` (the chip bar: All + 12 chips, Podcasts TOKEN_1, Music TOKEN_3, Live TOKEN_9; All has none) and
   `chip_page.json` (Music's first page: 3 videos and the next-page continuation).
Done when (Opus checks): unit tests green; clean release on the phone; each pill opens its list, pulls to refresh, runs to
top on a second tap, opens a video and a Short; gap checker `music`, `live`, `podcasts` give no missing flow, and their
`feed` findings are read; `/flicker-check` `tabs` and `shorts` pass; screenshots of each pill. Commit on feat/yt-parity.

3a done 2026-12-21 (9c4eec4, Sonnet; Opus checked screenshots): Hudba 36 videos, Naživo 6, Podcasty 19 on the first page;
refresh and second tap work; a Podcasty video plays. Accepted beyond the spec: the page reads Home when opened on another pill
(else no filter pills). Flicker tabs + shorts PASS (scenario now waits for 'Domov'). Gap run 20261221-160453: Viac missing (3b),
'Podcasts' reported missing while that pill is off-screen (checker should scroll the pill row — todo), live/podcasts list
different videos (issue 4).

## 14a. Channel pictures, never a letter
User 2026-12-21: "I'm seeing T instead of logo when I tapped something to play" — screenshot docs/yt-parity/14a-letter-T.png
(a Televízia ta3 video from YouTube: "T" circle by the channel, "8" circle by the first video under it, and the line under
the title says "Televízia ta3  Televízia ta3  pred 2 hodinami").
Cause (Opus read the code): `ChannelCircle` (ui/Feed.kt) draws the first letter when `logo` is null. `WatchFacts.logo`
(player/WatchPage.kt) knows pictures only of channels the user follows; `foundItemFor` (player/Playback.kt) drops the
FoundVideo's channel; `rememberWatchLists` (player/WatchSheet.kt) gives found videos `null` as logo. The lists already
carry it: `FoundVideo.from` (YtChannelRef id + avatar) and `FoundVideo.avatar`.
The double name: `WatchFacts.name` is the channel, and `line` starts with `EXTRA_ABOUT` whose first line is the channel again.

Build exactly this:
1. Playback.kt: `const val EXTRA_AVATAR = "avatar"`, `EXTRA_CHANNEL_ID = "channelId"`. `foundItemFor` puts
   `v.from?.avatar ?: v.avatar` (when not null) and `v.from?.id` (when not null).
2. WatchFacts.logo, after `channel?.logo`, before the followed-channel ChannelPicture keep order as is, then add at the
   end in this order: extras avatar → `Avatar(YouTubeLists.larger(it))`; extras channel id →
   `ChannelPicture("https://www.youtube.com/channel/<id>")` (looked up once and remembered by MusicLibrary.channelAvatar);
   `YouTubeScraper.uploaderOf(address)` → its avatar as Avatar, else its id as ChannelPicture. Only then the fixed logo.
   (A Short page and the video page both use WatchFacts; check Shorts still shows its avatar.)
3. WatchFacts.line: when EXTRA_ABOUT's first line equals `name` (trimmed, case ignored), leave that line out.
4. WatchSheet.rememberWatchLists, found videos: logo = `(v.from?.avatar ?: v.avatar)?.let { Avatar(YouTubeLists.larger(it)) }
   ?: v.from?.id?.let { ChannelPicture("https://www.youtube.com/channel/$it") }`.
5. ChannelCircle keeps its letter only while a ChannelPicture is being looked up (as now); no other change there.
6. Tests: a unit test that `foundItemFor` keeps avatar and channel id (or of the pure function you extract for it — say which),
   and one for the line without the repeated name.
Done when (Opus checks): tests green; clean release on the phone; open a video of a channel the user does NOT follow from
Domov and one from Hudba: screenshot shows a picture by the channel and by every video of the list under it (scroll it 3
screens), the name once; a Short still shows its avatar; gap checker `watch` gives no `placeholder` finding;
`/flicker-check` scenario that opens a video passes (pick from its list: `open` or `tabs`, say which). Commit on feat/yt-parity.

14a done 2026-12-21 (9a3af74 Sonnet + Opus follow-up): pictures on the video page and every item of its list (Domov, Hudba,
link, Short checked). Opus: the header picks up the look-up's picture when it lands (a video from our own Domov had "J" for
~1 s), and ChannelCircle never draws a letter: an empty grey circle while loading, as YouTube. Open: Einyel33 showed a purple
"E" — possibly YouTube's own default avatar (a real picture), check against YouTube when seen again.

## 5. Shorts tiles play by position (spec)
Measured 2026-12-21 on YouTube (Opus; .claude/skills/yt-gap/measure/steps.py + timeline.py; g = y of the 9 px gap between
the block's two rows, px on the 2400 px screen; YouTube's row 862 px; its list area ≈ y400–2190, middle M ≈ 1295):
exactly ONE tile plays at a time, muted, and keeps playing (75 s seen, it loops) while the block stands; it changes only
when the block moves. Stepping the block up 150 px at a time and back:
g 1536,1406,1276 → top-left · 1146,1014 → top-right · 880,752,622,492,362 → bottom-left · (earlier run: g 356 → bottom-right).
Back down the same, switching at about the same places (bottom-left still at 880, top-right again at 1142).
As fractions of the row height R: d = (g − M) / R. Tile = top-left when d ≥ −0.10; top-right when −0.40 ≤ d < −0.10;
bottom-left when −1.08 ≤ d < −0.40; bottom-right when d < −1.08. The playing tile keeps its turn until d is 0.03 R past a
border (no flicker under a trembling finger), as cards do now.

Build exactly this, reusing the cards' player (player/CardPreview.kt: PageCards, CardVideo, rememberCardVideo,
CardVideoView, cardPicture), never a second player of its own:
1. `ShortsBlock` (ui/Feed.kt) gets `cards: PageCards` (pass the page's from every caller; where a caller has none, it
   stays as today: pictures only — list which callers those are in the report). Each tile is a card of `cards`
   (`rememberCardVideo(cards, v.episode, null)`), its video drawn over the tile's picture with `CardVideoView`, filling the
   2:3 tile cropped in the middle (the picture stays under it until the first frame, as on cards); title, gradient and ⋯
   stay on top. Always muted (the page's speaker doesn't apply to tiles), looping, no seek line, no signs (CardSigns) on tiles.
2. `PageCards` learns blocks: `fun block(id: String, at: LayoutCoordinates, tiles: List<String>)` registered from the
   block's `onGloballyPositioned` (id = first tile's url; tiles in reading order TL, TR, BL, BR). In `choose()`, a block's
   tiles are not candidates on their own: the block is one candidate, in view when ≥ 0.5 of its height is seen, its
   middle = g (the y between its rows). When the block is the one chosen, `front` = its tile by the rule above, with
   M = middle of the list area (top = max(area.top, covered), bottom = area.bottom) and R = the tile row's height.
   Tiles beyond the block's count (fewer than 4 Shorts) are skipped: the rule picks the nearest existing one before it.
3. Nothing else of the cards changes: when a tile is `front` it starts after the same wait as a card, Wi-Fi rules
   (`OnlineVideo.mayShow`) the same, scroll-away keeps its place (`heldAt`), a tap opens the Shorts player as now.
   Watching a tile doesn't count towards a download (`cards.counts` stays as it is for the page, but a tile never counts).
4. Unit test for the pure part: extract `fun shortsTileAt(d: Float, current: Int?, count: Int): Int` with the borders above
   and the 0.03 hold; test each measured g above (with M 1295, R 862) and the hold both ways.
Done when (Opus checks): tests green; clean release on the phone; `measure/steps.py RUN ours` + `timeline.py RUN ours 19`
shows one tile playing per position with the same tile per g as YouTube's table (± one step at a border); a tile plays
while the block stands for 30 s; tapping the playing tile opens that Short; on mobile data rules as cards. No flicker-check
(user: only at the very end). Commit on feat/yt-parity.

5 done 2026-12-21 (a7c1e41 Sonnet + Opus: a tile retries its stream once after a load error — a Short's often fails cold).
Ours g→tile: 1506–1242 TL · 1108–978 TR · 846–450 BL · 318 BR, and back the same — as YouTube. Single-row blocks
(1–2 Shorts): R = the block's height, g = its middle (subagent's choice, accepted). Mobile-data rules not tried (mayShow
unchanged).

## 4. Feeds the same as YouTube's app
Ours reads Home and Subs as the WEB client; the phone app's lists may differ. Measure first: titles of the first ~30 items in
both apps (gap checker `feed`, scrolled), then try what brings them closer (client, `params`, Shorts blocks' places,
continuation). Report the overlap before and after; the user wants the same videos in the same order where possible.
Seen 2026-12-21: YouTube's first Shorts block is near the top of Home; ours's is 13–34 swipes down.

## 5. Shorts tiles play in the feed
YouTube: a Shorts tile in the Home feed plays muted inside the tile and loops; which of the four plays depends on where the
block is on the screen (user, 2026-12-21: all four can play; at one position the top-left played for 40 s while the rest
stayed still). Rule to be measured with the gap checker's five positions (issue 2c) before the spec is written: which tile,
when it switches, whether more than one ever plays. Ours: still pictures. Reuse the silent preview player of the cards (`cardsPage`, `silentPlayer`).
Measure in YouTube when it starts (how much of the tile must be in view, delay), whether it stops when scrolled away, and what
plays when the first tile is off screen. Done when: the gap checker's Shorts flow shows the same tile moving in both.

## 6. Odoberať on a YouTube video's page
User decided 2026-12-21: a real YouTube subscription through the sign-in (the one write it may do). `player/WatchPage.kt`
already shows `SubscribePill` for our own broadcasters' shows; YouTube videos have none. Use youtube.com's subscribe and
unsubscribe calls as the website does, update `ytFollowed`, handle being signed out (open the sign-in). Measure YouTube's
pill (place, sizes, the bell after subscribing and its menu). Never log cookies.

## 7. Auto-download setup from the video page
Beside Odoberať, the way into this channel's download rule (`vm.editYtRule`), and showing when the channel already downloads.
YouTube Premium has nothing like it (only per-video download and Smart downloads), so look and wording are ours; ask the user
to check it on the phone.

## 8. New-video dots on Odbery's channel pictures
YouTube marks channels with new videos by a blue dot on their picture in the Subs row ("… has new content"). Ours
(`FollowedRow`) has none. Read it from the same answer; measure size and place. Also YouTube's "All" at the row's end
(ours: "Všetky"): check style and place against YouTube's.

## 9. Opening a video: motion
Gap checker `open`: YouTube 1085 ms, moving from the first frame (way 0.23 at a tenth); ours 2450 ms, still for most of it,
then a jump. Measure YouTube's frame by frame (`docs/measure`), find what ours waits for, match the curve.

## 10. YouTube page header and text colours
Ours shows a back arrow, a YouTube logo with the word and "YouTube" again; YouTube: logo only, at the left, and on its right
messages, notifications and search. Channel names under the Subs row's pictures: white in YouTube (#F1F1F1), grey in ours
(#AAAAAA). Copy YouTube's header; leave the icons ours can't use out (issue 12).

## 11. "Iba zvuk" turns on by itself
In the glow recording of 2026-12-21 our page switched a playing video (.týždeň podcast) to "Iba zvuk" after about 5 s with
nobody touching the phone. Find why; if it is meant (e.g. a podcast), say so in this tracker.

## 12. Notifications and a Shorts tab
User decided 2026-12-21: YES to Notifications and a Shorts tab; NO to Messages and Comments (add those two to accepted.txt:
`feature:*:Messages inbox | user: not wanted (2026-12-21)`, `feature:*:Comments | user: not wanted (2026-12-21)`).
To research: YouTube's notifications list (bell, its page, the unread count) and what of it youtube.com gives signed in;
the Shorts tab (its place in the bottom bar, the endless player, what it opens on). Our Shorts player is `player/Shorts.kt`.

## 15. Save to playlists and create playlists
User decided 2026-12-21: yes, like YouTube, through the sign-in (another write, like subscribing). YouTube: More actions →
Save opens a sheet with Watch later, the playlists and New playlist. To research: the sheet's look and motion, youtube.com's
calls for adding/removing a video and creating a playlist; our Vy already reads playlists (`YouTubeLists.playlists`).

## 12 (old). Waiting for the user
YouTube has Notifications, Messages (inbox), Comments and a Shorts tab; ours none. The user decides which we want; the rest goes
into `.claude/skills/yt-gap/accepted.txt` with their reason.

## 14. A video opened by link: its page is bare
Seen 2026-12-21 with https://youtu.be/LXb3EKWsInQ: the channel's name twice in the line under the title (channel, then the
show name, both "Jacob + Katie Schwarz"), a letter "J" instead of the channel's picture, no views or date, and nothing under
the buttons, where YouTube lists videos to watch next. The "J" in a circle is our stand-in when the channel's picture is
unknown; YouTube always shows the channel's picture (user noticed it, 2026-12-21). The page must get the channel's picture
(YouTube's player/next answers carry it) and never show a letter for a YouTube channel. To research: where the page takes these from for a feed video
(`FoundVideo.from`, `published`, WatchSheet's lists) and what YouTube's "next" answer gives for a video id.

## 2, what is left after commit 839aa26 (Opus checked 2026-12-21)
- Glow read at the page's edges (Opus fixed glow.py): both apps have a glow; numbers in issue 16. `reach_dp` is unreliable (the
  cards further down disturb it).
- Placeholder rule h2 missed the "J" in ours's watch snap (ours's circle stands on a dark gradient; colour count can't tell a
  flat logo from a letter). New rule: in snaps of flows that start with `link` (the same video in both apps), every round
  picture of YouTube's has a counterpart within 40 dp in ours whose disc, at 16x16 grey, correlates ≥ 0.6 with YouTube's;
  else kind `placeholder`. Circle finding: ring points at r + 2 dp agree with each other (spread ΔE < 6), not with the page.
- `save yt`: YouTube's Save is a bookmark icon without text, and the screen can't be read while the video plays. Add a
  step `pause` (`input keyevent 85`, then wait 1 s) before `tap`, and tap by the description YouTube gives the bookmark
  (read it once in a paused dump and put it into flows.txt and words.tsv).
- `shorts ours`: our feed's Shorts block wasn't found in 12 swipes: check whether our block's gaps fit c2 (ours: 3 dp gaps).
- Labels to classify (Opus): Video player, Action menu, Get Premium, Accounts, Settings = `-`; View channel = Otvoriť kanál;
  channel names are content.

## 2, closed 2026-12-21 (Opus decided the leftovers)
Stand-in: reported only when ours shows a circle that isn't YouTube's picture (the "J"); no circle at all is other content.
Save: after `pause`, `tapif 'Collapse ad'` (YouTube's install advert covers the buttons). Shorts: tile row 862 px in YouTube,
804 px in ours (`shorts.ROWS`); up to 40 swipes, ours's first block is 13–34 swipes down; a recording with almost no frames
means nothing moved. Run 20261221-145833: YouTube plays one tile at every position, ours none.
Shorts so far (YouTube, row gap g): 1504/1526 top-left; 1216/1242 top-left; 928 bottom-left but 954 top-right; 642/664
bottom-left; 356 bottom-right but 378 bottom-left. So not only the place: time matters too (issue 5 research: record 40 s
per position and see when the playing tile hands over).

## 16. The glow under the video behaves like YouTube's
Measured 2026-12-21 (gap checker `glow`, Costa Rica video in both): YouTube's glow follows the picture (0.86), changes about
every 0.6 s, each change 233 ms, colour strength 0.83 of the picture's, lightness 0.39, tints above the picture too. Ours
(`player/Backlight.kt`) doesn't follow (0.33), changes about every 11 s, each change 883 ms, strength 0.46, lightness 0.21.
To research before the spec: how often YouTube samples the frame, and whether its fade is linear.

## 17. Shorts never run out
User 2026-12-21: "i want shorts also work same way … have same feeds in them; yesterday i run out of short movies quite quick".
This replaces the user's earlier choice (2026-12-19: after a block's last Short come the next block's): YouTube's way now.

Measured (Opus, 2026-12-21): in YouTube's app a tapped tile (@Rhub.Doggo) was followed by six other Shorts, none of them the
block's other three tiles (one was an advert). youtube.com does the same: a feed Short's `onTap.reelWatchEndpoint` has
`sequenceParams`; POST `youtubei/v1/reel/reel_watch_sequence` with `{"context": …, "sequenceParams": <it>}` answers
`entries` (8–11 Shorts, not the block's) and `continuationEndpoint.continuationCommand.token`; that token, sent again as
`sequenceParams`, gives the next page, endlessly (65 different Shorts in 8 pages). Samples, trimmed from real answers:
`app/src/test/resources/youtube/reel_sequence.json` (2 entries with details, 1 without `unserializedPrefetchData`, 1 advert
slot without `reelWatchEndpoint`; and the continuation) and `shorts_lockup.json` (one feed Short with its `onTap`).

Build exactly this:
1. `FoundVideo` (Models.kt): new field `sequence: String? = null` — "Where YouTube's endless Shorts go on after this one
   (its sequenceParams); null when the list didn't say."
2. `YouTubeLists.ofShort`: set `sequence` from `find(v.get("onTap"), "reelWatchEndpoint")?.at("sequenceParams")`.
3. `YouTubeLists`: `class YtShortsPage(val shorts: List<FoundVideo>, val next: String?)` and
   `suspend fun shortsAfter(sequence: String): YtShortsPage`: `ask("reel/reel_watch_sequence", mapOf("sequenceParams" to sequence),
   own = YouTubeAccount.headers() != null)` (signed in when signed in, as the feed it came from; playback stays signed out as
   now). Parsing in `internal fun shortsIn(answer: JsonElement): YtShortsPage` (testable): for each entry, its
   `command.reelWatchEndpoint`; skip entries without one (adverts). **Changed 2026-12-21 after the subagent stopped:** real
   answers have details (`unserializedPrefetchData.playerResponse.videoDetails` with a title) for only the first 1–3
   entries of a page (measured: T------- / TTT----- / TTT-----), so every entry with a `videoId` is kept. With details:
   title, `YtChannelRef(channelId, author)` when both are there, seconds = lengthSeconds. Without (no prefetch, or its
   fields null): title "" (build the Episode directly; `video()` refuses a null title), `from` null, channel "", seconds 0.
   Always `short = true`, `tall` = the largest of `reelWatchEndpoint.thumbnail.thumbnails` (fallback
   `https://i.ytimg.com/vi/<id>/oar2.jpg`). `next` = `continuationEndpoint.continuationCommand.token`.
3b. **Details for the ones without**: `YouTubeScraper.lookUp` already fetches each video's StreamInfo when its stream is
   resolved (`PlayResolver.resolveShared`) and keeps its uploader (`uploaders`, `uploaderOf`). Keep its name and length the
   same way: `names[videoUrl] = info.name`, `lengths[videoUrl] = info.duration.toInt()` with `fun nameOf(videoUrl): String?`
   and `fun lengthOf(videoUrl): Int?`. No new network call.
   `ask` currently throws SignedOutException for own=true without headers: own is only true when headers exist.
4. `player/Shorts.kt` `Pages`: when `opened.first.sequence != null`: the list is `[opened.first]` followed by
   `shortsAfter(sequence)` pages; read the next page (with the last `next`) whenever fewer than `READ_ON_BEFORE` Shorts
   remain after `front`; never twice at once; drop Shorts already in the list (by url); the feed is not read on for them.
   A failed read leaves the list as it is and is tried again at the next change of `front`. When `sequence` is null
   (Shorts from search, playlists, history), everything stays exactly as today.
   Filling in: the look-ahead (`LaunchedEffect(front)` that resolves ahead) covers `front + 1 … front + 3` (was +2, +3); and
   the one at `front` is resolved there too when its title is blank (resolveShared is cached and locked per url, so it isn't
   fetched twice). After each resolve, a Short of the list with a blank title is replaced in place (same index, same url)
   by a copy with title = `nameOf`, `from`/`channel` = `uploaderOf`, durationSeconds = `lengthOf`, when known.
5. Tests (ShortsTest.kt or a new YouTubeShortsTest.kt): `shortsIn(reel_sequence.json)` gives 3 Shorts in order
   (Y212M2t_kYE with title "Levy shocks Jynxzi!", 77 s, channel UCx89jwK0RMcO8QBkwsPwpbA / TheSocialTickleChannel;
   Xt5AhvvL-eo and 4Dsxa3ru6vE with title "", no channel, 0 s), each with a tall picture and short = true, the advert slot
   skipped, and `next` = the token; `ofShort` of
   shorts_lockup.json gives a non-null `sequence`. Existing tests stay green.
Done when (Opus checks): unit tests pass; clean release build on the phone; from Kanály → YouTube, a Shorts tile opened
and swiped 30 times: never ends, no Short twice, each shows title and channel; `/flicker-check shorts` passes; gap checker
`shorts` still runs. Commit on feat/yt-parity, don't push. Anything the spec doesn't settle: stop and report.

17 done 2026-12-21 (ef2a5fc, Sonnet; Opus checked): 30 swipes gave 31 Shorts, none twice, all with title and channel;
unit tests green; /flicker-check shorts PASS after its search for a Shorts block went from 14 to 45 swipes (ours's first
block is that deep in Odporúčané: issue 4). Gap checker shorts ran (20261221-152957).

## 13. Blending Slovak sources with YouTube: decisions for the user
Asked before the issue that needs them starts; Opus's recommendation first.
Decided 2026-12-21: a = YouTube live only; b = YouTube's only; g = yes (issue 15); e = a Shorts tab (issue 12).
- a. **Naživo chip** on the YouTube page vs our **Naživo tab** (Slovak live TV). Recommend: the chip shows YouTube's live videos
  only, under YouTube's own word; the tab stays ours. (Issue 3)
- b. **Odbery**: YouTube's subscriptions vs our bell subscriptions of TA3/STVR/Markíza/JOJ shows. Recommend: YouTube's Odbery
  chip shows YouTube's only (as YouTube does); one place lists both kinds (Vy). (Issues 3, 6)
- c. **Odoberať pill** means two things: a real YouTube subscription on YouTube videos, our bell on broadcasters' shows.
  Recommend: the same pill and words for both. (Issue 6)
- d. **Home feed** of the app mixes downloads, broadcasters and YouTube; the YouTube page copies YouTube's Home. Recommend: the
  YouTube page is YouTube's Home exactly; the app's Domov keeps the mix. (Issues 3, 4)
- e. **Shorts**: only YouTube has them. Recommend: no Shorts tab (issue 12) unless the user wants one.
- f. **Auto-download**: YouTube rules per channel vs our shows' bell, which also downloads. Recommend: one wording and one
  place to see all of it. (Issue 7)
- g. **Playlists**: YouTube can save a video to a playlist and create new ones (More actions → Save, You → Playlists). Ours only
  reads the user's playlists. Creating them or saving to them is another write through the sign-in, like subscribing.
  Recommend: ask the user; not built until they decide.
