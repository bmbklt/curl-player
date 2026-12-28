# mpvNova Lingo: plan

A personal fork of [mpvNova](https://github.com/Laskco/mpvNova) for learning languages from films and series on Android TV.

**Flow:** play a video (Jellyfin, a network share, a local file) with original audio and subtitles → long-press **OK** → playback pauses and the subtitle line appears as selectable words → **Left/Right** picks a word (hold to extend to a phrase) → **OK** shows the dictionary entry for the word (meanings by part of speech, transcription, irregular forms) together with a Google translation of the whole line → **OK** again saves it on the TV and adds a card to AnkiDroid → **Back** returns to playback.

**Target device:** Android TV box, Android 9 / API 28, **32-bit only (`armeabi-v7a`)**, OpenGL ES 2, Google Play services present.

## Decisions

| Topic | Decision |
|---|---|
| Integration | Built into the player (fork), not a separate app |
| App identity | `app.mpvnova.lingo` (debug: `app.mpvnova.lingo.debug`), name "Curl Player"; launcher icon "Курл плеер" in app/src/lingo/res (drawn by app/src/lingo/make_icons.py, added to debug and release in app/lingo.gradle); TV banner "Курл плеер" in the debug/release res. Installs next to upstream mpvNova |
| Word lookup | Google's unofficial free endpoint with `dt=bd` (meanings by part of speech, `base_form`) and `dt=rm` (pronunciation hint). No key. Offline fallback: ML Kit one-word translation. Yandex dropped: its free Dictionary API is gone and Yandex Translate is paid and has no dictionary entries |
| Irregular forms / lemma | Built-in English irregular-verb list (blow · blew · blown; blew → blow) plus simple suffix rules (-s, -ed, -ing) to find the dictionary form |
| Phrase / line translation | Google Translate via the unofficial free endpoint (no key). Chosen knowingly: it can be rate-limited or stop working, so it sits behind the `Translator` interface and can be swapped for the official Cloud Translation API or DeepL |
| Line translation timing | Shown automatically with every word lookup, so the fitting meaning is visible |
| LLM / LM Studio | Dropped (2026-12-20): user won't run LM Studio |
| Anki | Save locally first, then push to AnkiDroid on the TV (syncs to AnkiWeb) |
| Card fields (v1) | Term, translation, subtitle sentence, source (title + timestamp), languages |
| Languages | **Not hard-coded.** v1 = English → Russian, but French, Spanish, etc. → Russian and the reverse must work without code changes beyond config |
| Translators | **Pluggable.** Two roles: DICTIONARY (word → entry) and TRANSLATE (phrase/line → text). Google unofficial for both roles, ML Kit as the offline fallback; official Google, DeepL, Wiktionary, etc. are new provider classes |

## Architecture (designed for many languages and translators)

All fork code lives in a new package `app.mpvnova.player.lingo` and new files. Upstream files get only small hooks (a few lines each) so rebasing stays cheap.

```
lingo/
  LingoController.kt        word-mode state machine, wires the pieces together (one hook into MPVActivity)
  subtitle/
    SubtitleLineSource.kt   observes mpv sub-text / secondary-sub-text / sub-start / sub-end, strips ASS tags
    SubtitleLanguage.kt     source language from the current track's `lang` (track-list), per-video manual override
  text/
    Tokenizer.kt            interface: tokens with offsets; word vs punctuation
    Tokenizer.kt            BreakIteratorTokenizer: java.text.BreakIterator (ICU on Android) + explicit apostrophe/hyphen joining, SDH [..]/(..) not selectable
  translate/
    LanguagePair.kt         BCP-47 source + target (e.g. en → ru, fr → ru, ru → es)
    Translation.kt          LanguagePair, DictionaryEntry (term, translation, base form, pronunciation, senses),
                            interfaces Dictionary (word -> entry) and Translator (text -> text, offline flag)
    LookupService.kt        ordered provider chains per role with fallback, cache, word entry + line in parallel
    providers/
      GoogleWebTranslator.kt  unofficial translate.googleapis.com endpoint (client=gtx), no key; is both a
                            Dictionary and a Translator. Needs a non-"Dalvik" User-Agent (else 302 to a block page)
      OfflineTranslator.kt  offline fallback, private builds only: MlKitTranslator.kt in app/src/offline, nothing in
                            app/src/noOffline (switch: `lingo.offlineTranslation`, app/lingo.gradle)
      GoogleCloudTranslator.kt / DeepLTranslator.kt  later, if the unofficial endpoint breaks
  morph/
    WordForms.kt            per-language forms; EnglishForms = irregular verbs table (base form, forms to display)
  store/
    LingoDb.kt              SQLiteOpenHelper (no Room/KSP); v1 lookup_cache, v2 saved_term (unique per pair + term)
    SavedTerm.kt            term (dictionary form), selection, translation, senses, forms, pronunciation, sentence,
                            sentence translation, media title + position, created_at, anki_note_id (null = pending)
    LearningStore.kt        save locally first, then export; failed exports stay pending and are retried
  anki/
    CardExporter.kt         interface + ExportResult (AnkiDroid now; AnkiConnect possible later)
    AnkiNote.kt             note type "mpvNova Lingo v2" (fields incl. Transcription and Audio, card template, CSS);
                            one deck from settings (default «Колодочка»); tags Curl_Player, lang::en-ru, show,
                            show::S01E01; plain Kotlin, unit tested
    MediaTags.kt            show / film name and SxxEyy from the media title ("Друзья · S1 E1", "Show.S02E14.mkv")
    PronunciationAudio.kt   card audio on Save: WooordHunt US + UK recordings (English words), Google Translate's
                            voice as the fallback; files go to AnkiDroid's media via a FileProvider URI
    AnkiDroidExporter.kt    AnkiDroid's content provider used directly (no JitPack / GPL API library);
                            needs the runtime permission com.ichi2.anki.permission.READ_WRITE_DATABASE
    AnkiInstallPrompt.kt    AnkiDroid missing: dialog with "Open Google Play" (GitHub APK link on TV, where Play
                            usually lacks it) or "Don't add words to Anki"; from Save (once per playback), the
                            player button and the settings actions
  cards/                    second destination: Curl Cards, the server behind the Telegram bot (cards/ in the repo root)
    CurlCardsApi.kt         player API client; anything that isn't Curl Cards' own JSON answer counts as offline
    CurlCardsExporter.kt    SavedTerm → card JSON + the same recordings AnkiDroid gets
    CurlCardsAccount.kt     server + device token; CurlCardsPairingDialog.kt shows the code for the bot
  SaveFlow.kt               save on a background thread, status in the panel, permission request,
                            retry of pending words whenever the player resumes
  PlayerTouch.kt            phones/tablets (upstream has no touch in the player): tap on the lower 40% (subtitles)
                            pauses and opens word mode with the line translation requested at once; other taps
                            show/hide the controls with a centre play/pause button; double tap left/right =
                            previous/next subtitle line (touch/LineSkip.kt), middle = play/pause. Listens on
                            binding.outside, so no upstream hook
  transcribe/                Russian-letter transcription ("hello" [хэло́у]) from Google's respelling; registry per
                            language pair, only en→ru so far; setting to show the original instead
  speech/Pronouncer.kt      speaker button in the translation panel (touch): device text-to-speech in the subtitle's
                            language (TTS_SERVICE query in the manifest), Google Translate's online voice when the
                            engine has no voice for it
  subtitle/PlaylistSubtitles.kt
                            series from other apps come as a playlist ("video_list" + "video_list.subtitles", one Bundle
                            of uris/names per episode); ExternalPlayerActivity drops those, so the playing episode's
                            subtitles are copied into "subs"/"subs.name" first (one-line hook in startPlayer)
  cast/                     "Play on TV": a phone sends the stream it plays (link, title, position, external
                            subtitles); the TV opens the link itself, nothing runs through the phone
    CastStream.kt           the message; only network links, never files of the TV
    CastServer.kt           TV: tiny HTTP server, port 45871 (GET /curl-cast, POST /curl-cast/play + phone token)
    CastClient.kt           phone: asks every address of its /24 network (no mDNS: many routers drop it), sends
    CastReceiver(Service).kt  TV: foreground service, on by default on TVs, also after boot and updates; hook in
                            MpvNovaApplication. Android 10+ lets it open the player only while the app is open
    CastApproval.kt         TV: asks once per phone ("Allow"), then remembers a hash of its token (CastPairings.kt)
    CastPlayback.kt         TV: wakes the screen, closes a film still playing (libmpv is one per process), plays
    CastDialog.kt           phone: list of TVs; button LINGO_CAST in the player bar, hidden on TVs
    CastRelay(Service).kt   phone: passes streams from an app's own 127.0.0.1 server (LampaX, TorrServer) on to
                            the TV; only that TV may connect, only GET; ends after 30 min without requests
  launch/                   what the app that opens a video sends along with the link
    StreamHeaders.kt        its HTTP headers (`headers`), for servers that refuse the link without them
    StreamQualities.kt      its other qualities of the same video (LampaX: `X-DDD-Quality`)
    StreamLaunch.kt         applies the headers; plays a lower quality when the device has no decoder for the codec
    LaunchExtras.kt         passes both to the player; the answer the way DDD Player gives it
  torrent/                  magnet links from other apps, played through the TorrServe app's server (127.0.0.1:8090)
    TorrentActivity.kt      progress panel; starts TorrServe if needed, opens the player, answers the calling app
    TorrentChoice.kt        which file is the wanted episode (DDD extras, S01E02 marks, plain numbers), else asks
    TorrServer.kt           HTTP client
  youtube/                  "YouTube" tab on phones and tablets (hidden on TVs): search, history, videos without ads
    YouTubeFragment.kt      the tab; YouTubeAdapter.kt, Thumbnails.kt: its list
    YouTube.kt              search and links through NewPipe Extractor (no account, no key). One subtitle track in the
                            language being learned (the "no language" setting): written by people, else automatic
    YouTubeHttp.kt          the extractor's network side
    HlsManifest.kt          picks one quality and the original sound; the whole list takes FFmpeg 8-12 s to open,
                            the two links under 1 s
    Captions.kt             YouTube's captions as SubRip; automatic ones are put together again into sentences
    CaptionFiles.kt         downloads captions once and keeps them; CaptionPause.kt: after a refusal (HTTP 429) nobody
                            asks again for 5, 10, 20, 40, then 60 min, separately for each network
    LateSubtitles.kt        captions that didn't come at the start: asks again during the video and adds them
    YouTubeHistory.kt       searches, watched videos and positions, on the device only (prefs "lingo_youtube")
    YouTubePlayback.kt      opens the player for an answer, like another app would, so the links (dead within hours)
                            stay out of "Recent"; the sound goes in as mpv's `audio-files`
  PlaybackDebugLog.kt       debug builds: logs the launching intent and mpv's subtitle tracks (tag LingoLaunch)
  subtitle/ExternalSubtitleLabel.kt
                            title + language for subtitles other apps pass ("subs" / "subs.name"); hook in
                            MPVActivityIntentHelpers.addIntentSubtitles (upstream ignored subs.name, so mpv named
                            tracks after the URL query, e.g. "?token=…,label=English SDH")
  ui/
    WordPickerOverlay.kt    line with highlighted selection; D-pad keys, or touch: tap a word, drag for a phrase,
                            tap outside the panels to resume
    TranslationPanel.kt     dictionary entry + line translation, status, Save button (touch only)
    LingoUiScale.kt         text/spacing factor: 1 on TVs and tablets, ~0.75 on phones
  settings/
    LingoSettings.kt        all Lingo switches in their own prefs file "lingo"; later provider order per role, DeepL/Google keys
    LingoPreferenceFragment.kt  "Изучение языка" settings card (first in Settings): lookup on/off, target and fallback
                            language, line translation, offline fallback, Anki on/off, deck, sync on exit, player
                            button, saved-words list with delete, send pending, clear cache
```

Rules that keep the multi-language path open:
- Nothing assumes English: no `split(" ")`. Tokenizing, lemma hints and prompts all take a `LanguagePair`.
- The source language comes from the subtitle track metadata and falls back to a setting. The target language is a setting (default `ru`).
- Every stored term records its language pair. Anki cards carry it as a `lang::<src>-<tgt>` tag (one deck for all).
- Providers state which pairs they support. The registry skips ones that can't serve the current pair, e.g. a missing ML Kit model triggers a download, or a failing online provider falls back to ML Kit.
- Typing API keys and URLs with a remote is painful, so settings can also be set with `adb shell am broadcast` (debug builds) or imported from a small JSON file.

## Phases

| # | Phase | Done when | Est. tokens |
|---|---|---|---|
| 0 | Build tools, first build, rename, install on the box | ✅ Done: fork builds, installs as "mpvNova Lingo (debug)" next to mpvNova, plays Jellyfin video with subtitles | 1–2M |
| 1 | `SubtitleLineSource` + `SubtitleLanguage` | ✅ Done: current line, timing and language (`en`) appear in logcat (`adb logcat -s Lingo:D`) as the video plays; secondary track verified (`ru`) | 0.5–1M |
| 2 | Word mode: `LingoController`, `WordMode`, `BreakIteratorTokenizer`, `WordPickerOverlay`, key hook | ✅ Done: long-press OK (controls hidden) opens word mode; ◀ ▶ word, ▲ ▼ phrase, OK confirm (placeholder toast), Back closes (stays paused), Play/Pause closes and resumes; short OK still toggles pause; with controls shown OK behaves as upstream; confirmed with the real remote | 2–4M |
| 3 | `Dictionary` + `Translator` interfaces, `LookupService`, Google (unofficial) + ML Kit fallback, cache, `EnglishForms`, `TranslationPanel` | ✅ Done on the box (word ~1 s, line ~1.5 s, cached repeat instant); offline ML Kit path covered by unit tests only; confirmed with the real remote. Goal was: OK on "blow" shows meanings by part of speech, transcription and blow · blew · blown; "blew" finds "blow"; the line's Google translation appears too; offline shows ML Kit's one-word translation; adding a provider = one new class | 2–3M |
| 4 | `LingoDb` v2, `LearningStore`, `AnkiNote`, `AnkiDroidExporter`, `SaveFlow` | ✅ On the box: OK on a shown lookup saves it, first save asks for AnkiDroid access, pending words go to AnkiDroid as soon as it's granted, deck "Lingo::English"; user confirmed after an AnkiWeb sync. Saved-words list moved to phase 5 | 2–4M |
| 5 | Polish | Done on the device: settings card with every Lingo option, saved-words list (delete, send pending to AnkiDroid), translation cache clearing; AnkiDroid button in the player bar (after audio, can be hidden/reordered like upstream buttons, auto-hidden if AnkiDroid isn't installed); optional AnkiWeb sync on player exit (off by default); "Курл плеер" launcher banner; upstream updater off (`BuildConfig.UPSTREAM_UPDATES`); build + rebase guide in BUILDING_LINGO.md. Already handled: no line / picture-based subtitles (toast), two-line cues. Still open: touch support for phones/tablets | 1–2M |
| 5b | Phones and tablets | Done (tested in the Pixel 2 emulator, Android 12): one tap on the subtitles pauses and shows the line translation, tap a word / drag over words to look up, Save button, tap the video to resume, Back closes (also via the back dispatcher for Android 16 gesture Back); taps elsewhere toggle the player controls (upstream has no touch support in the player); AnkiDroid install prompt (also on TV). A capitalised word at the start of a sentence is looked up in lowercase first (back to the capitalised form if that finds nothing, so names still work); when the dictionary's meanings miss the plain translation, it is shown above them ("are" → являются, noun ар). Known: the system nav bar can stay visible after a dialog on phones | ~2M |
| 5c | Phone/tablet polish | Centre play/pause button, double-tap previous/next line (replay the current line when well into it, 10 s seeks without subtitles), names for subtitles from other apps, launch debug log. Tested in the emulator; subtitle names confirmed on the tablet. Series from other apps: subtitles arrive per episode in its playlist, now picked up. Pronunciation button (touch) | ~3M |
| 5d | Pronunciation and richer cards | Speaker button in the translation panel (touch); series from other apps get their per-episode subtitles; Russian-letter transcription; cards with WooordHunt US + UK audio (Google voice fallback) and a Transcription field; deck «Колодочка»; show and episode tags; app renamed "Curl Player" with a "Курл плеер" icon. All confirmed on the tablet | ~3M |
| 5e | Play on TV | Built and tested between two emulators (Android 12 phone, Android 9 as the TV): first-time question, known phone, film already playing, screen off, reboot, settings. Works from a real phone to the Mi Box with HDRezka. Streams from a server on the phone itself (LampaX) go through CastRelay: tested in the emulator, still to do with LampaX on the real phone. Not covered: files on the phone and network shares | |
| 5f | YouTube on phones | Tab with search, history, quality; subtitles and word lookup as in any video. Tested in the emulator over the home network; still to do: a real phone on mobile data. Not covered: "Share" from the YouTube app (a pasted link works), "Play on TV" | 2-4M |
| 6 | (later) official Google / DeepL / offline Wiktionary providers, more languages, reverse direction | Configure and go | ~1M each |
| 7 | Curl Cards: private Telegram Mini App + bot on a private server for reviewing saved words; AnkiDroid stays as the local copy | Phase 1 built (server, bot, second destination in the player); phase 2 done, confirmed in Telegram (Mini App: review with FSRS, three styles, Wooordhunt view); phase 3 runs on the server, to be confirmed in Telegram (reminders, streak, word list, show filter, backups), see cards/PLAN.md | ~10–13M |

## Known risks

- **Remote key clashes:** mpvNova already uses the D-pad heavily (`MPVActivityDpad*.kt`). Long-press OK is the first choice; Down while paused is the fallback.
- **AnkiDroid on TV:** the AnkiWeb login needs text entry. Use `adb shell input text`.
- **Picture-based subtitles** (PGS/VobSub) carry no text, so lookup won't work. Text subtitles (SRT/ASS) are needed.
- **YouTube changes often** and its terms don't allow this use. When videos stop opening, first try a newer NewPipe
  Extractor (`app/lingo.gradle`). Captions have a strict limit per home network (HTTP 429 after a few dozen requests,
  gone some time later): never ask for more than needed, they are kept in `files/youtube-subtitles`. Testing
  uses up the same limit as the phones at home.
- **Licence:** FFmpeg, mpv and NewPipe Extractor are GPL, so published APKs are GPL-3.0-or-later as a whole: no closed
  source library may be in them. ML Kit was, up to 0.1.5; now only private builds have it. New libraries also go into
  `app/src/main/assets/licenses/THIRD_PARTY_LICENSES.txt`.
- **Upstream moves fast:** frequent releases. Keep hooks small and rebase regularly.

## Rebasing on upstream

```bash
git fetch upstream
git rebase upstream/main      # fork changes: app/lingo.gradle, lingo/ package, a few one-line hooks
```
