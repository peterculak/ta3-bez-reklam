# Downloads on the TVs ("Z telefónu"): the phone's protocol

The phone app shares its downloads with the TV apps on the home Wi-Fi: the Samsung app (`~/src/upc-player-tizen`, a tab)
and the LG app (`~/src/prehrajto/prehrajto-lg`, a chip). Both TV apps build against this document. Everything shown on
screen is in Slovak.

Phone code: `LanShare.kt` (server, list, pictures, code), `LanShareService.kt` (keeps it running), `player/LanHttp.kt`
(HTTP pieces it shares with casting, `player/TvFiles.kt`), `ui/LanShareCard.kt` (Nastavenia).

## Decisions (2026-12-24)

1. **When a phone serves**: whenever its switch is on and it is on Wi-Fi, also with the screen locked and the app closed. A
   foreground service (type `connectedDevice`) with a quiet notification "Zdieľa stiahnuté s TV". It starts when the switch
   is turned on, when the app opens, after the phone restarts and after the app updates. Wi-Fi and the CPU are kept awake only
   while a TV fetches and for 5 minutes after its last request.
2. **Who may connect**: a TV the user allowed on the phone. The TV asks (`/api/pair`), the phone shows Povoliť /
   Odmietnuť (a dialog when the app is open, else a notification, also on the lock screen). Allowed TVs are listed in
   Nastavenia with "Odobrať". (Changed 2026-12-24 from a 6-digit code: simpler.)
3. **No phone on the Wi-Fi**: the tab / chip is hidden.
4. **Two phones**: one grid of both, newest first, filtered by chips: phone (with two), channel, day (Dnes, Včera,
   Posledný týždeň, Staršie). With two phones a tile names its phone. (Changed 2026-12-24 from a row per phone.)
5. **Same episode on both phones**: shown once, played from the phone it is listed under.
6. **Delete from the TV**: no. The TV only lists and plays.

## Where

- Port **8765**, on the phone's Wi-Fi IPv4 address only (never mobile data, never a VPN address). Plain HTTP/1.1,
  one request per connection (`Connection: close`).
- Only downloaded files are served (the phone's "Stiahnuté"). Files fetched ahead of time ("Predstiahnuté") are not.

## Every answer

- `Access-Control-Allow-Origin: *`, `Access-Control-Allow-Methods: GET, HEAD, OPTIONS`,
  `Access-Control-Allow-Headers: Range, Content-Type`,
  `Access-Control-Expose-Headers: Content-Range, Content-Length, Accept-Ranges`, `Accept-Ranges: bytes`.
- `OPTIONS` on any path → `204` with the above (preflight; webOS packaged apps enforce CORS).
- Methods other than GET / HEAD / OPTIONS → `405`.
- Errors are JSON: `{"error": "<reason>"}`.

## Allowing a TV

Each TV makes, once, an id (16 hex) and a secret key (40 hex) and keeps them (`localStorage`). Every request except
`/api/info` and `/api/pair` carries the key: `?key=<key>`. It works the same for `fetch`, `<video src>` and `<img src>`,
which can't send headers.

| Answer | Meaning |
|---|---|
| `401 {"error":"pair"}` | this TV isn't allowed (yet, or was removed on the phone): ask with `/api/pair` |
| `429 {"error":"too_many"}` | 10 unknown keys from this address within 10 minutes: wait, try again later |

### `GET /api/pair?tv=<id>&key=<key>&name=<TV name>`

Asks the phone to allow this TV. The first request shows Povoliť / Odmietnuť on the phone; ask again every ~1.5 s with
the same values until it answers:

- `{"status":"pending"}`: not answered yet (a request stays open 2 minutes; another TV asking meanwhile waits its turn)
- `{"status":"ok"}`: allowed; the key now works
- `{"status":"declined"}`: the user said no; asking again within 2 minutes gets the same

Ask only when the user opens the TV's phone tab, not in the background.

## `GET /api/info` (no key)

```json
{ "id": "3f9c2a71d04b8e15", "name": "Pixel 6", "count": 42, "version": 1 }
```

- `id`: this install's id, random, stable (survives restarts, updates and address changes; a copy of the app's data restored
  onto another phone gets a new id). **Tell phones apart by `id`, never by address** (DHCP changes addresses).
- `name`: editable in Nastavenia ("Názov telefónu na TV"); default the phone's device name, else its model.
- `count`: number of downloads shared.
- `version`: protocol version, `1`. A TV should ignore a phone whose `version` it doesn't know (greater than it supports).
- `Cache-Control: no-store`.

This is the discovery probe: answering means "a phone with this app, sharing on".

## `GET /api/downloads?key=…`

```json
{
  "id": "3f9c2a71d04b8e15", "name": "Pixel 6", "version": 1,
  "downloads": [
    {
      "id": "a1b2c3d4e5f60718",
      "title": "V politike",
      "channel": "TA3",
      "show": "V politike",
      "date": "2026-12-23",
      "time": "19:00",
      "downloadedAt": 1766512345000,
      "durationSec": 2712,
      "sizeBytes": 734003200,
      "video": true,
      "mime": "video/mp4",
      "file": "/file/a1b2c3d4e5f60718",
      "pic": "/pic/a1b2c3d4e5f60718",
      "resumeSec": 610,
      "watched": false
    }
  ]
}
```

- Order: newest first, by broadcast day and time (the order of the phone's "Stiahnuté"); `downloadedAt` breaks ties.
- `id`: 16 hex characters, the same for the same episode on every phone (made from the episode's address and whether it is
  video). Use it to show an episode once across phones (decision 5) and in resume keys.
- `channel`, `show`: e.g. "TA3" / "V politike", "YouTube" / the channel's name. For something without a
  channel both carry the same text.
- `date`: usually `YYYY-MM-DD`; older entries may carry the source's own text. `time`: `HH:MM` or `null`.
- `durationSec`: `null` when not known yet (the phone reads it in the background; a later list has it).
- `video`: `true` for an `.mp4` file; `false` = sound only (`audio/mp4` or `audio/mpeg`): play it with its picture shown.
- `channelKey`: the app's own id of the channel ("ta3", "stvr24", "markiza"), null for YouTube and the like; helps a TV
  find the channel among its own (":24" is "STVR 24 HD").
- `logo`: the phone app's own logo of the channel (`/logo/youtube`, PNG, white on clear), null when it has none; for a
  channel the TV has no logo of its own.
- `file`, `pic`: paths on the same phone; add `?key=…`.
- `resumeSec`: where the phone's own player left it, `null` when not started or finished. A TV may start there when it has no
  position of its own.
- `watched`: played to (near) the end on the phone.
- `Cache-Control: no-store`.

## `GET /file/<id>?key=…`

The file. `Range` requests answer `206` with `Content-Range`; no `Range` → `200` whole; out of reach → `416`. `HEAD` works.
`Content-Type` is the file's (`video/mp4`, `audio/mp4`, `audio/mpeg`). Unknown or deleted id → `404`.

## `GET /pic/<id>?key=…`

The episode's picture as an image (`image/jpeg`, `image/png` or `image/webp`, as the source gave it), so the TV needs no
internet for it. Made once on the phone, sharp enough for a TV tile: YouTube's 1280×720 picture where it has one; else the stored
picture when it is at least 900 px wide; else, for a video, a frame of the file (720p, a fifth of the way in, later if
that frame is dark); else the stored picture as it is, or the cover inside a sound file. `Cache-Control: max-age=86400`. None at all → `404 {"error":"no_picture"}`: show a
plain tile.

## Finding phones (TV side)

- Look for **all** phones, not the first one found.
- First the addresses that answered before (`localStorage`), then a scan of the TV's own /24 on port 8765: `GET /api/info`,
  ~700 ms timeout, ~16 requests at a time. Again when the tab / chip is opened and when the last scan is older than a few
  minutes.
- Keep phones by `id`; when the same `id` answers from a new address, update its address.
- A phone that stops answering disappears from the screen without errors (decision 3: no phone → the tab / chip is hidden).

## `GET /api/stream/<id>?key=…`

The episode online, when that is sharper than the download (or the download is sound only):
`{"url": "/stream/<id>.m3u8" | "https://…", "height": 1080, "kind": "hls" | "mp4"}`, else `404 {"error":"no_stream"}`.
Finding it can take some seconds; it is kept 20 minutes. A `url` starting with `/` is on the phone (add `?key=`): a
playlist that has only the largest size, so the TV can't settle on a smaller one; its pieces come from the site.
YouTube isn't offered (its downloads are 720p, its streams need the phone). The TV plays this first and the file if it
fails or doesn't come within ~6 s.

Picture addresses (`pic`) carry a version (`/pic/<id>-3`): when pictures are made differently they get new addresses,
so a TV doesn't keep showing the old ones.

## Showing and playing (TV side)

- When the tab / chip opens: ask every phone that answers `401` (`/api/pair`), showing "Potvrďte pripojenie na telefóne
  <name>…" until it answers; "Pripojiť znova" asks again after a decline or no answer.
- One grid of every allowed phone's downloads, newest first (decision 4), filter chips: phone (with two phones), channel,
  day (Všetky dni, Dnes, Včera, Posledný týždeň, Staršie).
- An episode (`id`) is shown once, under the first phone that has it (decision 5).
- OK plays full screen through the app's plain player with resume; Back returns to the same tile.
- Resume keys include the phone: `phone:<phoneId>:<downloadId>`.
- No delete (decision 6).

## Trying it from the Mac

```sh
K=00112233445566778899aabbccddeeff00112233   # any 40 hex
curl -i http://<phone>:8765/api/info
curl "http://<phone>:8765/api/pair?tv=0123456789abcdef&key=$K&name=Mac"   # then Povoliť on the phone, ask again
curl -i "http://<phone>:8765/api/downloads?key=$K"
curl -s -o /dev/null -w '%{http_code} %{size_download}\n' -H 'Range: bytes=1000-1999' "http://<phone>:8765/file/<id>?key=$K"
curl -i -X OPTIONS http://<phone>:8765/api/downloads
vlc "http://<phone>:8765/file/<id>?key=$K"
```
