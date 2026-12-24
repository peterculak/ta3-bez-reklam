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
| 3b | Filter Viac with Rebríčky and Hry (user: only these two) | Sonnet | check |
| 4 | Feeds the same as YouTube's app | Opus | accepted (user: leave as is) |
| 5 | Shorts tiles play in the feed, by position | Sonnet | done |
| 6 | Odoberať on a YouTube video's page (real subscribe) | Opus | done |
| 7 | Auto-download setup from the video page | Opus | done (in 6) |
| 8 | New-video dots on Odbery's channel pictures; filled bell in the pill of a channel that downloads (user) | Sonnet | check |
| 9 | Opening a video: motion | Sonnet | done |
| 10 | YouTube page header and text colours | Sonnet | done |
| 11 | "Iba zvuk" turns on by itself after a few seconds | Sonnet | done |
| 12a | Shorts tab in place of Naživo; Naživo grid from Domov (user) | Sonnet | done |
| 12b | Notifications: the bell, its page and the unread count (split from 12 by the user) | Sonnet | check |
| 12c | Follow-ups to 12a (user): Domov lit while the Naživo grid is open; YouTube's Home feed read at app start so the Shorts tab has a Short at once | Sonnet | done |
| 18 | Tab switch fade as YouTube's (~200 ms, 6 frames; ours 3–4) (user: separate ticket) | Sonnet | check |
| 20a | Bar: Naživo in place of Kanály; Kanály button beside search on Domov; no "Všetky" on Home's live card (user) | Sonnet | check |
| 20b | Search on every page, only through that page (user) | Sonnet | check |
| 20c | Bar of 4 tabs; Naživo moves to Domov's header beside Kanály and search (user) | Sonnet | check |
| 21 | What is watched in the app goes into the YouTube account's history (user) | Sonnet | check |
| 22 | Naživo · Kanály buttons on every page but Shorts, lit on their own page (user) | Sonnet | check |
| 22b | One header row on every page: nothing moves up/down or sideways between pages; Naživo lit clearly (user) | Sonnet | check |
| 22c | Tab change: header stays still, content blends in without going dark (user) | Sonnet | check |
| 24 | Filters over Knižnica on Vy (user, 2026-12-24: YouTube has them, ours doesn't) | Sonnet | done |
| 25 | Every page compared with YouTube again (gap checker, all flows + explore), before anything is called finished | Opus | doing |
| 27 | Vy, details found by 25: headings as large as YouTube's, the handle smaller and tinted, bell in the header, red progress lines, Shorts mark on Shorts | Sonnet | done 2026-12-25 (017f5ad). The website doesn't tell a Short among the history's videos: no mark |
| 27b | Vy: ⋯ on history cards and playlist rows, the rows' second line ("Private · Playlist") | Sonnet | done 2026-12-25 (490c2f6), seen on the phone |
| 30 | The glow: 128 dp falling evenly to black (issue 16's 480 dp was a measuring mistake), strength 0.65, colour 0.9, change 330 ms every 600; it stays on while the page slides back up from cinema mode and the page comes lit (user, 2026-12-25) | Opus | done 2026-12-25: strength 0.593 (YouTube 0.591-0.602), change 267 ms (233-367) every 0.62 s (0.60) |
| 32 | Cinema mode's glow: from the video's preview pictures, one long blend per 5 s, brighter (user, 2026-12-25) | Sonnet | done 2026-12-25, recorded in both apps (strength .47/.45, YouTube .47/.46; a blend per 5 s; TA3 follows a cut within 5 s; still to try: a downloaded video, a seek in cinema mode): 328320e, then strength 0.47 and colour 1 fitted to the storyboard pictures themselves (the spec's 0.62 was against the darker video on the screen) |
| 31 | "New" on a fresh Short in the feed's block | Opus | research: whether the website's answer says it |
| 28 | Like / dislike on the video page (writes into the account) | Opus | decide |
| 28b | "Remove from watch history" on history cards; Delete and Edit in an own playlist's ⋯ (all write into the account) | Opus | decide |
| 29 | Naživo: the row of live channels on top, the red LIVE mark also while the card plays, "24 watching". Podcasty: "Continue watching" and "Your recent shows". Feed cards: views beside the date, ♪ before a song's length | Opus | research: which of them the website's answers give |
| 23 | Shorts tab signed out; YouTube logo's red #FF0033 (leftovers of 12a and 10) | Sonnet | check |
| 19 | App logo (the splash is issue 26) | Opus | skipped for now (user, 2026-12-24) |
| 26 | Splash screen exactly as YouTube's, in blue (user, 2026-12-24) | Sonnet | done 2026-12-24: shapes and times match YouTube's (708 ms, mark's fade 110 ms); opens in 1.34 s, 0.71 s before; reopening and other starts without it |
| 15 | Save to playlists and create playlists (real, through the sign-in) | Opus | done |
| 16 | The glow under the video behaves like YouTube's | Sonnet | done (colour strength unsteady, see notes) |
| 17 | Shorts never run out: YouTube's endless sequence after the tapped Short | Sonnet | done |
| 14 | A video opened by link: its page is bare (views, likes, date, related) | Sonnet | done |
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
POC 2026-12-21 (Opus; a temporary receiver in the app asked Home as different clients with the user's sign-in, the
YouTube app's Home read from 15–20 screens by text recognition; not committed):
- ANDROID client (21.50.52; the app's own): works signed out, but our cookie sign-in is refused (400 "invalid argument",
  older versions "precondition failed"): the app's personal Home needs Google's app login (OAuth), which we don't have.
- WEB (ours now): 33 videos, 27 of them again on a reload minutes later, but only 4 of 33 on the YouTube app's Home.
- MWEB (mobile website, 2.20261218.00.00): accepted, small pages (4–5 videos), 33 videos over 8 pages: also 4 of 33 on
  the app's Home. No Shorts blocks in the first 33 of either.
- YouTube app vs itself on a reload: about two thirds of its titles come back. Its Home also carries ads, Premium
  promotions and "Featured"/"Watch together" shelves.
Conclusion: with the website sign-in, no client gets the app's Home; the same videos would need Google's app login.

## 5. Shorts tiles play in the feed
YouTube: a Shorts tile in the Home feed plays muted inside the tile and loops; which of the four plays depends on where the
block is on the screen (user, 2026-12-21: all four can play; at one position the top-left played for 40 s while the rest
stayed still). Rule to be measured with the gap checker's five positions (issue 2c) before the spec is written: which tile,
when it switches, whether more than one ever plays. Ours: still pictures. Reuse the silent preview player of the cards (`cardsPage`, `silentPlayer`).
Measure in YouTube when it starts (how much of the tile must be in view, delay), whether it stops when scrolled away, and what
plays when the first tile is off screen. Done when: the gap checker's Shorts flow shows the same tile moving in both.

## 6 + 7. Odoberať and its download rule on a YouTube video's page (spec)
Pictures: docs/yt-parity/6-yt-*.png. Measured 2026-12-21 in YouTube (Opus; video LXb3EKWsInQ, Jacob + Katie Schwarz, subscribed and unsubscribed twice with the
user's go; recordings 30 fps). Px on the 1080x2400 screen, density 460 (2.875 px/dp), font scale 1.5.
- Row under the title: channel picture 32 dp, 8 dp gap, then the pill; the pill's middle on the picture's middle.
- Not subscribed: pill #F1F1F1, 32 dp high, fully round, "Subscribe" #0F0F0F Medium, 13 dp padding each side (300 px wide).
- Subscribed: the same pill as glass (white 10 % over the page: #1D1E20 on #070A10), 56 dp wide, holding YouTube's bell
  icon (24 dp box, #F1F1F1) and a small down chevron, no words.
- Tap on Subscribe (t = 0 is the press): 0–33 ms pressed (a little darker, #DBE1E0); 33 ms the pill jumps 22 px
  wider (300 → 322 px, room for "Subscribed"; the word is cut); 67–233 ms its ground goes white → red #FE1058;
  233–433 ms red stays; 433–633 ms red → white (small red sparkles meanwhile: we leave them out); 700 ms the pill turns
  glass at once, empty; 733 ms bell + chevron in it, its width shrinking 322 → 160 px by 1000 ms, decelerating.
  YouTube then asked "Turn on notifications" (its app's notifications are off on this phone): not ours.
- Tap on the subscribed pill: a sheet. Floating card #212121, 8 dp from the screen's sides and 8 dp above the navigation
  bar, corners 12 dp, a handle 40x4 dp #4D4D4D 8 dp under its top; the page behind dimmed (black 60 %). Rows 48 dp: icon
  24 dp at 17 dp from the card's edge, text at 65 dp, 16 sp, #F1F1F1; a row may have a grey second line. Rows seen:
  "Turn on device notifications" (only because notifications are off) and "Unsubscribe" (person with an x).
- Unsubscribe: no question asked. The sheet slides away and the pill is the white "Subscribe" again in the same frame,
  no animation, no message.

Ours has no notifications for YouTube (issue 12 is YouTube's own list, not a bell per channel), so the bell's place holds
what ours does instead: **the channel's download rule** (issue 7). Build exactly this:
1. `YouTubeLists.subscribe(channelId: String, on: Boolean)`: `ask(if (on) "subscription/subscribe" else
   "subscription/unsubscribe", mapOf("channelIds" to listOf(channelId), "params" to (if (on) "EgIIAhgA" else "CgIIAhgA")),
   own = true)` (widen `ask`'s `about` to `Map<String, Any>` for the list). Success only when the answer holds an
   `updateSubscribeButtonAction` whose `subscribed` equals `on`; else IOException("YouTube didn't change the subscription").
   Nothing of the request or answer is logged beyond the existing "ok" line (no cookies, no channel id needed either).
2. MainViewModel: `fun setYtSubscribed(ref: YtChannelRef, on: Boolean)`. At once (before the call) `ytFollowed` gets `ref`
   first / loses it; then the call; on failure `ytFollowed` goes back as it was and a short toast "Odber sa nepodarilo
   zmeniť" (SignedOutException goes through `whyNot` as now, then the toast). On success the cached Odbery feed
   (`ytFeeds[YtFeed.SUBSCRIPTIONS]`) is dropped so it is read again when next shown. Two taps in a row: the last wins
   (cancel the previous job of the same channel).
3. WatchHeader (player/WatchPage.kt), for a YouTube video only (`Playback.addressOf(item)` is youtube) and only when
   `LocalWatchFeed.current` is there (list the callers without it in the report: those show no pill, as now):
   - The channel: id = extras `EXTRA_CHANNEL_ID` ?: `onYouTube?.channelId` ?: `YouTubeScraper.uploaderOf(address)?.id`
     (re-read in the same produceState loop that waits for the logo); name = `facts.name`; avatar as `pictureOfVideo`
     finds it. No id yet → no pill.
   - Signed out (`YouTubeAccount.isSignedIn`): white "Odoberať" pill; a tap opens `YouTubeLoginActivity`, nothing more.
   - Signed in: subscribed = `state.ytFollowed.any { it.id == id }`. When `ytFollowed` is empty, not loading and without
     error, call `vm.loadYtSubscriptions()` once; until it is known, no pill. The pill fades in (`Motion.fadeIn`) when it
     comes; nothing else in the row moves (the buttons on the right are end-aligned, keep them so).
   - Our own broadcasters' `SubscribePill` stays exactly as it is.
4. `YtSubscribePill(subscribed, downloads, onSubscribe, onOpen)` beside it in WatchPage.kt:
   - Not subscribed: as YouTube's, "Odoberať": height 32 dp, padding 13 dp, Yt.Light ground, Yt.Page text 14 sp Medium.
   - Subscribed: glass ground `Color.White.copy(alpha = 0.10f)`, width 56 dp, icon 24 dp + `YtIcons.Down` 16 dp, no text.
     The icon is `YtIcons.Bell`, or `YtIcons.Download` when the channel has a download rule that is on
     (`state.allYtChannels.any { it.isOf(ref) && state.ytChannelEnabledMap[it.name] != false }`): that is how the page
     shows the channel already downloads.
   - The tap animation exactly as measured above (one `Animatable` timeline, colours Yt.Light → #FE1058 → Yt.Light, width
     by `animateDpAsState`-like tween 300 ms `Motion.Blend` for the shrink); the subscribe call starts on the
     tap, not after the animation. If the call fails, the pill goes back to white "Odoberať" with `Motion.change()`.
   - Unsubscribing: the pill is white "Odoberať" at once, no animation (as YouTube).
5. `YtChannelSheet` (new, WatchPage.kt or its own file): the sheet as measured (floating card, handle, scrim 60 %, rows
   48 dp, icon at 17 dp, text at 65 dp 16 sp). Reuse material3 `ModalBottomSheet` (as FreeSpaceSheet) with
   `containerColor = Yt.Panel`, `scrimColor = Color.Black.copy(alpha = 0.6f)`, shape 12 dp, 8 dp margins, its own handle.
   Rows:
   a. No rule: icon `YtIcons.Download`, "Sťahovať nové videá", grey second line "Nové videá kanála sa stiahnu samy".
      With rules: one row per rule, icon `YtIcons.Download`, title "Sťahuje sa", grey second line `ruleText(rule, state)`
      (ui/YouTubeHome.kt). Tap: the sheet closes, then `vm.editYtRule(ref)` / `vm.editYtRule(rule)`: the existing
      YouTubeRuleSheet opens over the player (check it shows above the player page; if it doesn't, stop and report).
   b. "Zrušiť odber": icon person with an x (new `YtIcons.PersonOff`: HEAD + SHOULDERS moved 2 dp left, plus
      "M16.6 16.6 L20.8 20.8 M20.8 16.6 L16.6 20.8"). Tap: sheet closes, `vm.setYtSubscribed(ref, false)`. No question.
6. Tests: `YouTubeLists` answer reading for subscribe (a trimmed real-shaped answer with `updateSubscribeButtonAction`
   subscribed true / false / missing; extract the pure part as `subscribedIn(answer): Boolean?`), and the VM's optimistic
   list (add first / remove / back on failure) as a pure function `followedAfter(list, ref, on)`.
Done when (Opus checks): tests green; clean release on the phone; screenshots: signed-in page of a channel not followed
(white pill beside the picture, sizes as YouTube's ±2 px: 92 px high, picture-to-pill 23 px), a followed one (glass bell
pill 162 px wide), a followed one that downloads (download icon), the sheet (both row kinds), the rule sheet opened from
it. Recording of the subscribe tap compared frame by frame with YouTube's (fr2 timeline above). The REAL subscribe test
only after asking the user (Jacob + Katie Schwarz, then unsubscribe), checked in the YouTube app's own page. Commit on
feat/yt-parity.

## 8. New-video dots on Odbery's channel pictures
YouTube marks channels with new videos by a blue dot on their picture in the Subs row ("… has new content"). Ours
(`FollowedRow`) has none. Read it from the same answer; measure size and place. Also YouTube's "All" at the row's end
(ours: "Všetky"): check style and place against YouTube's.

## 9. Opening a video: motion
Gap checker `open`: YouTube 1085 ms, moving from the first frame (way 0.23 at a tenth); ours 2450 ms, still for most of it,
then a jump. Measure YouTube's frame by frame (`docs/measure`), find what ours waits for, match the curve.

### 9 (spec, Opus 2026-12-21)
Measured again with a plain recording and the tap shown (docs/yt-parity/9-*-open-frames.png; tool docs/measure/slide.py).
The old "2450 ms, still, then a jump" was the gap checker's own reading before its tap, not the app. Now, frames at 30 fps,
the picture slides from the card up to the player place in both apps:
- YouTube: moves 4 frames after the tap; reaches the top in 8 frames (~270 ms); way done per frame 0.16 0.29 0.44 0.60
  0.74 0.86 0.95 1.00 (fast from the first frame, slowing at the end). During the 4 frames its card's picture is pressed
  dark (not copied: no blank moments, user's rule).
- Ours: moves 5 frames after the tap; 10 frames (~330 ms); 0.03 0.12 0.33 0.57 0.74 0.86 0.91 0.96 0.99 1.00 (eases in).
To do: find the open transition (card picture → player) and make its timing match YouTube's: start on the next frame after
the tap if anything delays it, duration ~270 ms, an easing whose way per frame is within 0.05 of YouTube's list above
(build it with the Motion helpers; add a named one there if none fits, e.g. a cubic-bezier fitted to the list). Everything
that moves together with the picture (title, page, fade) uses the same timing. Check: record ours the same way
(screenrecord --size 540x1200, tap a card in Domov/YouTube, ffmpeg fps=30), run slide.py and list the way per frame.

Done (Sonnet 2026-12-21): the open is CardPreview's takeover (player/CardPreview.kt, `t.way`); it was 350 ms on FastOutSlowIn.
Now 250 ms on a new `Motion.Open` (cubic-bezier 0.1, 0.3, 0.75, 1 — ui/Motion.kt), fitted so that frames that land about half a
frame into the movement (the first drawn frame has not moved yet) give YouTube's list. The page fade (160 ms) and the sheet that hangs
on the picture follow `way`, so they stay with it; other transitions untouched. Start: the picture moves 3-4 frames after the tap
(as YouTube's 4); the two-frame wait for the page is kept.
Measured on the phone, release APK, Domov/YouTube, a card low on the screen (picture travel ~670 px of 1200), screenrecord 540x1200.
The recording is variable-rate (~90 Hz), so the picture was tracked on the real frame times and read at 33 ms steps from the first
moving frame (docs/measure/way2.py: `way2.py NAME TREF Y0 Y1 TA TB`; frames at the grid 30 fps repeat and skip frames):
  YouTube: 0.16 0.29 0.44 0.60 0.74 0.86 0.95 1.00
  ours   : 0.10 0.30 0.47 0.62 0.74 0.89 0.95 1.00   (250 ms; ends 232 ms after the first moving frame)
Largest difference 0.06 (first frame, which depends on where the frame falls: one frame 11 ms later reads 0.17); all others <= 0.03.
Earlier on 270 ms / bezier .55 .65 .8 1: 0.09 0.27 0.46 0.58 0.70 0.82 0.91 0.99 (later than YouTube by 0.04-0.05) — hence the shorter 250 ms.
Not measured: the "lifts" open (card already playing in the corner/list) uses another path and is unchanged.

Checked by Opus 2026-12-21 (fcb8bfd): a plain card tap in Domov/YouTube, way per frame 0.17 0.36 0.52 0.65 0.78 0.88 0.97 1.00 against YouTube's 0.16 0.29 0.44 0.60 0.74 0.86 0.95 1.00, 8 frames both, moving 2–3 frames after the tap. A video already playing in the mini player rises from the corner instead (another path, left as is).

## 10. YouTube page header and text colours
Ours shows a back arrow, a YouTube logo with the word and "YouTube" again; YouTube: logo only, at the left, and on its right
messages, notifications and search. Channel names under the Subs row's pictures: white in YouTube (#F1F1F1), grey in ours
(#AAAAAA). Copy YouTube's header; leave the icons ours can't use out (issue 12).

### 10 (spec, Opus 2026-12-21)
docs/yt-parity/10-yt-header.png vs 10-ours-header.png (px of 1080x2400, 2.875 px/dp). YouTube's header row y 128–266
(48 dp): its logo only at the left — red box #FF0033 x 46–128, y 169–224, the word "YouTube" white up to x 311, so the
logo is 92x19 dp at 16 dp from the left, centred in the row; at the right, 48 dp cells for messages [666–804], notifications
[804–942] and search [942–1080]. Ours: back arrow, a small logo, "YouTube" again in big letters, search.
To do on our YouTube page (Kanály → YouTube, not other sources' pages): no back arrow (the system back stays), no "YouTube"
words; the app's existing YouTube logo drawable at YouTube's place and size; search in the right-most 48 dp cell as now.
Messages: never. Notifications: later (issue 12), leave its place empty (search stays at the edge).
Odbery's channel row: the names under the pictures #F1F1F1 (YouTube: 10-yt-subs-names.png), ours are #AAAAAA. Same size.
Check: screenshots of ours at the same places, logo box within 3 px of YouTube's.

Done (Sonnet 2026-12-21): YouTubeHome's header is now only the existing logo_youtube picture (its dark margin makes the picture
37.4 dp high, placed so the red box starts at 16 dp), search in the right-most 48 dp cell, no back arrow, no words; Odbery
names Yt.Light (#F1F1F1). Measured on the phone (R>200,G<60,B<70 — the picture's red is #EA333D, so B<60 finds nothing):
ours x 46–126, y 169–224, YouTube x 46–128, y 169–224. Pictures: 10-ours-header-after.png, 10-ours-subs-names.png.

Checked by Opus 2026-12-21: header and Odbery names match YouTube's pictures. Left: our logo drawable's red is #EA333D, YouTube's #FF0033 (polish).

## 11. "Iba zvuk" turns on by itself
In the glow recording of 2026-12-21 our page switched a playing video (.týždeň podcast) to "Iba zvuk" after about 5 s with
nobody touching the phone. Find why; if it is meant (e.g. a podcast), say so in this tracker.

### 11 (spec, Opus 2026-12-21)
No measuring needed: a bug hunt. Reproduce: play a .týždeň podcast video (YouTube, channel .týždeň, from Odbery) on its page
and leave the phone alone for 15 s; seen 2026-12-21: after ~5 s the page switched to "Iba zvuk" by itself. Find in the code
what can turn sound-only on without a tap (e.g. a rule for podcasts or long videos, a stream with no picture, a fallback
when the video track fails, the screen going off, the glow/page logic) with AppLogger lines on the phone (adb logcat).
If it is a fallback that is meant, say exactly when in this tracker and ask; if it is a bug, fix it so only the user's tap
turns sound-only on. Check: the same video plays 60 s with picture, nobody touching.

Found 2026-12-21 (Sonnet, reproduced): not a switch. Tapping a YouTube video whose recording is already downloaded as a
.týždeň podcast mp3 plays the mp3 (`Playback.playFound` player/Playback.kt:350 → `SameRecording.find` SameRecording.kt:20-27,
title + day). `Playback.onlineEpisodeOf` (Playback.kt:421-424) gives null for a sound-only channel (`channelOf(show)?.soundOnly`,
Channels.kt:134 TyzdenChannel) or an mp3, so `VideoSwap` (player/VideoSwap.kt:95-203) never takes the card's picture over; the
handed card preview is let go (`dropHanded`, VideoSwap.kt:65) and the page shows the still + "Iba zvuk" (PortraitPlayer.kt:585-589).
**User decided 2026-12-21:** keep playing the downloaded mp3 and show YouTube's picture over it ("1"), and "probably
autodownload when on wifi".
To do:
1. When the matched local file is sound-only and the tapped item is a YouTube video, the played item keeps the YouTube video
   as its online episode, so `VideoSwap` takes the handed card picture over (no let go, no "Iba zvuk") and keeps the picture in
   step with the mp3's sound, as it does for other downloads. Only this case: a podcast played from its own channel stays
   sound-only.
2. The existing watched-30-s-on-Wi-Fi download (auto-download-wifi / scroll-download) must not skip this video because the mp3
   exists: a sound-only copy doesn't count as having the video.
Check: Odbery → the .týždeň video "Bezpečnostný radar…" (mp3 is on the phone) plays 60 s with its moving picture, untouched;
the sound is the mp3's (the page's details are the download's); on Wi-Fi after 30 s its video download starts.

Done (Sonnet 2026-12-21): (1) `Playback.playFound` puts the YouTube video on the item of its sound-only (mp3/m4a…) download as
`EXTRA_ONLINE` (`keepsOnline`, only a YouTube video, not live); `onlineEpisodeOf` returns it first, so `VideoSwap` takes the
card picture over. A podcast opened from Kanály → .týždeň carries no such extra and stays sound-only. `ScrollWatcher`
(CardPreview.kt) counts the played item by its online episode. (2) `ScrollDownload.consider`: for a YouTube video `have` is
`DownloadManager.hasVideo` (an .mp4 only, mp3 doesn't count) and the "weekly" skip no longer hits a YouTube video of .týždeň;
`PlayResolver.hasPicture` is true for YouTube whatever the channel, so the worker downloads the video. Tests: SoundOnlyCopyTest.
Phone (release, Wi-Fi): Odbery → "Bezpečnostný radar…" untouched shows the moving picture at 3/15/30/60 s, no "Iba zvuk"; the
download started at ~30 s ("Watched for a while, downloads" + UI download START, network=WIFI). The .týždeň podcast from Kanály
stays "Iba zvuk".

## 12. Notifications and a Shorts tab
User decided 2026-12-21: YES to Notifications and a Shorts tab; NO to Messages and Comments (add those two to accepted.txt:
`feature:*:Messages inbox | user: not wanted (2026-12-21)`, `feature:*:Comments | user: not wanted (2026-12-21)`).
To research: YouTube's notifications list (bell, its page, the unread count) and what of it youtube.com gives signed in;
the Shorts tab (its place in the bottom bar, the endless player, what it opens on). Our Shorts player is `player/Shorts.kt`.
Split by the user 2026-12-21 into two issues, done one after the other: **12a Shorts tab** (its place in our bottom bar, what
it opens on, reusing the Shorts player and issue 17's endless sequence) and **12b Notifications** (the bell in the header's
empty cell left by issue 10, its page, the unread count).

### 12a (spec, Opus 2026-12-21): Shorts tab in place of Naživo
**User decided 2026-12-21:** the bottom bar stays at five; Shorts takes Naživo's place (live channels are on Domov already);
the live channel grid opens from Domov instead.
YouTube measured (docs/yt-parity/12a-yt-shorts-tab.png, 12a-yt-shorts-open-frames.png, 30 fps): bottom bar Home · Shorts ·
Create · You, Shorts second ([270–540] of 1080). Tapping it shows a Short full size in the frame right after the tap (it starts on
a Short from Home's Shorts block); the page it came from fades out over it in ~200 ms (6 frames); the Short's own buttons
(like, comments, save, share, remix) and its channel line come in ~0.7 s later. The bottom bar stays under the Short, its
Shorts icon filled; the Short fills the space above the bar. At the top right: messages, search, ⋯ (ours: no messages).
To do:
1. Bottom bar (ui/DownloaderApp.kt `BottomNav`, ~l.584): Domov · Kanály · **Shorts** · Stiahnuté · Vy. New YtIcons Shorts /
   ShortsOn (YouTube's shape: outline when not chosen, filled when chosen, like Home/HomeOn). Label "Shorts".
2. The Shorts tab (a new Dest or Naživo's Dest renamed) shows our existing Shorts player (player/Shorts.kt) as its page, above
   the bar, the bar staying: starts on the first Short of YouTube Home's Shorts block (what YouTube did), then issue 17's endless
   sequence (`YouTubeLists.shortsAfter`). Reuse, don't build a second Shorts player. Leaving the tab pauses the Short; coming
   back resumes the same one. Signed out it works the same if the Home feed gives Shorts; if none, a plain message
   "Shorts sa nepodarilo načítať" with the app's usual retry.
3. Motion: the Short shows at once (its picture), the page before fades out over it with Motion helpers in ~200 ms.
4. Naživo grid (ui/NazivoScreen.kt `NazivoScreen`) opens from Domov: a heading line above `HomeLiveCard` (ui/Home.kt l.262):
   "Naživo" left in the app's section heading style, blue "Všetky" right — reuse YouTubeHome.kt l.174's "Všetky" (extract it
   if needed). Tapping "Všetky" opens the grid as a page over Domov with the usual back. Everything that went to Dest.NAZIVO
   before (deep links, notifications, "Naživo" buttons) still reaches the grid or live playback.
Check: phone screenshots of the bar (both states), the Shorts tab, Domov's heading and the grid opened from it; a recording of
tapping the Shorts tab (picture within 2 frames, fade ~6 frames); back from the grid; unit tests green.

12a done 2026-12-21 (Sonnet; Opus to check): bar Domov · Kanály · Shorts · Stiahnuté · Vy (YtIcons.Shorts/ShortsOn, Material's Shorts mark).
`Dest.SHORTS` shows `ShortsTab` (player/Shorts.kt): the same `Pages` as the overlay, as a screen above the bar; first Short of YouTube Home's
Shorts block (one with a `sequence`), then the endless list; hidden = paused (`ShortsPage.inTab`/`playing`), coming back resumes the same Short.
No Shorts: "Shorts sa nepodarilo načítať" + "Skúsiť znova". Motion: in `Screens` the Shorts layer goes *under* the others at once
(shown = 1, z below) and the old page fades out over it with the usual blend. Domov: `HomeLiveCard` has a heading row "Naživo" + blue
`AllLink` ("Všetky", extracted from YouTubeHome's FollowedRow); it opens `Dest.NAZIVO` (kept, off the bar) with the usual back to Domov.
Dest.NAZIVO had no other users (no deep links/notifications); channel pages' "Naživo" button and Domov's card play via `Playback.playLive`, untouched.
Phone (release): docs/yt-parity/12a-ours-*.png (bar-home, shorts-tab, shorts-next, nazivo-grid, back-from-grid, tap-frames). Recording of the
tap (30 fps, 540x1200): last Domov frame 46, the Short's picture is under it from frame 47, the page is gone by frame 50 (fade 3–4 frames;
YouTube 6). First open with no Home feed read yet shows a spinner on black until the feed arrives (~1–3 s).

Checked by Opus 2026-12-21 (1aec61d): bar, Shorts tab, Domov's "Naživo · Všetky" and the grid as specced. Back to the tab: the
Short moves again 2 frames after the fade (the 3 s seen once didn't repeat). The fade is the app's usual tab blend, 3–4 frames
against YouTube's 6: left as is. Open: the very first open after the app starts waits 1–3 s for YouTube's Home feed (spinner on
black); the Shorts tab has no search/⋯ at the top right; with the grid open from Domov no tab is lit.

### 12c (spec, Opus 2026-12-21; user's answers to 12a's open points)
1. While the Naživo grid is open (from Domov's "Všetky"), the bottom bar lights Domov (ui/DownloaderApp.kt `BottomNav`).
2. When the app starts, read YouTube's Home feed once in the background (the same call and cache the Shorts tab and Domov's
   YouTube filter use), so the first open of the Shorts tab shows a Short at once. No splash screen (issue 19). Don't slow
   the start: after the first screen is drawn, on the IO dispatcher; a failure is silent (the tab's own retry stays).
   Signed in or out alike.
Check: grid open → Domov lit (screenshot); cold start (open the app from the launcher after swiping it away from recents, not
force-stop), wait 5 s, tap Shorts: the Short's picture within 2 frames of the tap (recording, 30 fps).

12c done 2026-12-21 (Sonnet; Opus to check): `BottomNav` gets Dest.HOME as current while Dest.NAZIVO shows (Domov lit; tapping Domov then goes home).
`DownloaderApp`: a `LaunchedEffect(Unit)` waits one frame (`withFrameNanos`) then calls `viewModel.loadYtFeed(YtFeed.HOME)` — the same call
and `ytFeeds` cache `ShortsTab` uses (network is already on IO inside `YouTubeLists.ask`; failure sets the feed's error only, the tab's retry stays).
Phone (release): docs/yt-parity/12c-ours-grid-domov-lit.png. Cold start (app swiped from recents, new pid, opened from launcher, 5 s, tap Shorts,
540x1200 30 fps): tap shows in the bar at frame 37, the Short's picture is under the fading Domov at frame 38 (1 frame after), Domov gone by frame 40.

Checked by Opus 2026-12-21 (d56a800): grid open → Domov lit; cold start, Shorts tapped: the Short under the fading Domov in the
next frame, no spinner. Open: signed out, YouTube's Home feed is read with the sign-in only (`own = true`), so the prefetch and
the Shorts tab fail there and show the retry (not tested; the user is signed in).

## 15. Save to playlists and create playlists
User decided 2026-12-21: yes, like YouTube, through the sign-in (another write, like subscribing). YouTube: More actions →
Save opens a sheet with Watch later, the playlists and New playlist. To research: the sheet's look and motion, youtube.com's
calls for adding/removing a video and creating a playlist; our Vy already reads playlists (`YouTubeLists.playlists`).
Measured 2026-12-21 (Opus, docs/yt-parity/15-yt-save-sheet.png, px of 1080x2400 at 2.875 px/dp): the same floating card
as issue 6's sheet (#212121, 8 dp margins, handle) rising to y 1088; "Save to..." bold at x 71; rows every 194 px (67.5 dp):
picture 78x48 dp rounded with a thin stack bar above it at x 80, title 16 sp-ish white at x 341, "Private" grey #AAAAAA
under it, an outline bookmark (filled when the video is in it) at x 951–1001; the list scrolls; under it a full-width
pill #3E3E3E "+ New playlist" (x 60–1020, rounded). Calls to verify signed in: `playlist/get_add_to_playlist`
{videoIds:[id]}, `browse/edit_playlist` {playlistId, actions:[{action: ACTION_ADD_VIDEO|ACTION_REMOVE_VIDEO_BY_VIDEO_ID,
addedVideoId|removedVideoId}]}, `playlist/create` {title, privacyStatus, videoIds}. Reuse issue 6's sheet card.

## 15 (spec). Uložiť do playlistu (Opus, measured 2026-12-21 on the phone, user allowed real saves)
Reference pictures in docs/yt-parity/15-yt-*.png; px of 1080x2400 at 2.875 px/dp.

**What YouTube does (measured, with the user's go: Watch later ticked and unticked, "ta3 test" created and deleted):**
- Where: the video page's bookmark (between share and ⋯; outline, solid when the video is in any playlist) and every
  video card's ⋯ menu ("Save to Watch Later", "Save to playlist", 15-yt-card-menu.png).
- The sheet (15-yt-save-sheet.png): issue 6's floating card; "Save to..." bold; rows every 194 px (67.5 dp): picture
  78x48 dp rounded at x 80, title white at x 341, "Private" grey under it, bookmark at x 951–1001 (outline / solid);
  the list scrolls; under it a full-width pill #3E3E3E "+ New playlist". Order is YouTube's (Watch later first, a new
  playlist comes right after it).
- **Ticking** a row: the sheet sinks away at once (~100 ms) and a light message rises from the bottom (~200 ms), stays
  ~2.8 s, then slides off to the right (~270 ms) (15-yt-message-motion.png, 15-yt-save-tick.png). The page's bookmark
  turns solid.
- **Unticking** a row: the sheet stays open, the row's bookmark goes back to outline, no message (15-yt-save-untick.png).
- The message (15-yt-message.png): card x 23–1057, 72 dp high, ~12 dp corners, ground #F1F1F1; the video's picture
  85x48 dp flush at its left edge (left corners rounded); "Saved to / Watch later" black ~16 sp in two lines at x 305;
  pill #E5E5E5 "Change" 108x40 dp bold-ish near the right edge; Change opens the sheet again.
- **New playlist** (15-yt-new-playlist.png): a centred dialog card (#282828-ish, ~28 dp corners, x 92–988), "New
  playlist" bold; an outlined "Title" field (focused, keyboard up); "Visibility" field showing Private with ▾ that opens
  a "Set visibility" sheet: Public / Unlisted / Private (icons globe, link, lock; grey second lines "Anyone can search for
  and view", "Anyone with the link can view", "Only you can view"; check on the chosen one) (15-yt-visibility.png); a
  Collaborate switch (leave it out); "Cancel" outlined pill and "Create" pill (grey until a title is typed).
- **Create**: the dialog and sheet close, the message reads "Playlist created" with "See list"; the video is in the new
  playlist (15-yt-create.png).

**Ours (Slovak words):**
1. YouTubeLists: `saveTargets(videoId)` = `playlist/get_add_to_playlist` {videoIds:[id]} → list of (playlistId, title,
   privacy words, picture, contains); `setInPlaylist(playlistId, videoId, on)` = `browse/edit_playlist` with
   ACTION_ADD_VIDEO {addedVideoId} / ACTION_REMOVE_VIDEO_BY_VIDEO_ID {removedVideoId}, success only when the answer says
   STATUS_SUCCEEDED; `createPlaylist(title, privacy, videoId)` = `playlist/create` {title, privacyStatus
   PUBLIC|UNLISTED|PRIVATE, videoIds:[id]} → new id. All `own = true`. **Verify each call first** against a playlist
   named "ta3 test" (user allowed), then delete it (`playlist/delete` {playlistId}) and say so in the done notes.
   Parser tests from the real answers (trimmed fixtures), like issue 6's.
2. Video page: a bookmark GlassIcon "Uložiť" (41 dp, like share) for YouTube videos while signed in, right after share;
   new YtIcons Bookmark (outline) and BookmarkOn (solid), YouTube's shape. Solid when the last answer said the video is in
   any playlist (ask once when the page opens; cache per video like watchFacts). Signed out: the tap opens the sign-in,
   as the subscribe pill does.
3. YouTube cards' ⋯ / long-press menu: "Uložiť do Pozrieť neskôr" (adds straight away, then the message) and "Uložiť do
   playlistu" (opens the sheet). Only for YouTube videos and only signed in.
4. The sheet `YtSaveSheet`: reuse YtChannelSheet's card (same ModalBottomSheet look, scrim, handle); title "Uložiť do…";
   rows as measured; privacy line "Súkromné" / "Nezaradené" / "Verejné"; Watch later named "Pozrieť neskôr"; then the
   pill "+ Nový playlist". A row's bookmark flips at once (optimistic) and back with a short Toast if the call fails.
   Tick → sheet hides, then the message; untick → stays open, nothing else.
5. The message `YtSavedMessage` (new, reusable): as measured; "Uložené do / <playlist>" and pill "Zmeniť" (reopens the
   sheet); after create "Playlist bol vytvorený" and "Zobraziť" (opens the playlist in Vy's playlist page). Motion with
   the Motion helpers: rise ~200 ms (StandardDecelerate), hold 2.8 s, slide off right ~270 ms. Above the navigation bar,
   over everything on the page, one at a time (a new one replaces the old).
6. "Nový playlist" dialog: as measured, Slovak: "Nový playlist", "Názov", "Viditeľnosť" (default Súkromné, ▾ opens a
   sheet "Nastaviť viditeľnosť" with Verejné / Nezaradené / Súkromné and their lines "Ktokoľvek ho môže vyhľadať a
   pozrieť", "Ktokoľvek s odkazom ho môže pozrieť", "Môžete ho pozrieť iba vy"), "Zrušiť", "Vytvoriť" (disabled until a
   title). No Collaborate.
7. After a save/create the Vy playlists cache is dropped, so Vy shows the change (like the Odbery cache after subscribe).

**Check (Opus, on the phone, release build):** screenshots of sheet, message, dialog next to the YouTube pictures;
a recording of tick → message timing; a real save to Pozrieť neskôr + untick, and a "ta3 test" create, then deleted in
YouTube (user allowed); unit tests green.

**Done 2026-12-21 (implementing agent, Opus; release build on the phone; not yet checked by Opus):**
- Calls verified for real on the user's account, only against playlists named "ta3 test" (Private) with the Costa Rica video
  (LXb3EKWsInQ), through a temporary debug receiver (removed): `playlist/create` {title, privacyStatus PRIVATE, videoIds}
  answers `playlistId` + a "Playlist created" snackbar; `browse/edit_playlist` ACTION_REMOVE_VIDEO_BY_VIDEO_ID and
  ACTION_ADD_VIDEO both answer `status: STATUS_SUCCEEDED`; `playlist/get_add_to_playlist` lists
  `playlistAddToOptionRenderer`s (playlistId, title, privacy, containsSelectedVideos ALL/NONE; no pictures) in YouTube's
  order with a new playlist right after Watch later. Then the same from the app (create from the dialog twice, untick,
  tick, Zmeniť, Zobraziť). Every "ta3 test" (3 in all) was deleted with `playlist/delete` ("Playlist deleted"), and a
  read afterwards lists none; Watch later and the other playlists were never touched (read: NONE before and after).
- **Found:** get_add_to_playlist is one step behind right after a write (read 5 s after a remove still said ALL, after an
  add still NONE; right 20 s later). So the app keeps its own changes of the last 2 min over YouTube's answer
  (`withChanges`, YtSave.kt), and a playlist just made shows after Pozrieť neskôr until YouTube lists it.
- Pictures: the sheet's answer has none; they come from Vy's playlists list (`state.ytPlaylists`, read when the sheet opens).
- Code: YouTubeLists `saveTargets` / `setInPlaylist` / `createPlaylist` + parsers; MainViewModel `loadYtSaveTargets`,
  `openYtSave`, `setYtSaved` (optimistic, Toast "Uloženie sa nepodarilo" and back), `saveToWatchLater`,
  `createYtPlaylist` (Toast "Playlist sa nepodarilo vytvoriť"), `ytPlaylistsChanged` (Vy re-reads its playlists and the
  changed one's videos, keeping what it shows meanwhile). UI in ui/YtSave.kt (`YtSaveButton`, `ytSaveActions`,
  `YtSaveHost`: sheet, `YtSavedMessage`, dialog, visibility sheet); issue 6's sheet card + SheetRow moved to
  ui/YtSheet.kt and reused by YtChannelSheet. `LocalYtSave` (the view model) is provided at the app's root, so the
  watch page (stage or PlayerPage) and every card menu reach it.
- Deviations: (a) GlassMenu rows are now its own Rows (same 48 dp, 12 dp paddings, 24 dp icon) instead of Material's
  DropdownMenuItem, whose 280 dp cap cut "Uložiť do Pozrieť neskôr" — every ⋯ menu can now be as wide as its longest
  line, as YouTube's. (b) The dialog's title field is drawn like YouTube's (name inside at the top, 2 dp white edge),
  not Material's OutlinedTextField (its label jumps onto the edge). (c) A card's long-press menu shows the two save rows
  only for YouTube videos while signed in; signed out the video page's bookmark leads to the sign-in.
  (d) "Zobraziť" closes the player page to the corner (PlayerPage.close + the stage page's onLeave) and opens Vy's
  playlist page.
- Pictures (ours next to YouTube's): 15-ours-save-sheet.png (card top 1081 px vs 1088, rows/pill/bottom within 3 px),
  15-ours-message.png, 15-ours-new-playlist.png, 15-ours-visibility.png, 15-ours-card-menu.png.
- Not done here (Opus's check): the frame-by-frame recording of tick → message (screenshots show the sheet gone and the
  message up at ~1 s and gone by ~4.4 s); a real save to Pozrieť neskôr (not allowed for this agent).

Checked by Opus 2026-12-21 on the phone (release build): sheet, dialog, visibility sheet and card menu match YouTube's
pictures; a real save to Pozrieť neskôr from our page: the message rises at the same frames as YouTube's (34–39 of 30 fps
vs 34–40) and is gone at 130 (YouTube 131); unticking keeps the sheet open, no message, as YouTube. Fix: the message cut
"Pozrieť nesk…" at the phone's large text; it is now one sentence over two lines that shrinks a little (down to 11 sp)
when it doesn't fit. Watch later checked in the YouTube app afterwards: 478 videos as before, Costa Rica not in it.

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

6 + 7 done 2026-12-21 (d7f1819 Opus subagent + Opus follow-up): pill text 12 sp (14 sp stood 44 px against YouTube's
36), shrink eased slow-in-slow-out (YouTube's widths per frame: 234,231,220,198,179,168,161,158,156,155). Tap timeline in
ours within 2 frames of YouTube's. REAL subscribe + unsubscribe of Jacob + Katie Schwarz from our page checked in the
YouTube app (user's go). Pill only under PlayerStageHost (not PlayerPageHost files from Stiahnuté/Hľadať, not PlayerActivity).
User checked on the phone 2026-12-21: subscribing, setting up downloads and cancelling all work.
User decided 2026-12-21: Zrušiť odber also stops the channel's download rules (toast "Odber zrušený, sťahovanie
zastavené"), only after YouTube confirmed the unsubscribe. In MainViewModel.setYtSubscribed (Opus), went into f7f2c62; checked on the phone 2026-12-21 with the user's go: a leftover Jacob + Katie rule was
stopped by Zrušiť odber (toast shown), re-subscribing offered "Sťahovať nové videá", left unsubscribed (YouTube app agrees).
Open for the user: plain bell vs YouTube's bell-off; the pill's download arrow next to the video's own download button.

## 14 (spec). Views, likes and date under the title; the list under a video opened alone
Measured 2026-12-21 (Opus; docs/yt-parity/14-lines-yt-yt-ours.png: YouTube Costa Rica, YouTube Denník N, ours Costa Rica).
YouTube's line: the channel's **handle** ("@JacobKatieSchwarz", white, Medium), then grey #AAAAAA "336m views", likes
("27 likes"), when ("4 hr ago"), separated by single spaces (handle to the rest ≈ 9 dp, as ours's 8 dp). Sizes, colours
and places are already the same as ours (title and line ±3 px). When the line is too long it fades and a white Medium
"more" stands at its right end (x 916–1035 of 1080); a line that fits has no "more". Ours: the channel's name and "Dnes"
(wrong: it is from 2018).
youtube.com's `next` (WEB, signed out is enough; with `hl: "sk"` the texts come in Slovak) gives all of it — checked for
LXb3EKWsInQ: `videoPrimaryInfoRenderer.viewCount.videoViewCountRenderer.shortViewCount` "336 mil. zhliadnutí",
`relativeDateText` "pred 8 rokmi", `videoOwnerRenderer.navigationEndpoint.browseEndpoint` {browseId "UCYq-…",
canonicalBaseUrl "/@JacobKatieSchwarz"}, `videoOwnerRenderer.thumbnail` (picture), the like button's
`likeButtonViewModel…defaultButtonViewModel.buttonViewModel.title` "1,1 mil.", and 20 related `lockupViewModel`s.

Build exactly this:
1. `YouTubeLists.ask` gets `hl: String = "en"`; `suspend fun watchFacts(videoId): YtWatchFacts` asks `next` with
   `mapOf("videoId" to id)`, `hl = "sk"`, own = signed in (`YouTubeAccount.isSignedIn.value`), and reads (pure
   `internal fun watchFactsIn(answer): YtWatchFacts`): `handle` ("@…" from canonicalBaseUrl, null if it isn't "/@…"),
   `channelId`, `avatar` (largest thumbnail), `views` (shortViewCount), `likes` (the title above; null when blank or not a
   number-like text), `ago` (relativeDateText simpleText), `related: List<FoundVideo>` (`videosIn(answer)` without Shorts).
   Kept in memory per video id (a small LRU of 30), asked once per id; a failure is logged at debug and gives null.
2. WatchFacts / WatchHeader, for YouTube videos only: `produceState` of `watchFacts` for the playing item's id. When it
   lands: the white part is `handle` (else `name` as now); the grey part is
   `listOfNotNull(views, likes?.let { "$it páči sa mi" }, ago).joinToString(" ")`, replacing `facts.line` (the old line
   stays until it lands, then the text changes in place with `Motion.change()` crossfade — the row's height must not
   change). `channelId`/`avatar` from it also feed the picture (after the ones WatchFacts already has) and issue 6's
   channel id (after EXTRA_CHANNEL_ID).
3. Overflow: when the grey text overflows (onTextLayout `hasVisualOverflow`), it fades as now and a white Medium "viac"
   (13 sp, same line) stands at the right end, 12 dp from the screen's edge, with 8 dp before it; tapping it does what
   tapping the title does (`onAbout`). No "viac" when the line fits.
4. WatchSheet.rememberWatchLists: a YouTube video playing alone (queue size 1, not in `Playback.found`) whose watchFacts
   have related videos: "Všetko" = those videos (as the found-list branch builds its cards, same picture rules, tapping
   one plays it with the related list as `found`, as `Playback.playFound` does). Until they land the list is as today.
5. Tests: `watchFactsIn` on a trimmed copy of the real answer (save it as a test resource: keep only the parts read),
   in Slovak; the joined grey text with and without likes.
Done when (Opus checks): tests green; clean release on the phone; our page of LXb3EKWsInQ opened by link reads
"@JacobKatieSchwarz 336 mil. zhliadnutí 1,1 mil. páči sa mi pred 8 rokmi" with the fade and "viac"; a short-line video
(a Denník N one from Odbery) shows no "viac"; under the link-opened video YouTube's related list (scroll 2 screens, every
card with a channel picture); the row's height doesn't change when the facts land (two screenshots 0.3 s and 3 s after
opening, title at the same y). Commit on feat/yt-parity.

14 done 2026-12-21 (f7f2c62 Sonnet; Opus compared ours with YouTube, docs/yt-parity/14-ours-b-late.png): handle, Slovak views/likes/date,
fade + "viac", related list under a link-opened video, row height unchanged when facts land. Deviations accepted: a
link-opened video counts as alone when `found` holds only it; newest videos fall back to the long view count; related
cards' Slovak dates ("pred 4 mes.") through WHEN. Open: Slovak lines almost always overflow (no "viac"-less case seen);
upcoming/live filtering in `ofLockup` fixed by codes (user 2026-12-21): live = badgeStyle LIVE (seen in sk and en), a VIDEO card with
neither a length nor LIVE hasn't started and is skipped (no real premiere found to read its code; 0 of 684 real video cards dropped); line-to-buttons gap 5 dp more
than YouTube's (older).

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

### 16 (spec, Opus 2026-12-21)
Measured again (gap checker `glow`, run 20261221-203411, Costa Rica video both sides; 16-glow-yt-ours.png):
| | YouTube | ours (player/Backlight.kt) |
|---|---|---|
| new colour from the picture | every ~0.57 s (11.4 per 10 s) | every 10 s (`FRAME_EVERY_MS` 10 000) |
| one change | ~250 ms, in even steps (linear) | 533–900 ms (`CHANGE_MS` 900, linear) |
| follows the picture | yes (0.83) | no (−0.02) |
| reach under the picture | ~480 dp, nearly even, then fading (falloff 1.0 1.0 1.0 1.0 1.0 0.77 0.73 0.82 1.0) | ~90 dp, falling off at once (1.0 … 0.43) |
| strength / lightness (earlier run) | 0.83 of the picture's colour / 0.39 | 0.46 / 0.21 |
| above the picture (status bar) | tinted | (check) |
To do in player/Backlight.kt (and where its constants are used): take a new frame every 570 ms (`FRAME_EVERY_MS`), blend
each change linearly in 250 ms (`CHANGE_MS`); a change that comes while one is running starts from where the glow is now (no
jump); reach ~480 dp under the picture, even for most of it and fading at the end (`UNDER` and the curve in `Glow.of`);
strength and lightness up to YouTube's (`SHEET_STRENGTH`, `SHEET_COLOUR` / the colour curve); tint above the picture as YouTube.
Taking a frame twice a second must stay cheap (the frame is already scaled to 32x18): measure on the release build that playback
doesn't drop frames (adb shell dumpsys gfxinfo com.ta3.downloader before/after).
Check: run `gap.py run glow` (cd .claude/skills/yt-gap; ~/.cache/ta3-flicker/venv/bin/python gap.py run glow): rate, fade,
follows and reach within 20 % of YouTube's; report its numbers.

### 16 (done, Sonnet 2026-12-21, not fully converged)
Changed in player/Backlight.kt: `FRAME_EVERY_MS` 10 000 → 570, `CHANGE_MS` 900 → 250, a change that arrives mid-blend starts from
the blended colour now (`Light.mix`), the loop no longer waits for the blend (`launch`, else period = 570 + 250), `Glow.SHEET_REACH`
122 → 480 dp, sheet curve (0 .17 .34 .57 .86 1 / 1 .86 .68 .43 .12 0) → (0 .55 .75 .9 1 / 1 .95 .6 .25 0), `SHEET_STRENGTH` 0.42 → 0.5,
`SHEET_COLOUR` 1.4 → 1.2. The glow under the picture on the page is the sheet's, so `UNDER`/`REACH` (cinema mode only) are unchanged.
GlowTest's blue-studio numbers updated (they were for the old strength). Gap checker `glow` (ours vs YouTube; YouTube itself varies
between runs: reach 237–480 dp, change 233–367 ms, 10–14 changes per 10 s), last run 20261221-211733:
rate 8.5 vs 12.8 per 10 s (every 0.60 vs 0.57 s; the run before 11.3 vs 13.7), fade 267 vs 267 ms, follows 0.72 vs 0.84, reach 424 vs 355 dp
(earlier runs 417–431 vs 237–480), above: tinted both. Not within 20 % in every run: colour strength (0.45–1.3 vs 0.82) and lightness
(0.28–0.66 vs 0.38) swing between runs with the video's position, so they could not be tuned; follows dropped to 0.45 once.
gfxinfo (Costa Rica playing 30 s on its page, release): before 1.21 % janky (23 of 1902), after 1.47–1.97 % (29–42 of ~2000–2140).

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

### 18 (spec, Opus 2026-12-21)
YouTube Home → You (18-yt-tab-switch-frames.png, 30 fps): the old page dims at once (one frame); the new page comes in
rising from ~35 dp below and fading in over ~6 frames (~200 ms), slowing at the end (its top line at 62, 48, 43, 41 px of
500 in frames 37, 39, 41, 43). Home → Shorts (12a): the page fades out over the Short in ~6 frames.
Ours: every tab change is one blend of 3–4 frames.
Corrected by Opus 2026-12-23 from the same frames (brightness of the old page's top area: 150, 18, 17, 17, then the new page
34, 53, 57, 57, 58): the old page is NOT taken away. It darkens in one frame to about 1/10 of its brightness and stays there,
dark, under the new page. The three dark frames before the new page shows are YouTube loading the You page: not copied, ours
is already built. The new page is fully opaque after ~3 frames (~100 ms) and its rise ends at ~200 ms.

To do, all in ui/DownloaderApp.kt (`Layer`, `Screens`); only a change of bottom-bar tab (`!sameTab`), never a page opened or
closed inside a tab, never when `covered` (the player's page is on top: that keeps `snap()`):
1. `Layer` gets two more states, read in the layer's `graphicsLayer`: `rise` (dp the layer is moved down, default 0) and
   `dim` (0..1, default 0). Dim is drawn as a black rectangle over the layer's content with alpha `0.9f * dim`
   (`drawWithContent { drawContent(); drawRect(Color.Black, alpha = 0.9f * dim) }`), inside the layer's own Box so it moves
   and fades with it.
2. A tab change (`!sameTab && !covered && !underOthers`), instead of `blended.go(1f)`:
   - `before.dim = 1f` at once, in the first frame of the change (no animation).
   - the new layer: `alpha` goes 0 → 1 in 100 ms with `Motion.Blend`, and `rise` goes 35.dp → 0 in 200 ms with
     `Motion.StandardDecelerate`, both starting in the same frame. Put the times in Motion.kt as `TAB_FADE = 100` and
     `TAB_RISE = 200` with a comment naming this issue and the measurement. `shown` must reach 1 only when both are done,
     as `settle()` and the other checks read it.
   - layers above the new one (`above`) still go to 0 as now.
   - when both are done, `settle(blended)` as now; reset `dim = 0f` and `rise = 0` on every layer in `settle`, so a layer
     that comes back later is neither dark nor low.
3. A change interrupted by another tab tap: the new change starts from where things are (the layer half risen keeps its
   `rise` and alpha and goes on to 1 or to 0; the dimmed one stays dim until the change ends). Never a frame where no page
   shows: the dimmed old page is always under the new one until the new one is fully opaque.
4. The Shorts tab (`underOthers`): unchanged in shape (the Short at once, the old page fading out over it), only its
   fade-out takes 200 ms (`TAB_RISE`) with `Motion.Blend`. No dim, no rise there.
5. Opening or closing a page inside a tab, the player, the Naživo grid from Domov's heading: exactly as now.
6. Added by Opus 2026-12-23 after the first build (6b5a6cb): a change interrupted by another tab tap.
   - A layer that is still coming in (its `tabIn` not finished) is never dimmed: it fades out to 0 in `TAB_FADE` with
     `Motion.Blend`, keeping its rise where it is. Only a page that was fully in (opaque) gets `dim = 1f`. (The first build
     dimmed the half-in Kanály and the whole screen went dark for a frame in Domov → Kanály → Stiahnuté.)
   - Back to the page that is dimmed under it (Domov → Kanály → Domov quickly): that page's `dim` goes 1 → 0 in `TAB_FADE`
     with `Motion.Blend`, no rise (it never moved), while the half-in layer fades out as above. Then `settle` as usual.
   - Check: recordings of Domov → Kanály → Stiahnuté and Domov → Kanály → Domov, second tap ~60 ms after the first
     (`input tap` twice in one `adb shell` with `sleep 0.06`): no frame darker overall than the dimmed old page with the
     incoming one on it, i.e. never a whole dark screen; strips `18-ours-fast-stiahnute-frames.png`, `18-ours-fast-back-frames.png`.

Check (the subagent does these and reports; Opus checks them after):
- Unit tests pass; clean release build (`./gradlew clean` first) installed on the phone (`ANDROID_SERIAL=1C211FDF6000D9`).
- Recordings at `--size 540x1200`, ffmpeg `fps=30`: Domov → Vy, Vy → Domov, Domov → Kanály, Domov → Shorts, and a fast
  Domov → Kanály → Stiahnuté (second tap before the first change ends). Save frame strips into docs/yt-parity as
  `18-ours-<from>-<to>-frames.png` (one frame per column, as 18-yt-tab-switch-frames.png).
- In each strip: the old page dark in the first changed frame, the new page opaque by the 4th, its top line settled by the
  7th; no frame where neither page shows (no plain background frame).
- No /flicker-check here (user, 2026-12-23): one flicker check at the very end of the tracker.
- Commit on feat/yt-parity, don't push. Anything this spec doesn't settle: stop and report, don't choose.

18 built 2026-12-23 (6b5a6cb + 73ac13c, Sonnet; Opus checked the strips): the old page dark in the first changed frame, the
new one opaque by the 3rd and settled by the 5th–6th, no frame without a page; Shorts' fade-out 6 frames; a second tap during a
change never darkens the screen (18-ours-fast-*.png). Known: Stiahnuté starts ~2 frames later than other tabs (its existing wait
for the player's page), left as is. Waiting for the user's look on the phone.

## 20. Bar, Kanály button and search on every page (user, 2026-12-23; spec Opus)
User's words: move Kanály next to search, add the live channels (to the bar), remove "Všetky" from the feed ("it just breaks the
UI"); a search button on every page, searching only that page: Stiahnuté only downloads, Shorts only Shorts. Answers the same day:
Kanály button only on Domov; Home's live card stays (only "Všetky" goes); Naživo, Vy and Kanály each search their own things.

### 20a (spec)
1. Bottom bar (`BottomNav` in ui/DownloaderApp.kt): Domov, Naživo, Shorts, Stiahnuté, Vy. Naživo takes Kanály's place (2nd),
   icons `YtIcons.Live` / `YtIcons.LiveOn` (they exist), label "Naživo", `Dest.NAZIVO`. `Dest.CHANNELS` stays a destination, not
   in the bar: while it (or anything opened inside it) is on screen, Domov is the lit tab, as Dest.NAZIVO lit Domov until now
   (that mapping moves from NAZIVO to CHANNELS). A tap on the lit Domov while in Kanály goes to Domov (TabAgain as now for Domov).
2. Domov's header (`HomeHeader` in ui/Home.kt): a Kanály `GlassIcon` just left of search, same size (48 dp), icon `YtIcons.Tv`
   (the old tab icon), description "Kanály"; tap = `vm.goTo(Dest.CHANNELS)`. Back from Kanály goes to Domov.
3. Home's live card (`HomeLiveCard`, ui/NazivoScreen.kt ~line 212): the "Všetky" link (`AllLink(onAll)`) is removed; the
   "Naživo" heading stays where it is, nothing else moves. Remove the now unused `onAll` parameter and its call site in Home.kt.
4. The Naživo page as a tab: no back arrow if it had one for coming from Domov; Back from it goes to Domov, as from other tabs.
   Its tab change uses issue 18's motion like the others (it is a bar tab now).
5. Everything else as now (Kanály's pages, the player, Shorts).
Check: release build (clean first) on the phone; screenshots of the bar on each tab, Domov's header, Home's live card; Domov →
Kanály button → a channel → Back → Back lands on Domov; tap Naživo tab, Back → Domov. Save into docs/yt-parity as `20a-*.png`.
Commit on feat/yt-parity, don't push, no /flicker-check.

20a built 2026-12-23 (d9bd285, Sonnet; Opus checked the screenshots 20a-*.png): bar, Kanály button, no "Všetky", Back paths as specced.

### 20b (spec)
1. `enum class SearchScope { ALL, YOUTUBE, DOWNLOADS, SHORTS, LIVE, VY, CHANNELS }` replaces `UiState.searchOnYouTube`;
   `goTo(Dest.SEARCH, scope)`. Back from a search returns to the page it was opened from, as it was (keep `searchFrom: Dest` in
   UiState; YOUTUBE keeps today's return to Kanály → YouTube). `screenOf`'s page key for SEARCH = the scope's name.
2. A search button (`GlassIcon(YtIcons.Search, …, size = 48.dp)`) on: Domov (ALL, as now), Naživo, Stiahnuté and Kanály at the
   right of their `LibraryTitle` row (left of the grid toggle where there is one), Vy (VY instead of YOUTUBE), Kanály → YouTube
   (YOUTUBE, as now), and the Shorts tab top-right over the Short, white like its other buttons (SHORTS).
3. `SearchScreen` with a scope other than ALL: no pills, its own placeholder, only its own results:
   - YOUTUBE: as now. Placeholder "Hľadať na YouTube".
   - DOWNLOADS: "Hľadať v stiahnutých". All downloaded files whose title or show matches (the same `files` rule, no `take(30)`),
     as the cards of the Stiahnuté page, newest first.
   - SHORTS: "Hľadať Shorts". New `YouTubeLists.searchShorts(query)`: innertube `search` (no sign-in) with
     `"params": "EgIQCQ=="` (YouTube's Shorts filter; checked by Opus 2026-12-23: ~20 `shortsLockupViewModel` per page plus a few
     ordinary videos), keeping only Shorts (`ofShort`), next pages by its continuation. Shown in two columns of Shorts tiles,
     reusing `ShortsBlock`'s tile (not its limit of 4); a tap opens `ShortsPage` on that Short with the found list after it.
   - LIVE: "Hľadať kanál alebo program". Channels from `TvGuide` whose name, programme now or next programme matches; shown as
     Naživo's `LiveCard`s; a tap = `Playback.playLive`.
   - VY: "Hľadať v histórii a playlistoch". Section "História": the same merged history the Vy history page shows (YouTube's +
     ours), filtered by title as that page's own field does; section "Playlisty": the user's playlists whose title matches, rows
     as on Vy; tap opens the playlist. Signed out: only our own history.
   - CHANNELS: "Hľadať reláciu". The shows part of today's search (`shows`, `jojShows`, `ta3Shows`), all of them, no "Relácie"
     heading needed; rows and taps as now.
   - Matching everywhere with `fold()` as now, from 2 letters.
4. Done: unit tests for `searchShorts` from a trimmed saved answer (no personal data), and for the scope's Back; release build on
   the phone; for each scope a screenshot with a query that finds something (`20b-<scope>.png`); Back from each returns to its page.
   Commit on feat/yt-parity, don't push, no /flicker-check. Anything not settled here: stop and report.

20b built 2026-12-23 (2f9305b, Sonnet; Opus checked 20b-*.png). Accepted deviations: search continuations read with
CONTINUATION_REQUEST_TYPE_SEARCH; Shorts found collected directly; Stiahnuté search also matches the show's name; a Short opened
from search plays the results from it on, no endless list; a playlist opened from Vy search goes Back to Vy, not to the search
(small, left); live results are full-width cards; title rows with a search button are a little taller.

### 20c (spec; user, 2026-12-23, after 20a: "live channels tab needs to be moved to top, in the bottom I only want 4 tabs")
1. Bottom bar: Domov, Shorts, Stiahnuté, Vy. Naživo leaves the bar.
2. Domov's header: Naživo `GlassIcon` (`YtIcons.Live`, description "Naživo", 48 dp), left of the Kanály icon: order
   Naživo · Kanály · search. Tap = `vm.goTo(Dest.NAZIVO)`. Only on Domov, as Kanály (the user chose Domov-only for Kanály).
3. While Naživo (or Kanály, as now) is on screen, Domov is the lit tab; a tap on the lit Domov goes to Domov; Back from
   Naživo goes to Domov. Naživo keeps its search button from 20b.
4. If 20b's code assumed Naživo is a bar tab anywhere, follow the above instead. Nothing else changes.
Check: release build on the phone; screenshots of the 4-tab bar and Domov's header (`20c-*.png`); Domov → Naživo icon →
Back → Domov; Naživo → tap Domov → Domov. Commit on feat/yt-parity, don't push, no /flicker-check.

20c built 2026-12-23 (50211ab, Sonnet; Opus checked 20c-*.png): 4 tabs, Naživo · Kanály · search on Domov, Domov lit in Naživo, Back to Domov.

## 22. Naživo · Kanály buttons on every page but Shorts (user, 2026-12-24; spec Opus)
User's words: "live channels and channels buttons only show when im on homepage i thought they would be showing on all pages and
have selected state". Asked where: every page but Shorts (Domov, Naživo, Kanály, Stiahnuté, Vy). This replaces 20a/20c's
"only on Domov".

1. New composable in ui/Glass.kt (next to `GlassIcon`): `PageButtons(current: Dest, onGo: (Dest) -> Unit)` = a Naživo
   `GlassIcon` then a Kanály `GlassIcon`, both 48 dp, as on Domov today. Lit = the open page's own button: on `Dest.NAZIVO` the
   Naživo icon is `YtIcons.LiveOn`, otherwise `YtIcons.Live`; on `Dest.CHANNELS` Kanály is `YtIcons.TvOn`, otherwise `YtIcons.Tv`.
   Same tint (Yt.Light) lit or not; the filled icon is the selected state, as the bottom bar does. Descriptions "Naživo" /
   "Kanály". Tap on the lit one does nothing; tap on the other = `onGo(dest)` (callers pass `vm.goTo(it)`).
2. Where, always in the order Naživo · Kanály · search, then that page's own buttons after search:
   - Domov (`HomeHeader`, ui/Home.kt): replace its two GlassIcons with `PageButtons(Dest.HOME, …)`; nothing else moves.
   - `LibraryTitle` (ui/Library.kt): new optional parameter `pages: Dest? = null`; when not null, `PageButtons(pages, …)` sits just
     left of the search button (onGo given as a second parameter `onPage: (Dest) -> Unit = {}`). Pass it on Naživo
     (NazivoScreen.kt:112, `Dest.NAZIVO`), Kanály (Library.kt:178, `Dest.CHANNELS`) and both Stiahnuté calls (DownloaderApp.kt
     ~1024 and ~1092, `Dest.DOWNLOADED`; thread `onPage` in the way `onSearch` already is). Not on Nastavenia.
   - Vy (VyScreen.kt ~191): `PageButtons(Dest.VY …)` just left of its search icon (whatever Vy's Dest is called); settings stays last.
   - Not on Shorts, not on pages opened inside Kanály (a channel, Kanály → YouTube), not in search.
3. Navigation as now: going to Naživo or Kanály from any page lights Domov in the bottom bar (existing mapping in DownloaderApp.kt
   ~105), Back from Naživo or Kanály goes to Domov as now; Naživo ⇄ Kanály switch directly with the header buttons. The switch
   between pages uses the motion the pages already have (issue 18); nothing new.
4. Title text on Naživo/Kanály/Stiahnuté keeps its weight(1f) and ellipsis; with three icons plus a grid toggle the row must not
   wrap. If any title gets cut on the phone, stop and report (don't shrink icons on your own).
Check: release build (clean) on the phone (ANDROID_SERIAL=1C211FDF6000D9); screenshots of the header on Domov, Naživo (Naživo lit),
Kanály (Kanály lit), Stiahnuté, Vy → docs/yt-parity/22-*.png; Stiahnuté → Naživo icon → Kanály icon → Back lands on Domov.
Commit on feat/yt-parity, don't push, no /flicker-check. Anything not settled here: stop and report.
22 built (Sonnet): PageButtons on Domov, Naživo, Kanály, Stiahnuté, Vy; checked on the phone, screenshots docs/yt-parity/22-*.png, Back from Stiahnuté → Naživo → Kanály lands on Domov, no title cut.

### 22b (spec; user, 2026-12-24, after 22: "many layout shifts now in that header … unify it to avoid things moving up and down")
Measured from 22-*.png: Domov's top row is 48 dp under the status bar (GlassHeader), LibraryTitle's row is ~60 dp (padding 6/4
+ 26 sp title), Vy's is 56 dp; and the grid toggle at the far right pushes Naživo · Kanály · search left on Naživo/Kanály.
1. One row everywhere: exactly `statusBarsPadding()` then a Row of `height(48.dp)`, `verticalAlignment = CenterVertically`,
   end padding 4 dp — the same as GlassHeader's top row on Domov (GlassHeader.kt ~line 84), which stays as it is. Change
   `LibraryTitle` (ui/Library.kt) to that: no top/bottom padding, title `fontSize = 22.sp` Bold (Vy's size), start padding 16 dp,
   `weight(1f)`, one line, ellipsis. Vy's header row (VyScreen.kt ~176): `height(48.dp)` instead of 56, rest as is.
2. The right end is the same on every page: `PageButtons` + search are always the LAST three, so they sit at the same x
   everywhere. A page's own buttons go LEFT of them: LibraryTitle's grid toggle moves before PageButtons (order: title ·
   grid toggle · Naživo · Kanály · search); Vy: Účet/Vy · settings · Naživo · Kanály · search. Domov unchanged.
   CHANGED by the user the same day: the page's own button is first from the right instead: title · Naživo · Kanály · search ·
   grid toggle; Vy: Účet/Vy · Naživo · Kanály · search · settings. The trio then sits one button further left on those pages.
3. Naživo's lit icon must read as selected as clearly as Kanály's filled TV: in YtIcons.kt change `LiveOn` to draw WAVES with
   `line = 2.6f` and the dot radius 2.6 (path "M14.6 12 A2.6 2.6 0 1 1 9.4 12 A2.6 2.6 0 1 1 14.6 12 Z" as solid). `Live` unchanged.
4. Nothing else moves: content under the header may start a few dp higher on Naživo/Kanály/Stiahnuté — that is expected. Stiahnuté's
   collapsing header (lift) keeps working with the new height (it measures `headerPx`).
Check: clean release build on the phone (ANDROID_SERIAL=1C211FDF6000D9). Full-res screenshots (1080 wide) of Domov, Naživo,
Kanály, Stiahnuté, Vy. Measure in each the vertical centre of the search icon and the x of the Naživo, Kanály and search icons
(e.g. by cropping or `uiautomator dump` bounds): all five must match within 3 px; report the numbers. Save
docs/yt-parity/22b-*.png (the top 300 px of each, full width). Also confirm: no buttons on Shorts, a channel page, or search;
tapping the lit icon does nothing. Commit on feat/yt-parity, don't push, no /flicker-check. Anything not settled: stop and report.
22b built (Sonnet), with the user's change to point 2 (own button LAST: title · Naživo · Kanály · search · grid; Vy … search · settings): search centre y=197 on all five pages; trio x 723/861/999 on Domov+Stiahnuté, 585/723/861 on Naživo/Kanály/Vy; screenshots docs/yt-parity/22b-*.png.

### 22c (spec; user, 2026-12-24, after 22b released: "i don't like that effect when we change tabs … make it smoother")
Recorded (Domov → Stiahnuté, 30 fps): issue 18's dim makes the whole screen, header included, nearly black for 2 frames, then
the new page rises 35 dp with its header. Against [no blank between views] and the header now being the same row everywhere.
This replaces 18's dim and changes its rise; everything else of 18 (Shorts tab, pages inside a tab, covered/player) stays.
1. No dim on a tab change: drop `before.dim = 1f` (DownloaderApp.kt `Layer.dim` and its draw can go; also `brighten`/the
   "come back to the dimmed page" path, which no longer exists). The old page stays fully visible, unchanged, under the new one
   until the new one is opaque; then `settle` as now.
2. The new page: alpha 0 → 1 in `Motion.TAB_FADE` = 150 ms (was 100) with `Motion.Blend`; rise 12 dp → 0 (`TAB_RISE_DP` = 12f,
   was 35) in `Motion.TAB_RISE` = 200 ms with `Motion.StandardDecelerate`. Update the Motion.kt comment (issue 22c, why).
3. The header row does not rise: provide the layer's current rise in px via a new CompositionLocal `LocalTabRise` (Float, default
   0) from `Layer`, and the three header rows translate by `-rise` in their `graphicsLayer`, so they stay at the same place
   while the content under them rises: GlassHeader's top row only (GlassHeader.kt ~84; not its pills row), `LibraryTitle`'s row,
   and Vy's header row. Their alpha still follows the layer (the new header fades in over the old one; the shared Naživo ·
   Kanály · search icons are identical in both, so they look still).
4. Reserve the page's own-button slot so the trio is at the same x on every page: on Domov (`HomeHeader`) and Stiahnuté (both
   `LibraryTitle` calls; e.g. a `LibraryTitle` parameter `reserveEnd: Boolean`) an empty `Spacer(Modifier.size(48.dp))` after
   search. Then Naživo/Kanály/search x must be 585/723/861 px on all five pages.
5. Interrupted change (another tab tap during one): a layer still coming in fades out to 0 in TAB_FADE keeping its rise (as now);
   the page under it is never dark now; never a frame without a page.
Check: clean release build on the phone (ANDROID_SERIAL=1C211FDF6000D9). Recordings at --size 540x1200, frames at 30 fps, of
Domov → Stiahnuté, Stiahnuté → Vy, Vy → Domov, Domov → Shorts, and a fast Domov → Stiahnuté → Vy (second tap ~60 ms after the
first). Save strips docs/yt-parity/22c-<from>-<to>-frames.png. Report per strip: (a) mean brightness of the content area
(below y=200 of 1200) per frame — no frame may be darker than both the old and new page's own (no dip); (b) the header row
(y 60–110 of 1200) of the trio's crop must not move vertically between frames; (c) the x of the trio from `uiautomator dump`
on all five pages. Unit tests pass. Commit on feat/yt-parity, don't push, no /flicker-check. Anything not settled: stop and report.
22c built (Sonnet): no dim, 150 ms fade + 12 dp rise, header rows counter-rise via LocalTabRise, own-button slot reserved; trio x 585/723/861 y 197 on all five pages; strips docs/yt-parity/22c-*.png.

## 21. Watched in the app = in the YouTube account's history (user, 2026-12-23)
User: "when I use YouTube I should see what I watch in my history". Decided the same day: report each watch to the user's
YouTube account with the sign-in, as the YouTube app does (history on every device, red watched line, recommendations);
Shorts and live videos too. This changes the rule of 2026-12-18 ("playback stays signed out") for this report only: the video
and its streams are still looked up and played signed out; the sign-in is used only for the watch report.
Research first (Opus, on the phone, once the phone is free): yt-dlp's `--mark-watched` pings the player answer's
`playbackTracking.videostatsPlaybackUrl` (with `ver=2`, a random 16-character `cpn`) with the account's cookies. To find out:
whether the tracking URL from a signed-out look-up counts when pinged with the cookies, or a signed-in `player` request is
needed just for those URLs; whether `videostatsWatchtimeUrl` pings are needed for the resume point / red line; how Shorts and
live are reported. Test with one public video on the user's account (allowed: it is what the feature does) and check its
History in the YouTube app. Then the spec.

### 21 (spec, Opus 2026-12-23)
Found by Opus from the Mac, signed out, video LXb3EKWsInQ: innertube `player` with the IOS client (clientVersion 20.10.4,
deviceMake Apple, deviceModel iPhone16,2, osName iPhone, osVersion 18.3.2.22D82, User-Agent
`com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)`) answers OK with `playbackTracking`:
`videostatsPlaybackUrl` and `videostatsWatchtimeUrl` (s.youtube.com/api/stats/…, params cl, docid, ei, el, fexp, len, ns, of,
plid, vm). The ANDROID client does too; WEB, TVHTML5 and ANDROID_VR refuse signed out. Not known yet: whether YouTube puts the
watch into the account when these are pinged with the sign-in. So step 1 proves it before the rest is built.

1. New `YouTubeWatch.kt` (object), only while `YouTubeAccount.isSignedIn`; every failure is logged (status code only, never a
   URL, cookie or header) and ignored, it never affects playback.
   - `tracking(videoId)`: the `player` request above, signed OUT (no cookies, no auth headers); the two base URLs, kept per video
     for the time it plays.
   - A watch has one `cpn`: 16 characters, each `ALPHABET[random(0..255) and 63]` with ALPHABET =
     `abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_` (as yt-dlp's `_mark_watched`).
   - `started`: once, after the video has really played 1 s: GET playback URL + `&ver=2&cpn=<cpn>&cmt=<position s>`.
   - Watch time: GET watchtime URL + `&ver=2&cpn=<cpn>&cmt=<pos s>&st=<segment start s>&et=<pos s>` every 30 s while playing,
     and when it pauses, stops, ends or changes video (segment = the stretch played since the last report).
   - Both with `YouTubeAccount.headers()` (Cookie + authorization), to s.youtube.com only.
2. Step 1, the proof (do this first, before wiring everything): wire it for a video played on the video page
   (PlaybackService's player, YouTube items only), release build on the phone, play https://youtu.be/LXb3EKWsInQ through the
   app's link handling (`am start -a android.intent.action.VIEW -d <link> com.ta3.downloader`) for 70 s with sound off, pause,
   wait 2 min, then read the account's history with the app's own `YouTubeLists.history()` (Vy → História on the phone): the
   video must be there today, with a `seen` percent. If it is not there after 5 min: STOP and report what was sent and answered
   (status codes); do not try a signed-in `player` request or anything else, that is for Opus and the user to decide.
3. Only if step 1 works: also the Shorts page (player/Shorts.kt, each Short's own player: reported when it plays 1 s, watch time
   when it leaves), live YouTube videos (same as videos; `cmt` = seconds since it started playing), the full-screen and corner
   players (they are the same PlaybackService player). NOT card previews in lists, NOT Slovak broadcasters' videos, NOT
   downloaded files played from Stiahnuté unless they are YouTube videos (then yes, same as online).
4. Check: unit test for the cpn and the URL building (params added, nothing lost from the base URL); phone: one Short swiped to
   and watched 10 s shows in History too (Vy history, Shorts chip). Screenshot `21-vy-history.png`. Commit on feat/yt-parity,
   don't push, no /flicker-check. Anything not settled here: stop and report.

21, attempt 1 failed (2026-12-23): the signed-out IOS tracking URLs pinged with the sign-in answer 204, but the watch never
reached the account (checked in the official YouTube app's History, 6 min after; Vy's História showed it only from the app's
own local history, which it merges). a18b8a0 reverted in 5195f2e. User chose (same day) to try a signed-in look-up, used only
to get the tracking URLs; the video still streams signed out.

### 21, attempt 2 (spec)
1. Bring back a18b8a0's code (`git revert 5195f2e`), then change only `YouTubeWatch.tracking(videoId)`: the `player` request
   WITH the sign-in, through the same path YouTubeLists uses for the user's own lists (`YouTubeAccount.headers()`, youtube.com,
   `ask(..., own = true)` or the same headers), body `{"videoId": id}` plus the client context. Try these clients in this order and
   use the first whose answer has `playbackTracking.videostatsPlaybackUrl`: WEB (as YouTubeLists' CLIENT), MWEB
   (2.20261218.00.00), TVHTML5 (7.20250120.19.00). Log per client only: playability status and whether tracking came.
   The streams in that answer are never used. The pings stay as in a18b8a0 (sign-in headers, s.youtube.com) but with the
   User-Agent of the client that gave the URLs.
2. Proof: a fresh public video not in the history (check in the OFFICIAL YouTube app's History first, read-only), played via
   `am start` link for 70 s from the start, volume 0, paused. After 6 min open the official YouTube app → You → History,
   read-only: the video must be under Today. If it isn't: also check once more at 15 min; still not there: stop, report, revert.
3. If it is there: report only, stop (Opus decides step 3 from attempt 1's spec).

21, attempt 2 WORKED (2026-12-23, 8e68e28 + 9b4c7cd): signed-in WEB `player` look-up for the tracking URLs only, pings with
the sign-in: fresh video 3Vtfr3Q55i0 at the top of Today in the OFFICIAL YouTube app's History 6.5 min later, red line ~10%
for 5.3% played (YouTube's rounding, accepted). Next: step 3 + 4 of the first 21 spec (Shorts, live, other players), verified
in the official app's History.

21 steps 3–4 done (f2bf262, Sonnet; Opus checked 21-yt-history-short.png): Shorts page, live and downloaded YouTube files
reported; the live video (LIVE badge) and Shorts-page clips reached the official History. Not seen: a ≤60 s Short under the
official Shorts chip (the clips played were 1–2 min, YouTube files those as videos); a downloaded file from Stiahnuté not tried.
Test entries left in the user's real History: Costa Rica, Bratislava, Prague walks, Earth live, a few Shorts, TA3 "V politike".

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

## 23. Shorts tab signed out, and the logo's red (spec, Opus 2026-12-24)
### 23a. Shorts without a sign-in
Now: `ShortsTab` (player/Shorts.kt) takes its first Short from YouTube's Home feed, which is read with the sign-in only, so signed out
it always shows "Shorts sa nepodarilo načítať". Measured from the Mac, signed out, 2026-12-24: what youtube.com/shorts itself asks,
`reel/reel_item_watch` with `inputType = "REEL_WATCH_INPUT_TYPE_SEEDLESS"`, `params = "CA8%3D"`, `disablePlayerResponse = true`, answers a
Short to start on at `replacementEndpoint.reelWatchEndpoint.videoId` and at `sequenceContinuation` a token that `reel/reel_watch_sequence`
(`YouTubeLists.shortsAfter`) takes as its `sequenceParams` (8 entries came, with a next token).
To do:
1. YouTubeLists.kt: `suspend fun shortsStart(): FoundVideo` = `ask("reel/reel_item_watch", those three, own = false)` read by
   `internal fun shortsStartIn(answer: JsonElement): FoundVideo?`; null (no videoId or no token) → `java.io.IOException("YouTube gave no Short to start on")`.
   The FoundVideo is built as `shortsIn` builds an entry without a title (same Episode, `short = true`, `tall` = `https://i.ytimg.com/vi/$id/oar2.jpg`:
   the answer's own picture is a frame0 and is not used), with `sequence = sequenceContinuation`. Share that construction with
   `shortsIn` in one private function, don't copy it. The title comes from the player's look-up, as for the endless list's others.
2. MainViewModel.kt: state `ytShortsStart: FoundResults = FoundResults()`; `fun loadYtShortsStart(again: Boolean = false)`: nothing when its job runs,
   or when it has a video and not `again`; sets loading, then `videos = listOf(short)`, or `error = whyNot(e)` (CancellationException rethrown).
3. `ShortsTab`: `signedIn` from `YouTubeAccount.isSignedIn`. Signed in: exactly as now. Signed out: loads and shows `ytShortsStart` in place
   of the Home feed (first Short, spinner, error, "Skúsiť znova" → `loadYtShortsStart(again = true)`). `first` is remembered with `signedIn` as a
   key too, so signing in or out picks a new one. `LaunchedEffect(shown)` gets `signedIn` as a key too.
4. DownloaderApp.kt's read at app start: signed in as now; signed out `loadYtShortsStart()` instead of the Home feed.
5. Unit test in YouTubeListsTest: `shortsStartIn` on a small hand-made JSON (id, sequence, short, blank title) and null without the token.
### 23b. The logo's red
`app/src/main/res/drawable-nodpi/logo_youtube.png` (222x76, RGB, on #0F0F0F) has the red #EA333D; YouTube's is #FF0033. Recolour the
file in place, same size and format: only pixels where R − max(G, B) > 25 change. For those, write the pixel as a mix of the old red
(234,51,61) with #0F0F0F or with white (whichever fits with the smaller error; share t by least squares, clamped 0–1) and rebuild it
with (255,0,51) and the same t. Python: `~/.cache/ta3-flicker/venv/bin/python` (Pillow or cv2).
### Check
Unit tests green, release build compiles. Most common red in the PNG is exactly (255,0,51), no (234,51,61) left, white and
background pixel counts unchanged. On the phone (Opus): a signed-out copy of the app (`-PappId=com.ta3.downloader.copy`, the
user's own app and sign-in untouched) opens Shorts and swipes through 10 of them; signed in works as before; the logo looked at.

23 built 2026-12-24 (70087fc). Opus on the phone with a signed-out copy: the app crashed at launch when nobody is signed in to YouTube
(there since issue 15, 2026-12-21, so released too): `forgetYtLists` ran from init before its maps were made; fixed in 8744026. The tab
itself still showed the error: `ShortsTab` took only Shorts nested under videos; fixed after it. To check again on the phone.

User's answers 2026-12-24: Viac has only Rebríčky and Hry; the pill's bell stays plain; a channel that downloads shows a filled bell
in its pill in place of the arrow; logo and splash skipped for now.

All measured 2026-12-24 on the phone (1080x2400, density 460 = 2.875 px/dp, font scale 1.5), pictures docs/yt-parity/24-yt-*.png, 3b-yt-*.png.

## 8 (spec, Opus 2026-12-24). Dots on Odbery's channels, filled bell in the pill
1. YouTubeLists.kt: `suspend fun guideChannels(): List<Pair<String, Boolean>>` = `ask("guide", emptyMap(), own = true)` read by
   `internal fun guideChannelsIn(answer)`: every `guideEntryRenderer` (also those inside the collapsed "show more" entries) whose
   `navigationEndpoint.browseEndpoint.browseId` starts with "UC", in order, once each, with true when `presentationStyle` is
   `GUIDE_ENTRY_PRESENTATION_STYLE_NEW_CONTENT`. The user's own channel or others not followed do no harm: only ids are used below.
2. MainViewModel: state `ytNew: Set<String> = emptySet()` (channel ids with new videos) and `ytGuideOrder: List<String> = emptyList()`;
   `fun loadYtNew()` reads the guide, at most once in 5 minutes, nothing while its job runs, signed in only; a failure is silent
   (the row stays without dots). Called where `loadYtSubscriptions()` is called in ui/YouTubeHome.kt and ui/VyScreen.kt.
   Cleared in `forgetYtLists`; anything it touches there must be declared above `init` (see issue 23's crash).
3. `FollowedRow` (ui/YouTubeHome.kt) gets `fresh: Set<String>` and `order: List<String>`: the channels the guide lists come first in its
   order (YouTube's row does so), the rest after them as now. Picture 56 dp (was 52; YouTube 161 px). On a channel in `fresh`: a
   dot 11 dp, #3EA6FF, its middle 8 dp in from the picture's right edge and 8 dp up from its bottom edge, with a 2 dp ring around it
   in the page's colour (Yt.Page). The dot has the content description "Nové videá". It appears with `Motion.fadeIn`-like fade, moves nothing.
4. `AllLink`'s colour: #3EA6FF (YouTube's measured), if the theme's primary isn't already that.
5. player/WatchPage.kt `YtSubscribePill`: `downloads` → `YtIcons.BellOn` in place of `YtIcons.Download`; its KDoc says so.
6. Unit test: `guideChannelsIn` on a small hand-made JSON (two channels, one new, one entry that isn't a channel, one inside
   `guideCollapsibleEntryRenderer.expandableItems`).

## 12b (spec, Opus 2026-12-24). Notifications: bell, count, page
youtube.com signed in gives: `notification/get_unseen_count` → `updateNotificationsUnseenCountAction.unseenCount` (0 for the user now);
`notification/get_notification_menu` with `notificationsMenuRequestType = NOTIFICATIONS_MENU_REQUEST_TYPE_INBOX` → `notificationRenderer`s:
`thumbnail` (channel), `videoThumbnail`, `shortMessage` ("Aktuality.sk uploaded: Title", English in Slovak too), `sentTimeText`
("pred 5 dňami"), `read`, `navigationEndpoint` with `watchEndpoint.videoId` or `reelWatchEndpoint.videoId`, `notificationId`.
1. YouTubeLists.kt: `data class YtNotice(id, who: String?, text, ago, avatar, picture, read, video: String?, short: Boolean)`;
   `unseenNotices(): Int`, `notices(): List<YtNotice>` with pure readers `unseenIn`, `noticesIn` (asked with hl = "sk"). `shortMessage`
   matching `^(.+?) uploaded: (.+)$` → who + text "Nové video: Title"; else who null, text whole. A list with a
   `continuationItemRenderer` isn't read on (one page is enough).
2. MainViewModel: state `ytUnseen: Int = 0`, `ytNotices: YtNotices(list, loading, error)`; `loadYtUnseen()` at most every 30 min
   (YouTube's own `timeoutMs`), silent on failure; `loadYtNotices(again)`; opening the page sets `ytUnseen` to 0. Cleared in
   `forgetYtLists`, maps and jobs it touches declared above `init`.
3. ui/YouTubeHome.kt header: `GlassIcon(YtIcons.Bell, "Upozornenia", size = 48.dp)` directly left of the search, signed in only. With
   `ytUnseen > 0` a badge at the bell's top right: #FF0033 pill, 16 dp high, at least 16 dp wide, white 10 sp Medium number,
   "9+" over 9 (YouTube's couldn't be measured: the user has 0). It fades in, nothing moves.
4. Page `VyPage.NOTICES` (ui/VyScreen.kt, `VyPageOf("Upozornenia", …)`) opened from the bell **over Kanály → YouTube**: state `vyFrom: Dest?` like
   `settingsFrom`; `openVyPage(page, from: Dest? = null)`; `backOf`: on a Vy page with `vyFrom` set, back returns to that Dest with
   `vyPage` and `vyFrom` null (openChannel untouched, so the YouTube page is as it was). The bottom bar lights what it lights on `vyFrom`.
   Any other way of changing the Dest or Vy page clears `vyFrom`.
5. Rows, as YouTube's: unread dot 4 dp #3EA6FF at 6 dp from the left; channel picture 36 dp at 20 dp; text from 73 dp: who 16 sp Bold
   Yt.Light 1 line, text 16 sp Yt.Light 2 lines ellipsis, ago 14 sp Yt.Grey; picture 115 dp wide 16:9, corners 8 dp, its right edge 30 dp
   from the screen's; line height 24 dp-ish as the app's cards have; 12 dp above and below. Headings 16 sp Yt.Grey, 16 dp from the left:
   "Dnes" (sekund/min/hod in `ago`), "Tento týždeň" (deň/dňami/dní, up to 7: YouTube has "10 days ago" under Older), "Staršie" (the rest); only those that have rows.
   Loading: three ghost rows in the same places; empty: Empty("Žiadne upozornenia", "YouTube vám zatiaľ nič neposlal."); error: Empty with retry.
   Pull to refresh as the other lists.
6. Tap: a Short opens in the Shorts player as a search's Short does, a video plays with `Playback.playFound`; a row without a video does
   nothing. The app sends YouTube nothing about it (no `record_interactions`): the unread dot stays till YouTube says otherwise.
   Not built: ⋯, Mentions, "Turn on notifications".
7. Unit tests for `unseenIn`, `noticesIn` (a video, a Short, one without " uploaded: ") and the headings' function.

## 3b (spec, Opus 2026-12-24). Viac with Rebríčky and Hry
YouTube: "More" is the last chip; chosen, the list under the chips is replaced by rows 48 dp high: icon 24 dp at 16 dp, text at 54 dp,
16 sp Medium Yt.Light. Its pages open over it with a back arrow.
1. `YtView` gets MORE ("Viac"), always last, shown signed in; it has no feed (`feed: YtFeed?`; everything that reads the feed skips it). Its
   list: rows "Rebríčky" (new `YtIcons.Trend`: "M3.4 17.4 L9.2 11.4 L13 15 L20.4 7.4 M15.4 7.2 H20.6 V12.4") and "Hry" (new `YtIcons.Game`: a heart-like
   pad: "M12 20 L4.4 14.6 C3.6 14 3.2 13.2 3.2 12.2 V8.4 C3.2 7.2 4.2 6.2 5.4 6.2 H8.6 L12 8.4 L15.4 6.2 H18.6 C19.8 6.2 20.8 7.2 20.8 8.4 V12.2 C20.8 13.2 20.4 14 19.6 14.6 Z
   M7.8 9.6 V13 M6.1 11.3 H9.5 M15 11.3 H15.1 M17.4 11.3 H17.5"). Pull to refresh does nothing there.
2. `VyPage.CHARTS`, `VyPage.GAMING`, opened with `from = Dest.CHANNELS` (12b's `vyFrom`). A playlist opened from the charts: state
   `vyUnder: String?`, the Vy page under it; back goes to it first. Cleared like `vyFrom`.
3. **Rebríčky** (title "Rebríčky"), two pills "Hudba" and "Hype" as the history page's chips:
   - Hudba: heading "Denné rebríčky" with "Najlepšie hudobné videá dňa" (PL4fGSI1pDJn6t3TXLGiiJdD-sZbrG3tG0); heading "Týždenné rebríčky" with
     "100 naj skladieb na svete" (PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i), "100 najlepších hudobných videí" (PL4fGSI1pDJn5kI81J1fYWK5eZRl1zJ5kM). They are YouTube's
     own playlists, kept in one list `YtCharts` in YouTubeLists.kt. Shown with `PlaylistRow` (owner "YouTube Charts"), picture = the
     first video's once `loadYtPlaylist(id)` has read it (read when the page opens); tap opens `VyPage.LIST + id`, whose title falls back to
     `YtCharts` when it isn't among the user's playlists.
   - Hype: `browse FEhype_leaderboard`: `shelfRenderer`s, each a category with `gridVideoRenderer`s in the order of their rank. A second
     row of pills has the shelves' titles, the first chosen; the videos under it as `foundList` cards. (YouTube's big rank numbers: left out.)
4. **Hry** (title "Hry"): `browse FEgaming_destination`: all `videoCardRenderer`, `gridVideoRenderer` and Shorts blocks in page order as one
   `foundList`. The rows of games on air (`gameCardRenderer`) and YouTube Playables are left out: skip a `horizontalCardListRenderer` that has no video cards.
5. Reading: `videosIn` gets `cards: Boolean = false`; only with it are `videoCardRenderer` (title, bylineText + its channel id, metadataText
   "110 tis. zhliadnutí · pred 4 dňami", lengthText, live by the overlay's style code) and `gridVideoRenderer` read, through one shared function;
   every other list stays exactly as it is. Asked with hl = "sk", signed in when signed in. State and loading as `ytPlaylistVideos` has them.
6. Unit tests: both renderers on small hand-made JSON, `cards = false` leaves them out, the Hype shelves' titles and order.

Check for 8, 12b, 3b (subagent): `./gradlew compileReleaseKotlin testDebugUnitTest` green (no release APK: Opus builds one per batch). Opus: phone
screenshots of each state beside YouTube's, taps and back, then the gap checker's flows; flicker check once at the very end.

## 24 (spec, Opus 2026-12-24). Filters over Knižnica
Measured on the phone (docs/yt-parity/24-yt-library-filters.png): under "Library", chips **Recent ⌄ · Playlists · Music**. Chips 32 dp high, corners 8 dp,
8 dp apart, 16 dp from the left, ground #272727, words 14 sp Medium #F1F1F1; a chosen one #F1F1F1 with #0F0F0F words. "Recent" is never
lit; it carries the order's name and a down chevron and opens a sheet with Recent / A-Z / Z–A, a check before the chosen one, 48 dp rows,
words 54 dp + the sheet's margin in. A-Z sorts everything, Watch Later and Liked too. Music lists only the playlists YouTube takes for
music. youtube.com's answer to `FEplaylist_aggregation` has the same chips: `chipBarViewModel.chips[].chipViewModel` (`text` "Playlists", "Music", "Owned",
"Saved") with `tapCommand…browseEndpoint.params`, which read the same browseId with that filter.
1. YouTubeLists.kt: `playlists()` also gives the filters' params by `text` (as `chips` does for Home); `suspend fun musicPlaylists(): List<YtPlaylist>` reads
   `browseId = FEplaylist_aggregation` + `params` of "Music" (reading the plain list first when they aren't known; no such chip → empty list), paged as `playlists()`.
   Pure reader `playlistFiltersIn(answer): Map<String, String>`.
2. MainViewModel: `YtPlaylists` gets `music: List<YtPlaylist>?` (null = not read), `musicLoading`, `musicError`; `loadYtMusicPlaylists(again)` when Hudba is
   first chosen; whatever drops or re-reads the playlists (pull down, a new playlist, a save) drops `music` too.
3. ui/VyScreen.kt, item under `RowHeading("Knižnica")`: the chips "Nedávne ⌄", "Playlisty", "Hudba", as measured (a private `LibraryChip`; colours change with
   `Motion.change()`). One of Playlisty/Hudba at a time; tapping the chosen one turns it off. Playlisty shows the same list as none (all of
   Knižnica is playlists here, as on YouTube for the user). Order and filter `rememberSaveable`.
   The sheet: `YtSheet` with rows "Nedávne", "A – Z", "Z – A" (`YtIcons.Check` before the chosen one, the others indented the same).
   Nedávne = `playlistOrder` as now; A – Z / Z – A = by title with a Slovak `Collator`, everything mixed.
   Hudba: loading → two ghost rows the size of `PlaylistRow`; empty → `VyNothing("Žiadne hudobné playlisty")`; error → `Empty` with retry.
4. The chips and heading stay where they are when the list gets shorter or longer: the page must not jump (YouTube's does, when scrolled to the end; ours
   only where the list is too short to scroll that far). Rows change with `Modifier.animateItem()`.
5. Tests: `playlistFiltersIn` on hand-made JSON; the order function for the three orders with Slovak letters (Č after C, Š after S).
Check as for 8, 12b, 3b.

## 26 (spec, Opus 2026-12-24). Splash as YouTube's, in blue
User: "exactly same like youtube only change color to blue"; the whole animation is played although our page is ready sooner (about 0.7 s later than
now; user's choice). Measured from two cold starts recorded at 90 fps (docs/yt-parity/26-yt-start-frames.png, 26-yt-start-flatten.png; ours before:
26-ours-before.png), px on 1080x2400 at 2.875 px/dp. Everything is centred on the screen's middle (540, 1200).
Colours: ground #0F0F0F; the mark and the line's filling **#3B82F6** (YouTube's #FF0033); triangle white; line #CACACA.
**Part 1, Android's own splash** (API 31+): the still mark 139 x 96 dp in the middle, no word. At the end it fades out in 120 ms, linear; the ground stays.
**Part 2, drawn by the app**, from the moment the mark is gone (t = 0), values between the rows linear:
| t ms | shape | left–right px | height px | triangle left, w x h px | alpha of all | shape's colour |
|---|---|---|---|---|---|---|
| 0 | box | 402–679 | 189 | 494, 67 x 78 | .36 | blue |
| 33 | box | 398–681 | 165 | 476, 68 x 78 | .43 | blue mixed 50 % with white |
| 67 | box | 390–689 | 100 | 442, 66 x 76 | .53 | blue mixed 80 % with white |
| 100 | line | 380–722 | 11 | 380, 44 x 54 | .71 | #CACACA |
| 133 | line | 325–776 | 11 | 325, 42 x 49 | .80 | #CACACA |
| 167 | line | 294–798 | 11 | 294, 42 x 49 | .90 | #CACACA |
| 200 | line | 275–813 | 11 | 275, 42 x 49 | 1 | #CACACA |
| 233 | line | 261–824 | 11 | 261 | 1 | |
| 267 | line | 252–832 | 11 | 252 | 1 | |
| 300 | line | 245–838 | 11 | 245 | 1 | |
| 333 | line | 240–842 | 11 | 240 | 1 | |
| 367 | line | 237–846 | 11 | 237 | 1 | |
| 400 | line | 235–848 | 11 | 235 | 1 | |
| 433 on | line | 234–849 | 11 | 234 | 1 | |
Left–right is the whole drawing's, triangle included. Up to 133 ms the line begins at the triangle's right tip (joined); from 167 ms the line itself begins at
x 344 (167), 332 (200), 324 (233), 318 (267), 314 (300), 310 (333), 308 (367), 306 (400 on): a gap opens after the triangle.
Its blue filling goes from the line's begin to x 345 (167), 339 (200), 337 (233), 343 (267), 351 (300), 367 (333), 387 (367), 413 (400), 447 (433), 487 (467), 533 (500), 585 (533),
645 (567), 709 (600), 775 (633), 835 (667), 849 (700). Square ends. Between 67 and 100 ms the box turns into the line: height and ends go on linearly, corners shrink with it.
At t = 700 ms the page is there in the next frame, uncovered at once, no fade (as YouTube).
Mark's shape in a 139 x 96 box (part 2 scales this same path to the table's width and height; the triangle is drawn on its own):
`M69.5 0 C100 0 118 1 124 2.5 C131 4.5 134.5 8 136.5 15 C138.2 22 139 34 139 48 C139 62 138.2 74 136.5 81 C134.5 88 131 91.5 124 93.5 C118 95 100 96 69.5 96 C39 96 21 95 15 93.5
C8 91.5 4.5 88 2.5 81 C0.8 74 0 62 0 48 C0 34 0.8 22 2.5 15 C4.5 8 8 4.5 15 2.5 C21 1 39 0 69.5 0 Z`, triangle `M56 27 L90.5 48.2 L56 69.3 Z`.
Build:
1. `res/drawable/splash_mark.xml`: vector 288 x 288 dp, viewport 288, the mark centred (translate 74.5, 96). `values-v31/themes.xml`: `windowSplashScreenBackground` #0F0F0F,
   `windowSplashScreenAnimatedIcon` = it. `color/page` in values/themes.xml becomes #0F0F0F (Yt.Page), its comment kept true. The widgets' colours stay. No new library.
2. `ui/SplashLine.kt`: a plain `View` (not Compose, so that it draws while the page composes under it) with ground #0F0F0F that draws part 2 by a pure
   `internal fun splashAt(t: Float): SplashFrame` (px of the table, scaled by density / 2.875 round the view's middle), driven by a linear `ValueAnimator` 0–700 ms. It takes all
   touches while there. At the end it removes itself from its parent.
3. MainActivity.onCreate: only when `savedInstanceState == null` and `intent.action == ACTION_MAIN` (opened from the launcher): the view is added over the ComposeView in the PipFrame (its layout must
   let both fill it; check PipFrame). API 31+: `splashScreen.setOnExitAnimationListener`: the icon view fades 120 ms linear, then `remove()` and part 2 starts. If the listener isn't called
   within 1 s of the first drawn frame, part 2 starts anyway. Below API 31: part 2 starts at the first draw. In every other start on API 31+ (a link, a notification, the player): the listener fades the whole splash
   view out in 120 ms over the page, no part 2.
4. Animations turned off on the phone (`ValueAnimator.areAnimatorsEnabled()` false): no part 2.
5. The page under it must load as now: nothing waits for the splash.
6. Unit test of `splashAt`: at 0, 67, 100, 167, 433, 700 and between two rows.
Check: compile + unit tests. Opus: the same recording of ours beside YouTube's, frame by frame; time from the first sign to the page; opening from a widget, a link and a notification without part 2;
opening again from recents without anything.

## 27 (spec, Opus 2026-12-24). Vy's details as YouTube's You page
Measured on the phone on the same account (docs/yt-parity/27-yt-you.png), font scale 1.5. Only VyMain changes: RowHeading, MediaCard and CardText are used on other pages, which must look as before.
1. **Headings** (História, Knižnica, Odoberané kanály on Vy): `TitleFace` (player/WatchPage.kt, condensed bold), 24 sp, Yt.Light; the arrow after História in Yt.Grey. By a parameter of RowHeading, off by default.
2. **Name**: TitleFace 22 sp, line 26 sp. **Handle**: 12 sp, line 16 sp, tinted: the hue of `tint` with HSV saturation 0.23 and value 0.87 (YouTube #DECAAB); without a tint, or when the tint itself is
   grey (saturation under 0.05), Yt.Grey.
3. **"Zobraziť kanál"**: ground = the hue of `tint` with saturation 0.155 and value 0.957 (YouTube #F4E6CE); without a tint or with a grey one, Yt.Light. One pure function for 2 and 3, with a unit test.
4. **History cards**: title 14 sp **Medium** (now Bold), line 15.5 sp; grey line 12 sp, line 14.5 sp, up to **2** lines. All cards keep the same height (the reserve then counts 2 + 2 lines).
5. **Progress line on them**: 2 dp high, watched part `Yt.Red`, the rest #C6C3C3 (now 3 dp, blue on black).
6. **A Short among them** has the Shorts mark (the app's own Shorts icon, YtIcons) in white instead of its length: same pill ground and place as LengthBadge, 12 dp glyph. A Short is a video out of `YtDay.shorts`.
   If VyHistory.newest loses that, carry it through; don't guess from the length.
7. **Bell** in Vy's header, between PageButtons and search, only signed in: the same bell with the same badge as on Kanály → YouTube (YouTubeHome.kt l. 145). Make that one composable and use it in both;
   it opens the notices page from Vy, and Back returns to Vy.
4–6 by one parameter of MediaCard for YouTube's look, off by default.
Check: compile + unit tests. Opus on the phone: Vy beside YouTube's You page; Home, Hľadať and Kanály unchanged; the header fits at font scale 1.5.

## 27b (spec, Opus 2026-12-24). ⋯ on Vy's history cards, the playlist rows' second line, sizes
YouTube's menus: docs/yt-parity/27b-yt-menus.png. Queue and "Play on a different device" aren't in our app; removing, deleting and editing are issue 28b: none of them here.
1. **⋯ on history cards**: right of the title's first line, inside the card's width: glyph MoreHoriz 18 dp in Yt.Light, its right edge at the card's right edge, its middle on the first line's middle; touch area 40 dp reaching
   down and left without moving anything. The title's two lines then end 20 dp before the card's right edge, the grey lines too (YouTube wraps "Jacob + Katie Schwarz" and "Truelife CZ & SK" there).
   It opens GlassMenu with the same `menuOf` (Feed.kt; make it internal) as the feed's cards, with `FeedActions` made as Search.kt l. 245 (only download, cancel, share): Pozrieť neskôr, Uložiť do playlistu, Stiahnuť (or
   Zrušiť sťahovanie), Zdieľať. By a slot parameter of MediaCard (`menu: (@Composable () -> Unit)?`), null by default. Loading placeholder cards have none.
2. **Playlist rows on Vy**: second line as YouTube's: Watch Later and Liked "Súkromné"; own ones "Súkromné · Playlist" (Verejné, Nezaradené by what the answer says); others' "<owner> · Playlist". The answer's first line
   is the privacy word for own ones (YouTubeLists.playlistsIn has it as `first`): keep it in YtPlaylist as `privacy: YtPrivacy?`, read from the English and the Slovak words; the labels are those the Save sheet uses.
   Unknown privacy: only "Playlist". PlaylistRow in Hľadať gets the same line. The count stays on the playlist's own page.
3. **Sizes**: RowHeading's `youTube` 26 sp; the name on Vy 23 sp, line 27 sp.
4. Take out what can't show: `ShortBadge` and MediaCard's `short` (the website lists those Shorts as ordinary videos).
Check: compile + unit tests (privacy words in both languages, owner, unknown). Opus on the phone: beside YouTube's You page; menu opens and closes; Domov and Hľadať unchanged.

## 32 (spec, Opus 2026-12-25). Cinema mode's glow as YouTube's
Measured from 21 s of cinema mode in both apps (docs/yt-parity/32-cinema-yt-over-ours.png, YouTube above). YouTube does not take it from the playing picture: it blends from one of the video's **storyboard** pictures to the next
(this video: one per 5000 ms), so that at the time of picture k the glow is picture k's; it starts towards a scene before the scene comes. The blend takes the whole interval, on the curve
CubicBezier(0.25, 0.1, 0.6, 1). Ours takes the playing frame every 0.6 s. The page's glow (the `sheet` piece, and what shines behind the clock on the page) is right as it is: **don't change it**.
| | YouTube | ours now |
|---|---|---|
| strength over / under | 0.62 / 0.62 | 0.34 / 0.26 |
| colour against grey | 0.95 | 1 |
| spread of what it sees (of Glow.of: y in H, x in W) | 0.30, 0.25 | 0.16, 0.11 / 0.16 (+ 0.12 far) |
| left on the way out at 8 36 64 92 120 147 175 203 231 259 278 dp | 1 .97 .91 .815 .675 .51 .34 .20 .09 .035 0 | |
Build:
1. `player/Previews.kt`: the storyboards of the last few YouTube videos (by video id, LruCache of 8). Filled in `YouTubeScraper.lookUp` from `info.previewFrames` (no request of its own). It picks the frameset with a
   `durationPerFrame` > 0 and the smallest width of at least 80. `suspend fun at(id, index): IntArray?` gives picture index as Glow.W x Glow.H pixels: its page is loaded with the app's Coil loader (as `small()` in Backlight.kt),
   the place in it from `Frameset.getFrameBoundsAt`. An index past the end gives the last. Pages kept decoded: at most 2.
2. `Glow.of` gets the cinema pieces with the table's numbers; the page's `sheet` and the clock's `over` stay with today's numbers (so the clock needs its own piece from now on; name them for what they are).
3. A light of its own for cinema mode in Backlight.kt, running **only while cinema mode is on** (`cinema` in PortraitPlayer.kt) and nothing when it isn't:
   - with storyboards: k = position / interval; the lights of k and k + 1 (made on Dispatchers.Default, the next one ahead of time), mixed by curve((position % interval) / interval). The position is read every frame
     (withFrameNanos, `c.currentPosition`) and only the drawing depends on it, not composition. After a seek it goes on from what is shown to the new place's in 330 ms, linear, no jump. Paused: it stands still.
   - without (every other source, downloaded files whose video wasn't looked up, live): the playing frame on entering, then every 5 s, each blended on the same curve over 5 s.
   - until its first light is ready the still picture's light, as now.
4. PortraitPlayer.kt: the cinema Box and the strip behind the clock draw this light. When the picture comes to rest on the page, the strip goes from cinema's light to the page's in FADE_MS (they no longer look the same); the glow
   around the picture stays through the slide exactly as commit 54a613a made it, and the page still comes up lit.
5. Unit tests: picking the frameset; index and share of the blend from a position (0, 4999, 5000, past the end); strength and fall-off of the cinema pieces; the page's pieces unchanged.
Check: compile + unit tests. Opus on the phone: both apps' cinema mode again, the slide up again, a downloaded video, a TA3 episode, gfxinfo before and after.
