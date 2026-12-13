# Broadcast times 2 of 3: .týždeň

Give .týždeň episodes their time. It is the time of publishing, as they are podcasts.

**What is known (checked 2026-12-12)**
- The article page has `<meta property="article:published_time" content="2026-12-11T12:54:00+01:00">`.
- The list page (`TyzdenScraper.fetchEpisodes`) gives only the day, so this needs one request per article.
- Not checked: whether `https://www.tyzden.sk/feed/` holds the podcast episodes with times. If it does, one request would cover the newest ones.
- Listed addresses end in `?ref=kat`. Leave them as they are: downloads are remembered by that address.

**Rules for this session**
- Branch `feat/in-app-player`. Read the in-app player tracker and `todo-broadcast-times` in memory first.
- `Episode.time` / `DownloadedFile.time` is "HH:MM" in Slovak time, blank or null when unknown. Never guess a time: if it is missing or its date is not the episode's date, leave it blank. Sorting (`sortByBroadcast`, ui/Utils.kt) stays as it is.
- Lists must not open slower: show the list first, fill the times in afterwards, at most four requests at a time, each episode asked once.
- The background downloader must save the time too, and a page that fails must never stop a download.
- Old downloads: `DownloadManager.backfillThumbnails` already fills a missing time from any fetched list. Episodes too old for the lists need one quiet pass in the background, once per download, slowly. Reuse what an earlier broadcast-times session built for this.
- Add unit tests for the reading of the page, from a small real sample.
- Test on my phone with a release build: the show page, the player's list and Stiahnuté, with screenshots. Never delete or re-download my own downloads.
- Do not commit or push until I say so. At the end update the tracker and `todo-broadcast-times`, and tell me the next prompt file.

Next: `ta3-android/docs/times-3-youtube.md`
