<!-- GitHub shows this file instead of the README.md in the root, which stays upstream's. -->
# Curl Player

A video player for Android TV, tablets and phones that helps you learn a language from films and series. Pause on a
subtitle, pick a word, and see its dictionary entry and a translation of the whole line. One more press saves it as a
flashcard.

Curl Player is a personal fork of [mpvNova](https://github.com/Laskco/mpvNova), which is built on
[mpv-android](https://github.com/mpv-android/mpv-android) and [mpv](https://github.com/mpv-player/mpv). The player itself
is their work; please don't send them problems with this fork.

## What it adds

- **Words from subtitles:** pick a word or a phrase with the remote or by touch. It shows meanings by part of speech,
  irregular forms, pronunciation and a translation of the line.
- **Flashcards:** saved words go to [AnkiDroid](https://github.com/ankidroid/Anki-Android), with the sentence they came
  from and recordings of the word.
- **Curl Cards (optional):** a private Telegram app for reviewing the same words. You run the server yourself: see
  [cards/PLAN.md](../cards/PLAN.md).
- **Touch controls** for tablets and phones.

English to Russian is the best covered pair; other languages work with fewer extras.

## Install

Download the file for your device from the [latest release](https://github.com/bmbklt/curl-player/releases/latest):

| File | For |
|---|---|
| `curl-player-armeabi-v7a.apk` | Most TV boxes, such as Mi Box S |
| `curl-player-arm64-v8a.apk` | Most phones and tablets, newer TV devices |
| `curl-player-universal.apk` | Any device, if you're not sure (bigger) |

Later versions install from the app: **Settings → App updates**.

`SHA256SUMS.txt` in each release lists the checksums of the files. Releases are built from this repository by
[GitHub Actions](workflows/curl-player-release.yml).

## Build it yourself

See [BUILDING_LINGO.md](../BUILDING_LINGO.md).

## Licence

GPL-3.0, like mpvNova: see [LICENSE](../LICENSE) and [COPYING.GPLv3](../COPYING.GPLv3).
