# Recording live TV ("Nahrávanie")

Like a tape recorder: record a live channel now, at a set time, or every episode of a show. The phone records (decided
2026-12-26); a Raspberry Pi could be a second recorder later.

| Step | What | State |
|---|---|---|
| 1 | ● in the live player, recording in the background, saved to Stiahnuté | built and tried on the phone, on `feat/recording`, not released |
| 2 | "TV program" page and timer: ● on a later programme (2 min early, 10 min late) | built and tried on the phone (alarm in deep sleep, locked), on `feat/recording`, not released |
| 3 | Subscribing to a show: downloaded from the archive, or recorded when the archive doesn't have it | built on `feat/recording`, not yet tried on the phone |

## Step 1, how it works

- `LiveTape.kt`: reads the live HLS playlist and adds every new piece to the end of a file. Opens Markíza's AES-128; keeps JOJ's
  sound in a file of its own. `Recordings.kt`: what is being recorded (kept on the phone, so it goes on after the app was
  closed). `RecordingService.kt`: a `specialUse` foreground service (`dataSync` may run only 6 hours a day), retries, saving.
  `player/RecordButton.kt`: ● and its sheet.
- Saved by `DownloadManager.saveRecording` as mp4 without re-encoding, in Download/Nahrávky/<channel>, source "manual": never
  cleaned up by itself, because it can't be fetched again.
- Its show name is `<channel>:<title>`, the form Markíza's and STVR's archive shows have, so step 3 can match them.
- Wi-Fi only, unless videos on mobile data are allowed in Nastavenia. Up to 1080p (only JOJ and JOJ24 have more than 640p).

Measured 2026-12-26: the sites keep only the last 12 s (TA3) or 20 s (the others) of a live stream. So nothing from before ●
can be had, and a longer break in the connection is a gap. TA3's "720p" is really 856×480.

## Step 2, how it works

- `ui/GuideScreen.kt`: "TV program", opened from Naživo: channels, today and seven days ahead, ● on each programme; "Naplánované"
  lists what is set. A TV day goes from 05:00 to 05:00, so a film after midnight is under the evening before.
- `TvGuide.day()` reads one day of one site. TA3 tells about a week ahead, STVR and JOJ at least ten days, Markíza only to tomorrow.
- `Timers.kt`: what is set (`timers.json`), an exact alarm for each, set again after a restart or an update. At the alarm
  `Recordings.startTimer` starts and reads the guide again: a programme that ends later is recorded to its new end. One that
  starts earlier than the guide said when it was set is not noticed.

### A programme's page (2026-12-27)

`ui/ProgrammePage.kt` (`UiState.programme`, over `Dest.GUIDE`): a tap on any programme in "TV program" or on a planned recording opens it.
It has a large picture, the times, "Prehrať naživo" while it is on, "Nahrať", "Odoberať" (with what each will do under it), the text of
the guide, and when the show is on again in the next three days. ● in the list records at once, without the page.

A show its channel's archive gets (`TvSubscriptions.archived`, an episode there in the last 35 days; TA3: a current show) isn't recorded:
no ● in the list ("bude v archíve"), and the page has "Epizódy" (the archive's page of the show) instead of "Nahrať". Whoever wants it recorded
all the same has "Nahrávať z vysielania" in the subscription's settings, and ● in the live player. JOJ's shows can be
subscribed to as well since 2026-12-27 (`JojShows`, `JojChannel`: the bell on a show's page in JOJ archív, or from "TV program"), and
JOJ24's have the bell for the switch they had in Nastavenia (`Joj24Channel`). Štúdio 24 is still recorded: only
single interviews of it get to the site (`Joj24Channel.whole`). JOJ's paid shows (Nemocnica, Zradcovia) are recorded.
JOJ writes the newest episodes' days as "dnes", "včera", "predvčerom": `JojScraper.parseJojDate` reads those, or they would never download.

`ProgrammePictures.kt` finds the picture: the guide's own (Markíza's asked for at 720 px), else the show's from its archive, else TMDB's,
else the channel's logo. Markíza's guide has none for 45 % of its programmes. TMDB is only trusted for the very same title: on 2026-12-27
it found 47 of 64 such titles on Markíza's five channels and 23 of 35 on the others; the plots were compared and none was wrong.
News, weather and lotteries aren't found. All five guides give a text.

## Step 3, archive or recording, how it works

`TvSubscriptions.kt`, `ui/TvSubscriptionSheet.kt`. Subscribed from a programme's page in "TV program", from ● in the live player, or by
name and channel ("Naplánované" → "Pridať reláciu podľa názvu") for a show that isn't on now, such as a series between two runs.

- **The decision** (`archiveOf`): the channel's archive has a show of the same title (accents, brackets, series numbers left out) and
  an episode from the last 35 days → downloaded, through the bell that was there already (`Subscriptions`). Else recorded.
  JOJ and JOJ24 are always recorded: the app doesn't download from JOJ's archive by itself.
- **Checked later**: each afternoon, whether what was on yesterday got to the archive. Two misses in a row turn the show over to recording,
  unless the user chose the archive.
- **Recording**: timers for today and two days ahead, looked at when the app opens and every 6 hours on Wi-Fi (`PlanWorker`). Around the time of
  the programme it was subscribed from (90 minutes either way), or every time it is on. By name: once a day, nearest to 20:30.
- **Settings**: archive or recording, when, how many recordings to keep (all by default; only the subscription's own are deleted).

Measured 2026-12-26, titles of six days of the guide with an archive page: TA3 26 of 38 (some of them ended shows), Jednotka 22 of 66,
Dvojka 27 of 98, :24 25 of 33, Šport 10 of 22. Sľub (Markíza), the user's own case: whole episodes are only on Voyo, so it is recorded;
its series ended before Christmas 2026, so it waits for the next.

Limits: no guide says which broadcast is a repeat. STVR says what isn't shown on the internet only once it is on, so a subscription can
record a notice instead of the programme.

## Step 4, cutting to the programme, how it works

`Cuts.kt`, `CutFinder.kt`, `CutWorker.kt`, `CutAi.kt`, `ui/CutActivity.kt`, `ui/CutCard.kt`. A saved recording is searched at once, and a
notification leads to the page with the start and end set. "Orezať" is also in a recording's menu in Stiahnuté.

- **Without AI**: silences in the sound a few minutes around the guide's time (wider only if that finds nothing); pictures are read only
  around the most promising ones, until none of the rest can be better. Black or a jump of the picture makes a silence a clear seam.
  Nothing clear: that side stays whole.
- **Learned**: the sound of the first and last 40 s of the user's cut is looked for in the show's next recordings (`SoundPrint`). After two
  suggestions in a row left as they were, a sure one is cut without asking (switch in Nastavenia).
- **AI, off by default**: Gemma 4 E2B on the phone (2.5 GB on Wi-Fi, about 3.4 GB in all, phones with 8 GB). It says of pictures beside the
  likeliest seams whether they are a programme, an advert or a logo clip. It runs right after the search, before the one notification; what it couldn't look at then (another recording, too little memory) waits for charging with the screen off. Never while recording.
  Asked "is this the same programme?" it knew a cartoon but not a film with actors, so it isn't asked that.
- **The cut** is not re-encoded: it starts at the key frame before (Markíza has one a second). The whole recording waits 7 days in
  `Nahrávky/.cele/<channel>`.
- A recording of only the notice "nie je možné šíriť prostredníctvom internetu" is recognised and said.

Measured on a Pixel 6, 2026-12-27: search 1.6 and 4.6 s (decoding all the pictures took 65 and 52 s); AI 16 s (was 221 s): `visualTokenBudget` 140 halves the time with the same answers to 43 pictures, 70 gets some wrong, a smaller picture alone changes nothing;
sound and picture within 4 ms after a cut. Programmes that follow each other without a break are often found minutes off, mostly too long.

### Measuring the cuts found without the AI (since 2026-12-27)

`CutLog.kt` writes every suggestion made without the AI, and what the user then cut it to, into `cut_log.jsonl` in the app's external files
(on the phone only). `Cut.guess` keeps the suggestion, which the cut itself overwrites. `docs/measure-cuts.py` compares them, also with
edges read off the pictures by hand (`truth.json`), and with the guide's times alone.

The test app records six shows without an archive for it, AI off, the last three of each kept: Žurnál (TA3), Štúdio 24 (JOJ24), Divoké kone (JOJ),
Búrlivé víno (Doma), Susedia and Horná Dolná (Dajto; every time it is on). Turning the AI off freed 4 GB.

Build: Gemma's library has Java 25 classes, so Kotlin 2.3 and R8 8.13.25. **R8 9.6.3 built an app that crashed on every playback**
(`RendererCapabilities.create` was removed but still called), which no unit test shows: play something in the minified app after changing R8.
