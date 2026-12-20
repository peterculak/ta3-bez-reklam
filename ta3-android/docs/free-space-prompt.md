New feature in the Android app ~/src/ta3-downloader/ta3-android: "Uvoľniť miesto" — clear downloaded videos when the phone runs short of space, and show what takes how much space.

Start: new branch from origin/main (a641440 or newer), e.g. feat/free-space. Read the memory notes scroll-download, auto-download-wifi and ui-visual-review first.

Wanted:
- Clear videos in bulk: older than 3 days, older than 2 days, everything except today, or one whole channel.
- Removing videos KEEPS the sound files (m4a/mp3). This applies to every choice, including a whole channel.
- Only automatic downloads are removed: source "auto" and "scroll" (see isAutomatic). Downloads made by hand ("manual") and entries of unknown origin stay; the sheet says how much is kept for that reason.
- Removed items are tombstoned (deleteDownload / tombstone), so auto-download does not fetch them again. "Ponechať YouTube stiahnutia" still applies to the age options.
- The sheet shows the count and size before the user confirms.
- Storage view in Nastavenia ("Úložisko" row): per channel the video size and the sound size, totals, and free space on the phone (StatFs on the Download folder, like hasRoomForVideo). The same sheet opens from a button in Stiahnuté.

Before building, read the code (DownloadManager: cleanupOldDownloads, isProtectedFromAutoDelete, deleteDownload, tombstone; channelLabel in Stiahnuté for grouping) and decide with me, with a recommendation for each:
1. Where exactly does the button go in Stiahnuté, and what does the sheet look like?
2. "Older than N days": counted from downloadedAt, and is "everything except today" from local midnight?
3. Should a video's own sound be kept (extracted) when the video is removed, or only the separate sound downloads?
4. Any limit or warning when "Celý kanál" would remove a lot?

Reuse the existing deleter; don't write a second one. Keep the pure picking logic (files + rule -> what to remove / keep, with sizes) separate so it is unit-tested: each rule, sound kept, manual and unknown-origin kept, keepYoutube, files without a date, today versus yesterday around midnight.

Testing: unit tests, then a release build. For anything that deletes, use the test copy: ./gradlew clean assembleRelease -PappId=com.ta3.downloader.copy -PupdateUrl=http://127.0.0.1:1/none (its files go to Download/copy, grant MANAGE_EXTERNAL_STORAGE with appops; use ANDROID_SERIAL=1C211FDF6000D9 because adb lists the phone twice). Never run the clearing on the real app. Screenshot and critique each UI change on the phone. Check the phone is not playing before installing. Run /flicker-check on Stiahnuté and Nastavenia, but not its `pills` test.

Leave the untracked investigate-*.js, package*.json, assets/ and jniLibs/ out of commits: add files by name, never `git add` a whole folder. Don't push until I say merge.
