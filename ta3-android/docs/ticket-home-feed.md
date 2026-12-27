# Ticket: what is on Domov, chosen in Nastavenia

Open. Asked for on 2026-12-27, split off from the recording release.

1. **JOJ's newest episodes on Domov**, among those of TA3, STVR and Markíza. Today JOJ is there only as a list of its shows.
2. **Videos of the YouTube subscriptions on Domov** as well.
3. **Switches in Nastavenia** for the sections of Domov: which are shown (Pokračovať, Naživo, Stiahnuté, each channel, YouTube).

## Started

JOJ's part (1) is written and compiles, but was never run: local branch `feat/home-feed`, one commit on top of the release.

- `JojFeed`: the first page of each show that still gets episodes (about 20 of 137), checked every five minutes like the other feeds.
- JOJ gives only the day of an episode. Its programme (`JojGuide.firstRuns`) has the time of the first run, for the last few days.
- What the site says about paid episodes is remembered for six hours, or each check would ask some 200 times.
- `channelOf` then knows JOJ's shows by title, so cards, downloads and the player show the channel's name and logo.

## To decide

- Whether JOJ24's shows belong there too.
- Short daily ones (Šport 7 min, Najlepšie počasie 5 min): all of them, or only longer episodes.
