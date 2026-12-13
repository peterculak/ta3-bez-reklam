# Broadcast times 1 of 3: STVR

Give STVR episodes their broadcast time.

**What is known (checked 2026-12-12)**
- The episode page `https://www.stvr.sk/televizia/archiv/<show>/<episode>` has it in `article.episode__info .episode__meta`: `<strong>Odvysielané:</strong> 09. 12. 2026, 21:00`.
- Trap: the same page has a second "Odvysielané: 12. 12. 2026, 13:30" under "Naposledy odvysielané" (`.last-aired-episode`), which is a repeat. Read only the first one, and check that its date is the episode's.
- Checked on 22386/634847 (repeat present) and 22386/633698 (02. 12. 2026, 21:00). Check the other STVR shows in the app too.
- The list comes from a calendar with days only (`StvScraper.fetchEpisodes`). `StvScraper.withPosters` already asks one small page per episode, four at a time, cached: follow or extend it. Its embed page (`/embed/archive/...`) has no time, so see whether the episode page can give both picture and time in one request.
- This is the first of three sessions, so it also builds the one-time pass for old downloads. Make it usable for .týždeň and YouTube as well.

**Rules for this session**
- Branch `feat/in-app-player`. Read the in-app player tracker and `todo-broadcast-times` in memory first.
- `Episode.time` / `DownloadedFile.time` is "HH:MM" in Slovak time, blank or null when unknown. Never guess a time: if it is missing or its date is not the episode's date, leave it blank. Sorting (`sortByBroadcast`, ui/Utils.kt) stays as it is.
- Lists must not open slower: show the list first, fill the times in afterwards, at most four requests at a time, each episode asked once.
- The background downloader must save the time too, and a page that fails must never stop a download.
- Old downloads: `DownloadManager.backfillThumbnails` already fills a missing time from any fetched list. Episodes too old for the lists need one quiet pass in the background, once per download, slowly. Reuse what an earlier broadcast-times session built for this.
- Add unit tests for the reading of the page, from a small real sample.
- Test on my phone with a release build: the show page, the player's list and Stiahnuté, with screenshots. Never delete or re-download my own downloads.
- Do not commit or push until I say so. At the end update the tracker and `todo-broadcast-times`, and tell me the next prompt file.

Next: `ta3-android/docs/times-2-tyzden.md`
