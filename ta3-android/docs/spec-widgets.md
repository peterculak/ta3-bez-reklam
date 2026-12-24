# Home screen widgets: latest downloads

The user asked for this on 2026-12-24 and decided:
- **Large widget**: one video per card, shown as a swipeable card stack (Android's StackView, flipped by swiping up or down).
- **Small widget**: one row of 3 videos with ‹ › arrows that page through them. Widgets can't scroll sideways, so this
  stands in for a horizontal scroll.
- **▶ plays without opening the app** (background playback with the usual notification and lock-screen controls).
  A tap anywhere else on a video **opens it in the app** (its page over Stiahnuté, as `vm.openDownloaded` does).

## What the widgets list
`newestByDownload(registry.filter { !it.isCached() }, limit = 20)` (ui/Utils.kt): the 20 most recently downloaded
files, newest first. Cached files (the ones saved by watching) are left out. Read the registry with
`DownloadManager(context).loadRegistry()`, which already drops files that no longer exist.

Per video:
- picture: `downloadedThumbnail(file)` (ui/Utils.kt), loaded with Coil's app loader (`coil.Coil.imageLoader(context)`,
  `execute`, `allowHardware(false)`). With no address, or if loading fails: a frame of the file from
  `MediaMetadataRetriever.getFrameAtTime(10_000_000)`. If that fails too: the plain dark card colour.
  Scale every bitmap down: 640×360 at most for the large card, 320×180 for the small slots.
- title: `file.title`, white.
- line 2: `channelLabel(file)` + `" · "` + `formatWhen(file.date, file.time.orEmpty())`, in #AAB0B8.
  Leave out the `formatWhen` part when it comes back blank.

## Files to add
All new code goes in package `com.ta3.downloader.widget` (app/src/main/java/com/ta3/downloader/widget/).

1. `WidgetData.kt`: `object WidgetData` with
   - `suspend fun items(context): List<DownloadedFile>` (the list above),
   - `fun picture(context, file, w, h): Bitmap?` (blocking; call it only off the main thread).
2. `LargeWidget.kt`: `class LargeWidgetProvider : AppWidgetProvider` plus `class LargeWidgetService : RemoteViewsService`
   and its factory.
   - The provider sets the StackView's remote adapter to `LargeWidgetService`, its empty view and
     `setPendingIntentTemplate` (see Actions).
   - `onDataSetChanged` in the factory loads the items with `runBlocking`. `getViewAt` builds one card and loads its
     picture synchronously (both run on the binder thread, which is allowed).
   - Each card's fill-in intent carries `EXTRA_PATH` and `EXTRA_ACTION` (play or open): the ▶ button gets one, the
     rest of the card the other.
   - `getLoadingView()` returns a card in the dark card colour with no text, so there is no white flash.
   - `hasStableIds = true`, with the id taken from `localPath.hashCode()`.
3. `SmallWidget.kt`: `class SmallWidgetProvider : AppWidgetProvider` (no collection; the 3 slots are plain RemoteViews).
   - It keeps the current page per `appWidgetId` in the SharedPreferences file `widgets` (key `page_<id>`).
   - The arrows are broadcasts to the provider itself (`ACTION_PAGE`, extras id and delta ±1). It changes the page,
     clamps it to the range, and rebuilds the widget.
   - `onUpdate` and the page change run in `goAsync()` plus a coroutine on `Dispatchers.IO`, because pictures load
     from the network or disk. Call `finish()` in `finally`.
   - Hide ‹ on the first page and › on the last (`View.INVISIBLE`, so the slots don't move). A slot with no video is
     INVISIBLE too. `onDeleted` removes the page key.
4. `WidgetActionActivity.kt`: an activity with no UI that both widgets' taps go to. It is needed because a fill-in
   intent can't change which component it goes to, and an activity in the foreground may start the playback service.
   In `onCreate`, before any `setContentView`:
   - read `EXTRA_PATH` and `EXTRA_ACTION`; if nothing matches (file gone): show the toast `Súbor sa nenašiel` and finish;
   - **play**: `Playback.playFiles(applicationContext, items, from = file, open = false)`, where `items` is the widget's
     list, so the rest of it plays next. Then `finish()`;
   - **open**: start MainActivity with action `MainActivity.ACTION_OPEN_DOWNLOAD`, extra `EXTRA_PATH`, and flags
     `NEW_TASK | CLEAR_TOP | SINGLE_TOP`. Then `finish()`;
   - call `overridePendingTransition(0, 0)`, or `overrideActivityTransition` on API 34 and up, so nothing animates.
   - The items come from `WidgetData.items`, read with `runBlocking`. The registry is a small JSON file; it can stay
     on the main thread here.
5. `Widgets.kt`: `object Widgets { fun refresh(context) }`. It calls `notifyAppWidgetViewDataChanged` for every large
   widget's StackView, and sends an `ACTION_APPWIDGET_UPDATE` broadcast with every small widget's ids. Both do nothing
   when the user has no such widget.

## Actions (PendingIntents)
- **Large widget**: one template, `PendingIntent.getActivity(context, 0, Intent(context, WidgetActionActivity), FLAG_MUTABLE | FLAG_UPDATE_CURRENT)`.
  The fill-in intents set the extras, plus `data = Uri.parse("ta3widget://<action>/<hash of path>")` so each one is unique.
- **Small widget**: every slot and ▶ gets its own `getActivity` with `FLAG_IMMUTABLE` and a distinct request code
  (`appWidgetId * 100 + slot * 2 + (0 = open, 1 = play)`), and the same kind of `data` URI.
- **Empty widget** (no downloads): text `Zatiaľ nič stiahnuté`, centred, in #AAB0B8. Tapping it opens MainActivity
  (launcher intent).

## MainActivity / MainViewModel changes
- Add `const val ACTION_OPEN_DOWNLOAD = "com.ta3.downloader.OPEN_DOWNLOAD"` to `MainActivity.Companion`. Add it to the
  set in `if (savedInstanceState == null || intent?.action !in setOf(...))`, so that turning the phone doesn't open it again.
- In `handleIntent`: on `ACTION_OPEN_DOWNLOAD`, call `viewModel.openDownloadedPath(this, path)`.
- New in MainViewModel: `fun openDownloadedPath(context, path)`. It launches in viewModelScope. If
  `_state.value.downloadedFiles` doesn't contain the path, it loads `downloadManager.loadRegistry()` into the state.
  Then it calls the existing `openDownloaded(context, file)` (if the file isn't there, `openDownloaded` already shows
  the toast).

## Keeping widgets up to date
- At the end of `DownloadManager.saveRegistryInternal`, call `Widgets.refresh(context)`. Wrap it in runCatching: a
  widget must never break a download. Every add and delete goes through that function.
- In `widget_*_info.xml`: `updatePeriodMillis="0"`. Nothing polls.

## Layouts and look
Colours follow the app (Prime): card background #00050D, text white and #AAB0B8. Add `values/widget_colors.xml` if
there isn't one already.
- **Corners**: background drawable `widget_bg.xml` with 16 dp corners, plus `android:clipToOutline="true"` on the root
  (API 31+). On API 31 and up the radius is `@android:dimen/system_app_widget_background_radius`
  (`values-v31/widget_dimens.xml`); otherwise 16 dp.
- **Large card** (`widget_large_card.xml`):
  - a FrameLayout filling the cell, with the picture in an ImageView, `centerCrop`, match_parent;
  - a bottom gradient drawable `widget_scrim.xml` (transparent → #E600050D) covering the lower 60%, done as an
    `<inset android:insetTop="40%">` around the gradient on a match_parent view (RemoteViews has no percent heights);
  - bottom-left, with 14 dp padding: the title (16 sp, bold, white, maxLines 2, ellipsize end) and line 2 under it
    (12 sp, maxLines 1);
  - bottom-right: the ▶ button, a 44 dp white circle (`widget_play_bg.xml`) holding a black play triangle vector
    (`ic_widget_play.xml`, 22 dp). The text block's end margin is 58 dp, so it never runs under the button.
- **Large widget root** (`widget_large.xml`): the StackView (`android:loopViews="false"`) plus an empty TextView.
  The provider info: minWidth 250dp, minHeight 180dp, targetCellWidth 4, targetCellHeight 3, resizeMode
  horizontal|vertical, previewLayout pointing at a static `widget_large_preview.xml` (one card with a dark picture
  stand-in and the texts "Najnovšie stiahnuté" / "TA3 · Dnes 19:00"), description `@string/widget_large_desc`.
- **Small widget** (`widget_small.xml`): a horizontal LinearLayout with 8 dp padding:
  - a ‹ ImageButton (28 dp wide, white chevron vector, transparent background);
  - 3 equal-weight slots written out directly in `widget_small.xml` (no `<include>`, no separate slot layout:
    RemoteViews finds views by id, so every child id must be unique). Ids per slot n = 0..2: `slotN` (slot root,
    the open tap), `pictureN`, `playN`, `titleN`. Each slot is a vertical LinearLayout:
    - a FrameLayout with the picture (16:9, set by fixed height 56 dp + centerCrop, 8 dp corners via `widget_thumb_bg`
      and clipToOutline) and in its bottom-right corner a 24 dp white circle with an 12 dp black ▶ (`play` id);
    - the title under it: 11 sp, white, maxLines 2, lineSpacing tight;
  - a › ImageButton.

  The provider info: minWidth 250dp, minHeight 110dp, targetCellWidth 4, targetCellHeight 2, resizeMode horizontal,
  previewLayout `widget_small_preview.xml` (3 dark slots with stand-in titles).
- Names in the widget picker (strings.xml): `widget_large_label` = "Najnovšie stiahnuté",
  `widget_small_label` = "Stiahnuté – rad", with the descriptions "Posledné stiahnuté videá, jedno na kartu" and
  "Posledné stiahnuté videá v rade".

## Manifest
- Two `<receiver>`s (exported="true", intent-filter `android.appwidget.action.APPWIDGET_UPDATE`, meta-data
  `android.appwidget.provider` → `@xml/widget_large_info` / `@xml/widget_small_info`, `android:label` → the strings
  above).
- The service: `<service android:name=".widget.LargeWidgetService" android:permission="android.permission.BIND_REMOTEVIEWS" android:exported="false"/>`.
- The activity: `<activity android:name=".widget.WidgetActionActivity" android:exported="false"
  android:theme="@android:style/Theme.Translucent.NoTitleBar" android:excludeFromRecents="true" android:noHistory="true"
  android:taskAffinity="" android:launchMode="singleInstance"/>`.
- R8: providers, services and activities named in the manifest are kept automatically. If the release build crashes
  anyway, add keep rules in proguard-rules.pro.

## Done check (release build on the phone, `make` or the project's usual release install)
Test on the phone, not the emulator. If the phone is locked, ask the user to unlock it.
1. Add both widgets from the launcher's widget picker (adb can't do this: ask the user to place them, then screenshot
   with `adb exec-out screencap -p`). The previews in the picker look like the widgets.
2. Large: the newest download is on top, with picture, title and line 2. Swiping flips to the next. Long titles at the
   user's large font scale stay within 2 lines and never run under ▶.
3. Small: 3 videos, ‹ hidden on the first page; › pages to videos 4–6; on the last page › is hidden.
4. ▶ on either widget, with the app swiped away from Recents first: sound starts within ~2 s, the notification
   appears, the app does NOT come to the front, and the next item in the queue is the next widget video.
   **If playback doesn't start this way, stop and report. Don't make up a workaround.**
5. Tapping a card or slot: the app opens on that video's page over Stiahnuté, playing it, with the bottom tabs kept.
   Do this both with the app closed (cold) and with it in the background.
6. Download a new episode, or delete one in Stiahnuté: both widgets update without being touched.
7. Delete every download (or use a fresh copy build): the empty text shows.
8. Every screenshot is critiqued for clipping, overlap, alignment and readability before reporting.
