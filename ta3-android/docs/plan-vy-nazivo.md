# Plan: Vy + Naživo

One task = one session. This file is the only place the status is kept.

**Start of a session:** read this file, take the first `todo` task whose "Needs" are all `done`, check the model, set it to `doing`.
**End of a session:** set the status, fill in branch/commit, write under "Results" what the next task has to know.
Statuses: `todo`, `doing`, `check` (built, waiting for the user to try it), `done`, `blocked` (say why in Results).

| # | Task | Model | Needs | Status | Branch / commit |
|---|---|---|---|---|---|
| 1 | Read YouTube account data | Opus | – | done | feat/vy 6124222 |
| 2 | Vy page | Sonnet | 1 | done | feat/vy 68adbe3 |
| 3 | Bottom bar with the avatar | Sonnet | 2 | done | feat/vy (commit below) |
| – | *Release 1: tasks 1–3* | | 3 | done | main bb466cb |
| 4 | Live stream check | Opus | – | done | feat/nazivo c4b9343 |
| 5 | What's on now | Sonnet | 4 | done | feat/nazivo 519bc5d |
| 6 | Live in the player | Opus | 4 | done | feat/nazivo b5ba969 |
| 7 | Naživo page and tab | Sonnet | 5, 6 | done | feat/nazivo fbe5616 |
| 8 | Swipe between channels | Opus | 7 | done | feat/nazivo 5f6087a |
| 9 | Final check on the phone | Sonnet | 3, 8 | todo | |
| – | *Release 2: tasks 4–8* (released before task 9, at the user's request) | | 8 | done | main 5f6087a |
| 10 | Home's Naživo card: show that it swipes (carousel tried, dropped: too small; now a one-time slide) | Opus | 8 | check | feat/nazivo 399eaaf |

## Design (proposed 2026-12-20; the user has raised no objection, but has not confirmed each point)

Bottom bar: Domov, Kanály, Naživo, Stiahnuté, Vy (round YouTube avatar). Nastavenia moves behind a gear on Vy.
The Naživo tab appears only with task 7, never empty.

## Tasks

1. **Read YouTube account data.** Extend `YouTubeLists.kt`, with the existing sign-in: account name and avatar, watch history,
   the user's playlists, a playlist's videos, Pozrieť neskôr, Páči sa mi to. Reading only; never log cookies, never use the
   session for playback or downloads. Avatar kept on disk so the bar shows it at once. Unit tests from trimmed answers with
   personal data removed. No UI.
2. **Vy page.** Top: avatar, name, search, gear. História as a row with "Zobraziť všetko": YouTube's history merged with what was
   played here (`FoundHistory`), because the app plays signed out and YouTube never hears of it. Playlisty: Pozrieť neskôr, Páči sa
   mi to, own ones. Below: Odoberané kanály, Sťahované, sign out. Signed out: sign-in card; the gear still works.
3. **Bottom bar.** The avatar tab replaces Nastavenia (a person icon when signed out). YouTube in Kanály keeps only the pills
   Odporúčané and Odbery and loses its account icon.
4. **Live stream check.** For TA3, Jednotka, Dvojka, :24, Šport, Markíza, Doma, Dajto, Krimi, Klasik, JOJ, JOJ24: does it play
   in our player, where the address comes from and how long it lasts, copy protection, delay to the first picture, where the
   programme can be read. Markíza is the riskiest (Cloudflare). A channel that can't play gets no card.
5. **What's on now.** Current and next programme, with times, for each channel that passed task 4.
6. **Live in the player.** No seeking, download or saved position; sound in the background; recovery when a stream drops or its
   address expires. Normal videos must not change. `Playback.isLive` already exists for live YouTube videos.
7. **Naživo page and tab.** A large card per channel: logo, what's on, progress line, what's next. Below: followed YouTube
   channels that are live. A "Naživo" button on each channel's page in Kanály.
8. **Swipe between channels.** Live TV only, in cinema view and landscape full screen. Left = next, right = previous, in the
   Naživo page's order, round from last to first. The picture follows the finger, a short swipe springs back. Logo and programme
   until the stream starts, never black; the old sound stops on letting go; the name shows briefly after the switch.
   Previous / next beside play do the same. Neighbours' addresses are looked up ahead; their video only on Wi-Fi.
   Cinema view uses only vertical swipes now (`PortraitPlayer.kt`).
9. **Final check on the phone.** /flicker-check, signed out, no network, TV casting, Wi-Fi and mobile data.

## Results

(newest first: date, task, what was found or decided)

**2026-12-21, task 10, later.** The user: even with the peek at the edge the carousel's card is too small to watch, the full-width card
was comfortable. So back to the full-width `HorizontalPager` of `LiveCard`; the hint is now a slide: 3 s after Home shows (once per app
start, `LastLive.nudged`) the card slides 72 dp left, showing the next channel's edge, and springs back. The card's video plays on through
it (stopping it while scrolling left a blank frame). Phone-verified on 2.1.237. The carousel notes below stay for the record.

**2026-12-21, task 10.** Built, phone-verified on 2.1.236 (Wi-Fi), waiting for the user's look. Home's Naživo card is a Material 3
`HorizontalMultiBrowseCarousel` (material3 1.3.1) of the channels' pictures (`LivePicture`, split out of `LiveCard` with `LiveText` and
`rememberLiveVideo`), round, one channel per swipe (`singleAdvanceFlingBehavior`); under it the text of the channel in front, which cross-fades.
- 16 dp margin on the left only, the next channel's 40 dp slice runs to the screen's edge (the user found 16 dp both sides + 56 dp too small).
- 1.3.1 has no "current item": the one in front is the item at its full size (`carouselItemInfo`); an item just composed says 0 of 0, so
  `maxSize > 0` is required (without it the text named a channel far away). Its `contentPadding` let the first item start at the edge,
  hence the padding on the carousel itself.
- Only the item in front and at rest plays its card video; `StayPut` on each item, as with the pager before.
- Not tried: offline, a programme gap (seen: ČOSKORO on Dvojka shows fine), /flicker-check on Home.

**2026-12-21, task 8.** Done, phone-verified on release 2.1.234 (Wi-Fi, Slovakia), then released with tasks 4–8 at the user's request.
New: `player/ChannelSwipe.kt` (`ChannelSwipe`, `rememberChannelSwipe`, `Modifier.channelSwipe`, `swipeShift`, `SwipeFaces`, `liveNeighbour`).
- Upright player: a sideways swipe on the picture (or on the rows over it); in cinema view anywhere. The picture moves 1:1 with the finger,
  the neighbour's face beside it: its last frame (`LiveStills`) or programme picture, darkened, logo + programme; on Wi-Fi (not metered,
  `OnlineVideo.mayShow`) its live video, muted, fades in over that while it is pulled in. Let go past 25 % of the width or flung faster
  than 1000 px/s: `Playback.playLive(open = false)` at once (old sound stops), the picture slides on with a critically damped spring;
  else it springs back. The face then stays over the picture until the new stream's first frame (or a video size), then blends (200 ms).
  The name (logo + label) shows 1.6 s at the top. Previous / next beside play do the same in the upright, cinema and full-screen players.
- Full screen (landscape): same swipe on the picture; live TV draws on a TextureView there (`moving_picture`), normal videos keep the
  SurfaceView. `setKeepContentOnPlayerReset` only while live, so the channel sliding away keeps its last frame.
- Neighbours' addresses are warmed (`LiveTv.warm`) whenever the channel changes. Seen: picture 0.15–0.3 s after letting go on Wi-Fi.
- Fixed on the way: every switch froze the screen ~0.7 s (simpleperf): the watch page's list called `CustomChannelManager.known()` once
  per card, each a stat of the file on shared storage plus a merge. `known()` now keeps the merge and looks at the file at most every 2 s.
- The user's additions the same session: the red NAŽIVO tag (`LiveTag` in NazivoScreen.kt, made smaller) replaces "Naživo" in the
  players and the corner player; the grid's logos are smaller (24 dp by the times, 48 dp without a picture); Home has a Naživo card under
  Pokračovať (`HomeLiveCard`): Naživo's `LiveCard` in a `HorizontalPager`, round, starting on the channel played last (`LastLive`). Only
  the settled page plays its video; each page ignores bring-into-view requests (`StayPut`), else a card's video view starting moved the
  pager a page on by itself (seen: it walked through the channels). `rememberOnAir` is now shared by Naživo and Home.

What task 9 needs to check (not done here):
- Landscape full screen on the phone: the swipe there is built and compiles, but adb could not turn the phone; hold it sideways.
- Offline: swipe with Wi-Fi and data off: the face (logo + programme) should stay, never black, and go once the network is back.
- Screen off right after a switch: sound only, then on again: the face should go once the picture comes.
- A normal video: no sideways swipe, the buttons beside play are the episode ones; Home's other cards unchanged.
- /flicker-check: add a `swipe` scenario (player open on a channel, fling left, fling right, next button) and Home's card swipe.
- Mobile data: neighbours' video must not play (only on Wi-Fi), only their addresses are looked up.
- Watch for: while the controls are up during a switch, the face's logo sits behind the play disc for ~0.3 s; the cover waits for the
  first frame, so on a stream that never draws (blackout slate is fine, it draws) the face stays until LiveKeeper's recovery works.

**2026-12-20, task 7.** Done, phone-verified (release 2.1.226, Wi-Fi, Slovakia). feat/nazivo now contains origin/main (Vy, main bb466cb; the
"Nové" pill is not in it). The bar is Domov, Kanály, Naživo, Stiahnuté, Vy. Unit tests pass; /flicker-check `tabs`, `fast` and the new
`nazivo` pass with 0 blank; `back` is NO RESULT (its steps end on another tab since the bar has five; not a flicker finding).
New: `ui/NazivoScreen.kt` (`NazivoScreen`, `LiveCard`, `LiveButton`), `Dest.NAZIVO`, `YtIcons.Live/LiveOn`, `liveChannelOf(tab)` in
LiveChannels.kt, `drawCardLine` in Feed.kt (the progress line shared with `CardLine`), `loadYtFeed(..., freshMs)`.
- Page: draws from `TvGuide.cached()`, reads `TvGuide.onAir()` and again after `changesAt`, ticks every minute, `LiveTv.warm` for all 12
  when it shows. Card = picture (logo in a circle where none), red NAŽIVO badge (ČOSKORO + next programme when `now` is null), line along
  the foot, title on Home's panel, channel + times, "Ďalej" line; STVR `internetOff` shows "Nevysielame na internete". A tap = `Playback.playLive`.
- Followed live YouTube: `state.ytFeeds[SUBSCRIPTIONS]` filtered by `FoundVideo.live`, Home's `FeedCard` via `foundList`, read again
  when the page opens if older than 2 min. Hidden when signed out or none live.
- "Naživo" white pill with a red dot beside "Prehrať všetko" on STVR / Markíza / JOJ24 / TA3 pages (`ChannelPage`) and as the trailing
  button of JOJ's and TA3 archive's `ChannelWithBar`.
- Added after the first look (user): the cards play by themselves like Home's (`rememberCardVideo` takes a stand-in episode whose url is
  `LiveTv.idOf(channel)`; live starts at the edge); every card has a live picture: `player/LiveStills.kt` keeps a frame per channel
  (card's own video while it plays, otherwise `LiveSnapshots`, one muted lowest-quality player going round all 12 every 30 s, only where
  `OnlineVideo.mayShow`); programme picture then logo until a frame exists. Grid view (the shared Kanály switch): two columns, logo + title + times,
  no NAŽIVO tag. An STVR programme the stream blocks (slate) shows the slate as its picture, also when not marked `internetOff`.
- Watch page under a live stream: that channel's newest episodes first, then the rest (chip with the channel's name). A channel with no
  episodes of its own just shows the rest.
- Phone: TA3 from the button 0.5 s to picture (address warmed), Dvojka on its no-internet programme plays the slate and says so; Wi-Fi and
  data off: the page still draws from the kept copy and a tap opens the player with the programme picture, not black.

What task 8 can call and watch for:
- Order: `LIVE_CHANNELS`; the current one is `LiveTv.channelOf(Playback item mediaId)`. Switch = `Playback.playLive(context, next, open = false)`.
- `LiveTv.warm(neighbour)` before the swipe; the page already warmed all 12 if it was opened, not if the channel was started from Kanály.
- The watch page's list is rebuilt from the media id, so it follows a switch by itself.
- Not tried: signed out (the section is only hidden by `signedIn && live.isNotEmpty()`; signing out would have ended the user's session), a followed
  channel live now (none was), mobile data, JOJ's page button, the cast.
- Flicker scenarios: helpers `H K L D S N` now match five tabs (`N` is Vy); `L` = Naživo.

**2026-12-20, task 6.** Done, phone-verified (release APK, Wi-Fi, in Slovakia) with a temporary intent trigger (removed): all 12
played, Wi-Fi and data off for 30 s mid-stream and back, 40 s with the screen off, a 15 s pause, a normal episode afterwards.
New: `LiveTv.kt` (address lookup per channel, kept while good), `player/LiveKeeper.kt` (`LiveFace` + `LiveKeeper`). Tests:
`LiveTvTest` on trimmed real answers (`src/test/resources/live`), plus JOJ's stream ids in `TvGuideTest`.

What task 7 and 8 can call:
- `Playback.playLive(context, channel, open = true)`: plays a `LIVE_CHANNELS` entry live. `open = false` keeps the page where it is.
- `Playback.isLiveTv(item)`: a TV channel's stream (player id `live:<key>`); `LiveTv.channelOf(mediaId)` gives the channel back.
- `LiveTv.warm(channel)` (suspend, never throws): looks the address up ahead. Call it for every channel when Naživo opens and for
  the neighbours in task 8: a kept address starts in 0.7-1.0 s, a cold one in 1.0-1.7 s (JOJ 2.8-3.6 s).
- `LiveChannel.stream` is the address source, next to `guide` (no parallel list). JOJ's Tivio id comes from `JojGuide.streamOf`
  (joj.sk/program, kept in the guide's ids as `live:JOJ`), the call is `JojScraper.resolveTivioChannel` (same token as the archive).

How it behaves:
- The player's title is the programme on now from `TvGuide.cached()`, the line under it "Naživo 23:00 – 23:27", and on STVR's
  `internetOff` "Tento program sa na internete nevysiela". `LiveKeeper` updates it every second from the kept guide (same address:
  no restart) and asks `TvGuide.onAir()` when the current or next programme has run out.
- No seek bar, time, ±10 s, double tap or speed in the portrait player, full screen and the large card; "Naživo" in place of the
  time. The session drops its seek commands (lock screen and notification have no scrubber), and seeks are ignored (`LiveFace`).
  Nothing is downloaded or saved (`isLive` was already honoured by `downloadOf` and the place saving).
- Recovery: any playback error, no picture within 5 s of the address (10, 15, 20 s on the next tries in a row), or 10 s waiting for
  data -> the address is looked up afresh and it plays at the live edge. Tries at 0, 1, 2, 4, 8, 15, then every 30 s, and at once
  when the network comes back. Seen: network off -> it played on 11 s from its buffer, then `UnknownHostException`, tries; network
  back -> picture 1.5 s later, by itself. While it waits the player shows the programme's picture, not black.
- With no surface (screen off, page not showing) "ready" counts as the picture, so sound alone never loops through restarts.
- Played again after a pause of over 10 s it goes to the live edge.

Watch for:
- Task 8: swiping should call `playLive` for the new channel; the old one is replaced in the queue (one item). `warm` the
  neighbours first, or each swipe costs a lookup.
- Under the live player the watch page still lists the last found/shown episodes (seen: Jednotka's archive); task 7 decides
  what belongs there.
- Not tried: the address expiring while playing (STVR 2 h; it would be a playback error, so the same recovery), mobile data, an
  `internetOff` programme live (none was on), the TV (cast), the black Markíza start (did not happen in ~15 starts). The phone's
  media volume was muted: the sound with the screen off was checked as a started audio track and PLAYING session, not by ear.

**2026-12-20, task 5.** Done, phone-verified (release APK, all 12 channels, Wi-Fi, then Wi-Fi and data off). New: `TvGuide.kt`,
`LiveChannels.kt`; `MarkizaProgramme` now also keeps `slots` (title, start, end, picture) and `MarkizaScraper.programme()` is the one
reader of markiza.sk/program. Tests: `TvGuideTest` on trimmed real answers (`src/test/resources/tvguide`).

What task 7 can call:
- `LIVE_CHANNELS`: the 12 channels in the Naživo order (`key`, `label`, `logo`), built from `Ta3Channel`, `STVR_CHANNELS`, `MARKIZA_CHANNELS` + JOJ, JOJ24.
- `TvGuide.cached()`: the answer from memory/disk at once, no network. Use it to draw the page, and every minute for the progress line.
- `TvGuide.onAir()` (suspend): reads what is stale, then answers: `List<OnAir>` in that order, one per channel. Never throws on a network error.
- `OnAir(channel, now, next)`; `Programme(title, start, end, picture, internetOff)` with start/end in epoch ms and `progress(nowMs)`.
- `TvGuide.changesAt(list)`: when the earliest current programme ends. Call `cached()` then (the roll to the next one needs no network) and `onAir()` to refill.
- `TvGuide.init(context)` is called in `TA3App`.

Where it comes from and how it is kept (one file per source in `filesDir/tv_guide/`): a source is read again only when some channel has no
current or no next programme in the kept copy (programme ended, day changed), and at most every 5 min. Warm calls take 1-3 ms. Cold, all
12 took 5.2 s. Offline, the kept copy answers and a programme that ended rolls to the next one (tried: JOJ at 22:50).
- TA3: ta3.com/program, a week in one page, start and end given. No pictures.
- STVR: `live5f.json?c=<siteId>` for the current (the exact end, picture, `internet`), the day list for what follows; one page serves
  four channels. Lists run from the evening before to 23:xx, so the day is counted back from the end.
- Markíza channels: MarkizaProgramme slots; the picture is asked in 959x532 (the page gives 200 px).
- JOJ: channel numbers from the channels list of joj.sk/program by name (JOJ, JOJ24), then `program/details?date=&channels=1,16`
  (80 kB instead of 1 MB; undocumented parameter, if dropped the answer is just bigger).

Watch for:
- `internetOff` is true only on STVR's programme that is on now (from `live5f`). The day list does not say, so a next one is never marked.
  Seen: Jednotka's Srdcia III had `internet:N`. The day list calls the same programme "Onedlho v archíve", so don't use its status text.
- A programme can have no end yet: the day's last on STVR (end = start) until the next day's list is read; the read does it when it can.
  Show no end time if `end <= start`.
- `now` can be null in a gap (STVR: between the stream's end of a programme and the list's next start, a few minutes). Draw the logo and the next.
- Titles: STVR's live title is more exact than its list ("HC Záhoráci - ŠKP Bratislava" vs "Hádzaná - Handball Extraliga"); after the
  roll the card may change wording. TA3 has no picture, and some Markíza / JOJ programmes have none: use the channel logo.
- Not tried: Markíza when Cloudflare blocks the plain read (the WebView fallback is the existing one), mobile data, a day change.

**2026-12-20, task 4.** Done. All 12 channels play live in our player (`Playback.playStream`, Media3 HLS), proven on the phone
(release APK, Wi-Fi, in Slovakia) with a temporary probe (removed): the address was fetched on the phone, then played, each twice, with a
screenshot of the picture. Delay = from the request to the first frame, the app already running. No channel needs DRM, Referer or cookies.
Markíza needs no Cloudflare: its live addresses come from the embed host `media.cms.markiza.sk`, which has no challenge.

- **TA3.** Plays, 856x480 (720p and 360p too). Address: `embed.livebox.cz/ta3_v2_test/live-source.js` (first `src`; the
  second is a backup). Lasts 30 days (`auth=_any_|<expiry>|<hash>`, made fresh at each read). No protection. Delay 0.9-1.1 s.
  Programme: `www.ta3.com/program` (HTML, time + title).
- **Jednotka / Dvojka / :24 / Šport (STVR).** All play: 480p for c=1, 2, 3, 720p for Šport. Address: `www.stvr.sk/json/live5f.json?c=<n>`
  with c=1 Jednotka, 2 Dvojka, 3 :24, 15 Šport (the c numbers come from the `/televizia/live-*` pages; Šport has no such page);
  first source = HLS (the DASH one answers 404). Lasts 2 h (`auth=b64:` with an expiry inside). No protection. Delay 0.8-1.4 s.
  **Blackouts:** a programme without internet rights has `"internet":"N"` and plays a slate "Vysielanie nie je možné šíriť
  prostredníctvom internetu" (seen on Jednotka). Programme: the same JSON gives the current one (title, `dateTimeStart/Stop`,
  picture, `internet`); the day's list is `www.stvr.sk/televizia/program?date=YYYY-MM-DD` (HTML `tvp-card`, time + title).
- **Markíza / Doma / Dajto / Krimi / Klasik.** All play, 640p for Markíza, Doma and Dajto, 576p for Krimi and Klasik. Address:
  `media.cms.markiza.sk/embed/<markiza|doma|dajto|krimi|klasik>-live`, the first `.m3u8` in the HTML (unescape `\/`), on
  `*.ssl.cdn.cra.cz`. Lasts about 5 h (`/<hash>==,<expiry>/` in the path). Protection: AES-128 HLS with the key from
  `ingest.cms.markiza.sk`, which ExoPlayer handles by itself (Python's TLS refuses that host's DH key; Android is fine). The embed's
  preroll ads are not played. Delay 0.9-1.3 s, Klasik once 2.1 s. One attempt of 6 on Markíza stayed black with no error, the 5 others
  were fine: task 6 should restart when no picture comes in a few seconds. Programme: `www.markiza.sk/program`, already read by
  `MarkizaProgramme` through `MarkizaScraper.get` (it falls back to the WebView if Cloudflare blocks it). Each channel has `title`,
  `start_at` and `end_at`, ids `markiza`, `doma`, `dajto`, `krimi`, `klasik`.
- **JOJ / JOJ24.** Both play, 1080p (720p and 404p too). Address: Tivio, as JOJ's archive does it in `JojScraper.resolveTivioUrl`, but
  `documentType: "tvChannel"`. The result is `channels.streaming.tivio.studio/channels/<id>/<sessionId>/index.hls7.m3u8` (without the
  session: 401). Channel ids are `livestream_id` in the `channels` list of `www.joj.sk/program` (JOJ `LYyAwEjjqmj8kMY23Lqw`, JOJ24
  `7tl6We5FhLyCfZcmSG6F`). How long a session lasts: still good after 22 min with nothing sent in between (longer not measured).
  No encryption. The site marks JOJ `login_required` (JOJ24 not), but anonymous Firebase access is given the stream anyway; if Tivio starts
  enforcing it, JOJ goes (JOJ24 likely stays). Delay 2.4-2.7 s: the anonymous sign-up takes about 0.7 s (the app keeps the token) and
  `getSourceUrl` about 1.1 s, so a cached token gives about 1.8 s. Programme: `www.joj.sk/api/v1/program/details?date=YYYY-MM-DD`
  (JSON by channel id: JOJ `1`, JOJ24 `16`; `title`, `start_at`, `end_at`, picture).

Summary:
- All 12 get a card. None is ruled out. Risks: STVR blackouts (slate, not an error), JOJ's `login_required` and Tivio sessions.
- Task 5 (what's on now): four sources, all readable without sign-in or Cloudflare except `markiza.sk/program`, which the app already
  reads. STVR's `live5f.json` gives the current programme with the address in one read. The next programme comes from the day lists.
  Show the `internet:"N"` blackout on STVR cards (e.g. "nevysielame na internete") rather than letting the slate surprise.
- Task 6 (live in the player): HLS only, plain `playStream` with a live flag. Nothing needs headers. Addresses expire (STVR 2 h,
  Markíza ~5 h, TA3 30 days, Tivio ≥ 22 min): keep a resolver per channel and look the address up again on an HTTP 401/403/404 or on
  any playback error, then restart at the live edge. Restart when there is no first frame within ~5 s (Markíza's one black start). Reuse
  `JojScraper`'s Tivio token and add the `tvChannel` document type instead of a second Tivio client. Delay budget: 1-1.5 s, JOJ ~2 s.
- Not tested: mobile data, abroad (geo), a session or token past its expiry while playing, the TV (cast).

**2026-12-20, task 3.** Done, phone-verified (release APK, signed in). /flicker-check was started and stopped at the user's request:
not run, so the tab change Vy <-> others is unchecked for flicker (run `tabs fast back` before release 1).
- Bar: Vy shows the round avatar (`AvatarTab` in DownloaderApp.kt), measured on YouTube's own bar (460 dpi): 24 dp across, picture
  alone when not current; current = white ring 2 dp, 1 dp gap, picture 18 dp, same centre as the other icons. The ring fades in with
  `Motion.change()`. Signed out or no picture file: the person icon as before. The press shrink and tab animation are untouched.
- YouTube in Kanály: pills only Odporúčané and Odbery, no account icon or menu. `YtView` is now just those two (`feed` not null);
  its "Všetky" in the Odbery row opens `VyPage.FOLLOWED` (switches to the Vy tab). `followed()`, `downloading()`, `FollowedRow`,
  `SignInCard` stay, used by Vy.
- Gear on Vy -> Nastavenia -> back returns to Vy. In Nastavenia no tab is selected (Vy not highlighted).
- Not tried: signed out (person icon), "Všetky" from Odbery, pressing the Vy tab while on a Vy sub-page.
- For later tasks: the bar has four tabs now; Naživo (task 7) goes between Kanály and Stiahnuté. Makefile `install` expects an
  arm64 split APK that the build no longer makes; the file is `app/build/outputs/apk/release/app-release.apk`.

**2026-12-20, task 2 (later the same day).** The user said Vy looked nothing like YouTube's You tab, so it was rebuilt from
screenshots of the real app (phone, 460 dpi): the picture's glow from the top-left corner (`PictureTint` hue, ellipse 400 x 520 dp,
goes up with the page), a pinned top row (pill "Účet" with sign-out, search, gear), 72 dp avatar with name and handle, pills
"Zobraziť kanál" (own channel page) and "Sťahované", História with an arrow, Knižnica as a list of playlist rows (second picture
peeking above, badge), Odoberané kanály row. The history page got a big title, a search field and chips Všetko / Videá / Shorts
(`FilterField` in YouTubeHome.kt is shared with the followed list). The separate playlists page is gone. Status: done.

Earlier the same day: built, installed on the phone (release APK) and looked at signed in.
Not tried: /flicker-check, signed out (sign-in card), a second account, an empty playlist, playing a video from the history row.

What is there:
- `Dest.VY` and `ui/VyScreen.kt`. Pages are `UiState.vyPage` (`VyPage`: history, playlists, `list:<id>`, followed, downloading), so
  back, the tab pressed again and the page blend work as everywhere else. The gear calls `vm.openSettings()` (back returns to Vy).
- Sub-pages reuse `foundList`, `FeedCard`, `ShortsBlock`, and `followed()` / `downloading()` / `FollowedRow` / `SignInCard` from
  `YouTubeHome.kt` (made `internal`).
- History = `VyHistory.merge` (new, tested in `VyHistoryTest`): what was played here goes first on its day, a video on both lists
  once, plays without a time go last under "Skôr". `FoundHistory` now keeps the time of playing (`allWithTime`); entries from
  before have none.
- Done ahead of task 3: the bottom bar's last tab is now Vy with a plain person icon (`YtIcons.Person`), Nastavenia is only behind
  the gear. Task 3 still has to put the avatar in it (`YouTubeAccount.profile.picture`) and take the account icon and the pills
  Odoberané kanály / Sťahované out of YouTube in Kanály (their lists now live on Vy, both places show them until then).

Watch for:
- Signed out, Vy shows the sign-in card and only what was played here; the playlists, followed channels and sign-out are hidden.
- History is read when Vy opens and is 15 minutes fresh; pull down reads it, the playlists and the followed channels again.
- The history page has no Shorts viewer: Shorts of a day sit in a row that plays them one by one like other found videos.

**2026-12-20, task 1.** Checked against the real account; tests use real shapes with everything personal replaced.

What task 2 can call:
- `YouTubeAccount.profile` (StateFlow): name, handle, `picture` = a file on the phone, there at once and offline. Read again at each
  start and after sign-in; deleted on sign-out. Task 3's bar uses the same.
- `YouTubeLists.history()`: pages of days (`YtDay`: date, videos, Shorts). A day can go on in the next page, so join by date.
  Shorts are many (over 100 on some days) and come apart from the videos.
- `YouTubeLists.playlists()`: id, title, count, picture, `owner` (null = the user's own, otherwise saved from somebody).
  Pozrieť neskôr is `WL` and Páči sa mi to is `LL`, both in the list with Slovak names.
- `YouTubeLists.playlist(id)`: a `FoundPage` like the other lists, 100 videos a page.
- `FoundVideo.seen`: percent seen on YouTube. `FoundVideo.avatar`: the channel's picture when `from` is null.

Watch for:
- YouTube gives the same list in different shapes from one request to the next. History sometimes has no link to the channel
  (`from` is null, the name and picture are there): "Otvoriť kanál" can't be offered then.
- A playlist's count includes unavailable videos, which YouTube hides: 478 said, 468 given. Don't show a "missing" state for it.
- Some playlist videos have no channel at all.
- `FoundHistory` keeps no time of playing, only the order, and at most 60. Merging it by day with YouTube's history needs a time
  added to each entry first.
- Not checked on a real account: several channels under one sign-in, an empty playlist, signing out and in as somebody else.
