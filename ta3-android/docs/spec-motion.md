# Motion plan (user, 2026-12-13)

Material 3 calls this a **container transform**; in Compose it is built with shared elements / shared bounds.

Goal: what you tap moves and grows into the next page, and Back reverses it. Nothing else jumps.

0. Finish the current work first. Loading places, JOJ and the pills are confirmed by the user and committed, so the motion work starts clean.
1. Foundation. Check that the app's Compose version supports shared elements and how they fit our own page switching (`Screens` in DownloaderApp.kt). Put all durations and curves in one place, based on Material 3's motion values.
2. First transition: show tile → show page. The tile's picture grows into the large picture on top while the rest fades in, and Back shrinks it into the same tile. Some shows have no large top picture: there it grows into the first episode's picture or just blends. The user judges it on the phone before anything else is built.
   The same for JOJ posters. These are tall and the top picture is wide, often a different image, so the box grows while the two pictures blend.
3. Review the app against Material 3's transition patterns (the user's wish; the original text of steps 3 and 4 is lost). For each place where one screen follows another, say which pattern fits: container transform, forward and backward, lateral, top level, enter and exit. The user gets the list and chooses. Material's "fade through" empties the screen between two pages, which the user has rejected: pages keep blending directly.
4. Channel tile → channel page. The tile grows into the page (container transform).
5. Film poster → film page. The hardest: the top of that page is the player, which already has its own movement to the corner.
6. Small movements. Examples: descriptions opening smoothly, the selected pill sliding.
7. Material 3 check. Button sizes (some are 40–44 dp, 48 is recommended), text sizes and spacing. The user gets a list and chooses; the Prime-style look stays.

## Rules for every step
- The tap responds at once, and Back works in the middle of a movement.
- It stays smooth on a release build on the user's phone.
- Bottom tabs keep blending, since nothing there grows into anything.
- `/flicker-check` learns to accept intended movement but still reports jumps and blanks.

Main risk: opening a page already takes a moment because it is built first, and a growing picture makes any delay easier to see. That is why step 2 is a trial.

## Now
After the current work is committed: steps 1 and 2 only, then the user tries it on the phone.
