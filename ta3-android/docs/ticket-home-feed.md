# Ticket: what is on Domov, chosen in Nastavenia

Asked for on 2026-12-27, split off from the recording release. Built on `feat/home-feed`, tried on the phone, not released (the phone's real app runs this build, as version 2.1.369, since 2026-12-27).

| Part | State |
|---|---|
| Switches: Nastavenia → "Čo je na Domove" | works on the phone |
| JOJ's and JOJ24's newest episodes | works on the phone |
| Videos of the YouTube subscriptions | works, seen in the signed-in real app |
| Only YouTube on: Domov is the YouTube home page | works, seen in the signed-in real app |

## How it works

- `ui/HomeSections.kt`: a switch each for Pokračovať, Naživo, Stiahnuté, short shows (under 10 min), every channel and YouTube. What is
  turned **off** is kept, so a channel added later is on by itself. Short downloads and recordings of one's own stay.
- `JojFeed`: the first page of each show that still gets episodes (about 20 of 137), checked every five minutes like the other feeds.
  JOJ gives only the day of an episode; its programme (`JojGuide.firstRuns`) has the time of the first run, for the last few days.
  What the site says about paid episodes is remembered for six hours, or each check would ask some 200 times.
- `Joj24Feed`: the first page of each JOJ24 show, three at a time; articles read once aren't read again.
- `YtSubsFeed`: the subscriptions without live streams and Shorts; exact times for the last seven days. Nothing of it stays after signing out.
- **YouTube as the only channel** (`onlyYouTube`, signed in): Domov is `YouTubeHome(onHome = true)`, the page of Kanály → YouTube with Domov's header:
  recommendations under "Všetko", then Odbery, Hudba, Naživo, Podcasty, Viac. Pokračovať and the live TV card stay on top while they are on;
  downloads aren't mixed in. "Vypnúť všetky" in the card turns all channels off at once.
- **The YouTube chip** (signed in): the same page, on its feed at once, with Odbery, Hudba, Naživo, Podcasty and Viac beside the chip while it is
  chosen. One header stands over both faces of Domov (`HeaderPlace`), so its glass slides on. It was a `movableContentOf` at first: after it had
  moved, opening a Short crashed the app (Compose's count of the page was wrong). Don't move it again.
- **"Všetko"** mixes YouTube's home feed in (`ui/HomeMix.kt`: one after every two of the newest, Shorts after the third card and then every 12);
  switches "Odporúčané z YouTube" and "Shorts". Recommended videos don't download by playing in the list (`PageCards.passing`).
- **"Televízie"** beside it: only the TV channels and their downloads, with the live card; there when Domov also has YouTube or Prehraj.to and at least two TV channels.
- **Telling about it**: "Upraviť Domov" (blue, last in the row of pills) opens "Čo je na Domove" in Nastavenia, open and lit up; back leads to Domov.
  A notice over Domov says it once (`OnceNotice`: up to three runs until answered, or until any of the switches is used); signed out it offers the sign-in.
- A feed says its `tabs`, so it needn't be made of `ShowChannel`s.

## Decided 2026-12-27

JOJ24's shows belong there, and so do all the short daily ones; both can be turned off.

## Left

- Back from a YouTube channel opened on Domov goes to the YouTube page and then to Domov, as with the other channels.
