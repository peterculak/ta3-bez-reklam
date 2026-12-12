# Spec: Prehraj.to in the shared player, and downloading from the player

Agreed with the user on 2026-12-12. Order: 1, then 2. Share and cast (3) come later.

The rule for all of it: **reuse, don't imitate**. "Like the show player" means the same code: `player/PortraitPlayer.kt`
hosted the way Stiahnuté hosts it (`player/PagePlayer.kt`, content passed into the sheet slot). No new copy of
any player behaviour (picture, controls, double tap, cinema swipe, timings).

## 1. Prehraj.to series and films use the shared player page

### Series (TMDB series page, `ui/MovieDetail.kt`)
- Same UX as Stiahnuté and the show player: the player at the top of the page (`PortraitPlayer` via a page host),
  with the series' own content in its sheet. The content is the season pills (sticky, like Stiahnuté's channel
  pills) and the episode cards (`SeriesEpisodeRow`).
- Opening the page loads an episode paused: the one to continue, else S01E01 (or the first of the chosen season).
  A tap plays it right there and it carries on through the season by itself (the queue `Playback.playSeries`
  already builds, with next episodes resolved by `PrehrajScraper.resolveEpisode`).
- Tapping an episode card plays that episode right there. The old two-step file list under an episode
  ("Získať URL" → "Prehrať") goes away; the file is picked automatically (see "Best stream" below).
- The backdrop, title and description become part of the sheet content or are dropped. Follow Prime and don't add
  what Prime doesn't have. Check the long series description is not in the way.

### Films
- Same page: the player on top, loaded paused with the **best stream** picked automatically.
- The sheet lists the other streams (the other Prehraj.to files for that film) as rows, the way a show lists
  episodes: tapping one plays that file instead. Each row shows what tells them apart: length, size,
  resolution/quality and language tags from the file name (CZ/SK dabing, titulky).

### Best stream: how it is picked
Search results (`PrehrajScraper.search`) only carry title, page URL and thumbnail. Parse the listing's length and
size too (shown on each result on the site), then score:
- the title matches the TMDB title or original title (and the year for films, SxxEyy for episodes);
- the length is near the TMDB runtime (rules out trailers and cut versions);
- higher resolution/bitrate wins (size ÷ length as the stand-in when there is no quality tag);
- prefer SK, then CZ dubbing, then subtitles (confirm this order with the user);
- if the picked file fails to resolve or play, fall back to the next one silently.
Log the scores (AppLogger) so a bad pick can be debugged from shared logs.

## 2. Download from the player
- The user's brother downloads a lot: he must be able to download what is playing **from the player**.
- A download button in the player's controls, just left of full screen (the user moved it there from the top row),
  in both upright and sideways layouts. It shows the state: not downloaded → downloading (progress) → downloaded (tick, as elsewhere).
- Works for every online source the player plays (TA3, STVR, .týždeň, JOJ, YouTube, Prehraj.to series episode
  or film), through the existing download path (`DownloadEpisodeWorker`, the same as the show pages'
  download buttons). Downloaded episodes then show in Stiahnuté.
- Hidden or disabled for a file already playing from the phone (a download).

## 3. Later (not now)
- Share and cast, as buttons in the player. Cast stays last (nobody uses it yet).

## How to check (every step)
- Release build on the phone (`assembleRelease`, `adb install -r`, `cmd package compile -m speed-profile -f`).
- Screenshot every state touched and critique it (large font scale, long Slovak titles).
- Transitions: record with `adb shell screenrecord` and compare frame by frame with the show player (picture
  path, sheet, fades; long frames). `adb input swipe` must start on the picture. The tools from the Stiahnuté
  comparison (picture tracking by template match, gesture alignment, long-frame check) are easy to rewrite.
- Tell the user before releasing.
