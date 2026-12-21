---
name: yt-gap
description: Measure the gap between the YouTube app and ours on the phone — missing flows, missing features, colours, gradients, text sizes and weights, places, motion and the videos listed — and list only what isn't accepted yet. Use when the user asks what is still different from YouTube, before and after work that copies YouTube, and instead of waiting for the user to report differences.
---

# YouTube gap

`gap.py` drives both apps on the user's phone with the same flows, takes screenshots, reads them (the phone's own reading of the
screen plus the Mac's text recognition, `ocr.swift`, built on first use) and records motion. Run with the flicker-check venv:

    cd .claude/skills/yt-gap
    ~/.cache/ta3-flicker/venv/bin/python gap.py run [--explore] [flow ...]   # all flows without names; ~1 min per flow
    ~/.cache/ta3-flicker/venv/bin/python gap.py compare <run dir>  # again after editing words.tsv / accepted.txt
    ~/.cache/ta3-flicker/venv/bin/python gap.py list

Results: `~/.cache/ta3-ytgap/<time>/report.txt` and `report.html` (side-by-side screenshots and motion strips). Exit code 1 = open findings.
Ask the user to leave the phone alone; if it is locked, ask them to unlock it. It mutes the phone and restores the volume.

## Files
- `flows.txt`: each flow twice, `name yt | steps` and `name ours | steps`. A step ours can't do → **missing flow**.
  `snap NAME [feed]` pairs screens by name; `rec NAME` … `endrec` pairs motion. `tap 'text' top|middle|bottom` limits where to look
  (a chip is `top`; our bottom tab Naživo must not stand in for YouTube's Live chip).
  `link URL` opens a video in the side's own app (the same video on both sides, so recommendations don't matter; the test video
  is the Costa Rica 4K one, `watch?v=LXb3EKWsInQ`). `skipads` waits out or skips YouTube's adverts (ours has none).
  `toshorts` scrolls the home page until the Shorts block's row gap (`g`) is at y 1512, found in the screenshot (`shorts.py`);
  `drag X1 Y1 X2 Y2 MS` is a swipe with exact numbers. Flow `shorts` records the block at five places (shorts1..5, 300 px apart).
  Flows `you` (the You tab) and `save` (the Save button; ours has none: reported as a missing flow) are there too.
- `--explore`: after every `snap` of YouTube's side (not ours) each clickable labelled thing in the header or list is tapped, one
  at a time (at most 25 per snap), what opens is screenshotted (`NAME~n.yt.png`) and read, then back. Labels that would change the
  user's YouTube account are never tapped (the list is `NEVER_TAP` in gap.py: subscribe, like, save, add to, create, download, turn
  on/off, autoplay …): never remove from it. Reported as **explore** unless words.tsv has `-` for the label or a flow taps it.
- `words.tsv`: YouTube's labels (English UI on the phone) → ours (Slovak), `-` = not needed. Patterns allowed (`* has new content`).
  A YouTube label must be found in ours in the same part of the screen (header / list / bottom bar), else **missing feature**.
  Unknown labels are listed under "Labels to classify": add them (ask the user when it isn't obvious whether we want it).
- `accepted.txt`: `id pattern | why` for differences the user accepted. Only the user accepts; never add one on your own.

## What each kind means, and its limits
- **colour**: plain surfaces (backgrounds, chips, bars) of YouTube with no near colour (ΔE > 3.5) in ours. Adverts are masked out.
- **gradient**: the plain background changing smoothly down the screen. Large flat thumbnails can look like one: check the picture.
- **font / weight / textcolour / place**: texts both screens show (same words, or through words.tsv). Height is the letters' body,
  so accents and tails don't count. Different videos on the two screens give few pairs.
- **feed**: titles on YouTube's screen missing from ours at the same place in the flow.
- **shorts**: the 2x2 Shorts block of the home page, found by the gap between its two rows. Per position (g = y of that gap) each
  tile is `moved` (its picture changes in more than half the seconds), `still`, or `off` (less than a quarter of it on screen).
  A finding where YouTube's and ours' tiles differ; report.txt and report.html carry the table per position.
- **explore**: what YouTube opens from each label of a screen (first three recognised lines, with the picture): a flow or feature
  ours doesn't have yet, or something to classify in words.tsv.
- **icon**: a small labelled button of YouTube against ours' button of the same word in the same zone (words.tsv): both cut at the
  middle of their darkest and lightest tenth, 32x32, overlap of the light shapes (ours also inverted) below 0.6. Picture: both, side by side.
- **placeholder**: ours shows a round picture with fewer than 6 colours (a letter or plain circle) where YouTube, within 40 dp, shows one
  with 6 or more. Round pictures are found in the screenshot (a ring of the page's colour around a disc that isn't).
- **motion**: duration and the way travelled at each tenth, from the first changing frame to the last; `motion:*:none` = ours jumps.
- Content differs between the two apps (personal recommendations, ads); compare layout and behaviour, not the exact videos, unless
  the finding is about the feed itself.

Before saying a part matches YouTube, run its flows and look at the pictures in report.html, not only the numbers.
