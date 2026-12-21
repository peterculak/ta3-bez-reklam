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
| 2 | Gap checker: same video in both apps, Shorts flow, explore mode | Sonnet | ready |
| 3 | Filter chips as YouTube's | Opus | research |
| 4 | Feeds the same as YouTube's app | Opus | research |
| 5 | First Shorts tile plays in the feed | Sonnet | research |
| 6 | Odoberať on a YouTube video's page (real subscribe) | Opus | research |
| 7 | Auto-download setup from the video page | Sonnet | research |
| 8 | New-video dots on Odbery's channel pictures | Haiku | research |
| 9 | Opening a video: motion | Opus | research |
| 10 | YouTube page header and text colours | Haiku | research |
| 11 | "Iba zvuk" turns on by itself after a few seconds | Sonnet | research |
| 12 | Notifications, Messages, Comments, Shorts tab | — | decide |
| 14 | A video opened by link: its page is bare | Opus | research |

## 1. Open YouTube links in our app
YouTube's app opens youtube.com / youtu.be links; ours only offered to download a shared link. Now: a VIEW link (watch, youtu.be,
shorts, live, embed) plays on the video page (`MainActivity.handleIntent`, `youTubeVideoId`, test `YouTubeLinkTest`). Never
default for links (no autoVerify). Also lets the gap checker open the same video in both apps.
Done when: `adb shell am start -a android.intent.action.VIEW -d <link> com.ta3.downloader` plays it on the page, phone-checked.
Done 2026-12-21: https://youtu.be/LXb3EKWsInQ plays on the page (release build, phone). What the page lacks is issue 14.

## 2. Gap checker: same video, Shorts, explore
- Flows `watch`, `open` and `glow` open one fixed video with lots of motion and colour in both apps by link
  (`am start -a VIEW -d … <package>`), after skipping YouTube's adverts (`skipads`).
- A Shorts flow: Home scrolled to the first Shorts block; `rec` 10 s; a check per tile of which tiles move (YouTube: only the
  first of a block, looping; measured 2026-12-21).
- Explore mode: on each YouTube screen of the flows, tap every labelled control in turn (never: Subscribe, Like, Dislike,
  Create, Install, Visit site, Buy, Join, Report, Sign out, Delete, Not interested, Don't recommend), snap what opens, Back;
  report screens and menus YouTube has that no flow covers, so missing flows show up without being written first.
- Glow behaviour (glow.py) is about how it works, not colours: reach and falloff, tinted above the picture or not, changes per
  10 s, length of one change, fade or jump, follows the picture and how late, colour strength against the picture's.
- Flows for what no flow covered on 2026-12-21 (the user asked about playlists): the **You** tab (History, Playlists, Watch
  later, Liked videos, New playlist) against our Vy; on the video page **More actions** and **Save** (the sheet with Watch later,
  playlists, New playlist) against ours.
Done when: `gap.py run` gives no "steps went astray", and glow numbers for YouTube are read from a moving video.

## 3. Filter chips as YouTube's
YouTube (English UI): Home · Subs · Music · Live · Podcasts · More; More opens a list: Posts, Playables, Films, Charts, Gaming,
Memberships (then YouTube Premium/Studio/Music/Kids/Labs: not needed). Ours: Odporúčané · Odbery (`ui/YouTubeHome.kt`, `YtFeed`).
Find each destination's browse id the way youtube.com reads it (`YouTubeLists.ask`), read their lists with the existing parsers;
labels in Slovak as YouTube's Slovak UI words them (measure: switch only YouTube's app language with
`cmd locale set-app-locales com.google.android.youtube --locales sk`, then back to the system's). Chip size, glass and motion
as the existing `Pill`. Done when: flows `music`, `live`, `podcasts`, `more` pass in the gap checker.

## 4. Feeds the same as YouTube's app
Ours reads Home and Subs as the WEB client; the phone app's lists may differ. Measure first: titles of the first ~30 items in
both apps (gap checker `feed`, scrolled), then try what brings them closer (client, `params`, Shorts blocks' places,
continuation). Report the overlap before and after; the user wants the same videos in the same order where possible.

## 5. First Shorts tile plays in the feed
YouTube: in each Shorts block in the Home feed the first tile plays muted inside the tile and loops; the rest stay still
(40 s recording 2026-12-21). Ours: still pictures. Reuse the silent preview player of the cards (`cardsPage`, `silentPlayer`).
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

## 12. Waiting for the user
YouTube has Notifications, Messages (inbox), Comments and a Shorts tab; ours none. The user decides which we want; the rest goes
into `.claude/skills/yt-gap/accepted.txt` with their reason.

## 14. A video opened by link: its page is bare
Seen 2026-12-21 with https://youtu.be/LXb3EKWsInQ: the channel's name twice in the line under the title (channel, then the
show name, both "Jacob + Katie Schwarz"), a letter "J" instead of the channel's picture, no views or date, and nothing under
the buttons, where YouTube lists videos to watch next. To research: where the page takes these from for a feed video
(`FoundVideo.from`, `published`, WatchSheet's lists) and what YouTube's "next" answer gives for a video id.

## 13. Blending Slovak sources with YouTube: decisions for the user
Asked before the issue that needs them starts; Opus's recommendation first.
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
