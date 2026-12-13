# Broadcast times 3 of 3: YouTube

Give YouTube episodes their time. It is the time of upload.

**What is known (checked in the code 2026-12-12)**
- `YouTubeScraper.lookUp` already reads the exact `uploadDate` whenever a video is looked up, but keeps only the day (`published`, `publishedOn`). The lists set `time = ""` and get their date from "3 days ago".
- First find out whether every download goes through `lookUp`; if so the time can be saved there with no extra request.
- Check on real videos, with a script on the Mac, that `uploadDate` has a real time and not just a day (00:00), also for finished live streams. If it is only a day, leave the time blank.
- A lookup takes about 1.6 s, so do not look up whole lists. Times for downloads and for videos that were played are enough; tell me if you think the lists need them.
- Trap: the day from "3 days ago" can differ from the exact one. Do not change saved dates without asking me: auto-delete and the automatic downloads use them, and wrong dates once made the app download everything again.
- JOJ24 episodes sit among the YouTube channels but have times already.

**Rules for this session**
- Branch `feat/in-app-player`. Read the in-app player tracker and `todo-broadcast-times` in memory first.
- `Episode.time` / `DownloadedFile.time` is "HH:MM" in Slovak time, blank or null when unknown. Never guess a time: if it is missing or its date is not the episode's date, leave it blank. Sorting (`sortByBroadcast`, ui/Utils.kt) stays as it is.
- Lists must not open slower: show the list first, fill the times in afterwards, at most four requests at a time, each episode asked once.
- The background downloader must save the time too, and a page that fails must never stop a download.
- Old downloads: `DownloadManager.backfillThumbnails` already fills a missing time from any fetched list. Episodes too old for the lists need one quiet pass in the background, once per download, slowly. Reuse what an earlier broadcast-times session built for this.
- Add unit tests for the reading of the page, from a small real sample.
- Test on my phone with a release build: the show page, the player's list and Stiahnuté, with screenshots. Never delete or re-download my own downloads.
- Do not commit or push until I say so. At the end update the tracker and `todo-broadcast-times`, and tell me the next prompt file.

Next: nothing, broadcast times are done. JOJ archív stays without times, as decided.
