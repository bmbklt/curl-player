# mpvNova Lingo: plan

A personal fork of [mpvNova](https://github.com/Laskco/mpvNova) for learning languages from films and series on Android TV.

**Flow:** play a video (Jellyfin, a network share, a local file) with original audio and subtitles → long-press **OK** → playback pauses and the subtitle line appears as selectable words → **Left/Right** picks a word (hold to extend to a phrase) → **OK** shows the translation → **More** asks an LLM for an explanation in context → **Save** stores the card and sends it to Anki → **Back** returns to playback.

**Target device:** Android TV box, Android 9 / API 28, **32-bit only (`armeabi-v7a`)**, OpenGL ES 2, Google Play services present.

## Decisions

| Topic | Decision |
|---|---|
| Integration | Built into the player (fork), not a separate app |
| App identity | `app.mpvnova.lingo` (debug: `app.mpvnova.lingo.debug`), name "mpvNova Lingo". Installs next to upstream mpvNova |
| Quick translation | Google ML Kit on-device translation |
| Detailed translation | LLM over an OpenAI-compatible API (LM Studio on the Mac first) |
| Anki | Save locally first, then push to AnkiDroid on the TV (syncs to AnkiWeb) |
| Card fields (v1) | Term, translation, subtitle sentence, source (title + timestamp), languages |
| Languages | **Not hard-coded.** v1 = English → Russian, but French, Spanish, etc. → Russian and the reverse must work without code changes beyond config |
| Translators | **Pluggable.** ML Kit and LLM first; DeepL, Google Cloud Translate, etc. added as new providers without touching the UI |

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
    Translator.kt           interface: translate(TranslationRequest) -> TranslationResult; capabilities (offline, context, pairs)
    TranslationRequest.kt   text, kind (WORD | PHRASE | LINE), context sentence, pair
    TranslatorRegistry.kt   ordered provider chains per role: QUICK (instant) and DETAILED ("More"), with fallback
    providers/
      MlKitTranslator.kt    on-device, models downloaded per language on demand
      LlmTranslator.kt      OpenAI-compatible chat API: LM Studio, any cloud endpoint
      DeepLTranslator.kt    later
      GoogleCloudTranslator.kt  later
  store/
    LingoDb.kt              SQLiteOpenHelper (no Room/KSP, to keep the build simple)
    SavedTerm.kt            id, source_lang, target_lang, term, translation, context, provider, media_title,
                            media_pos_ms, created_at, anki_note_id, sync_state
  anki/
    AnkiExporter.kt         interface (AnkiDroid now; AnkiConnect possible later)
    AnkiDroidExporter.kt    AnkiDroid API: model "Lingo Word", deck per language ("Lingo::English", "Lingo::French"), dedupe
  ui/
    WordPickerOverlay.kt    word chips with D-pad focus, phrase selection
    TranslationPanel.kt     translation, More, Save, status ("Mac unreachable", "model downloading")
  settings/
    LingoSettings.kt        target language, provider order per role, LLM URL/model/key, DeepL key, deck name template
```

Rules that keep the multi-language path open:
- Nothing assumes English: no `split(" ")`. Tokenizing, lemma hints and prompts all take a `LanguagePair`.
- The source language comes from the subtitle track metadata and falls back to a setting. The target language is a setting (default `ru`).
- Every stored term records its language pair. Anki decks are chosen per language.
- Providers state which pairs they support. The registry skips ones that can't serve the current pair, e.g. a missing ML Kit model triggers a download prompt or falls back to the LLM.
- Typing API keys and URLs with a remote is painful, so settings can also be set with `adb shell am broadcast` (debug builds) or imported from a small JSON file.

## Phases

| # | Phase | Done when | Est. tokens |
|---|---|---|---|
| 0 | Build tools, first build, rename, install on the box | ✅ Done: fork builds, installs as "mpvNova Lingo (debug)" next to mpvNova, plays Jellyfin video with subtitles | 1–2M |
| 1 | `SubtitleLineSource` + `SubtitleLanguage` | ✅ Done: current line, timing and language (`en`) appear in logcat (`adb logcat -s Lingo:D`) as the video plays; secondary track verified (`ru`) | 0.5–1M |
| 2 | Word mode: `LingoController`, `WordMode`, `BreakIteratorTokenizer`, `WordPickerOverlay`, key hook | ✅ Done: long-press OK (controls hidden) opens word mode; ◀ ▶ word, ▲ ▼ phrase, OK confirm (placeholder toast), Back closes (stays paused), Play/Pause closes and resumes; short OK still toggles pause; with controls shown OK behaves as upstream; confirmed with the real remote | 2–4M |
| 3 | `Translator` interface, registry, ML Kit + LLM providers, `TranslationPanel` | Instant ML Kit translation; More works while the Mac is on; adding a provider = one new class | 1–3M |
| 4 | `LingoDb`, `AnkiDroidExporter`, saved-terms list | A word saved on the TV appears on the phone after an AnkiWeb sync | 2–4M |
| 5 | Polish | Edge cases (no/picture-based subtitles, two-line cues, long lines); speed on the TV box; distinct launcher banner; **disable the upstream in-app updater** (it would offer the upstream APK); rebase guide | 1–2M |
| 6 | (later) DeepL / Google providers, more languages, reverse direction | Configure and go | ~1M each |

## Known risks

- **Remote key clashes:** mpvNova already uses the D-pad heavily (`MPVActivityDpad*.kt`). Long-press OK is the first choice; Down while paused is the fallback.
- **AnkiDroid on TV:** the AnkiWeb login needs text entry. Use `adb shell input text`.
- **Picture-based subtitles** (PGS/VobSub) carry no text, so lookup won't work. Text subtitles (SRT/ASS) are needed.
- **Upstream moves fast:** frequent releases. Keep hooks small and rebase regularly.

## Rebasing on upstream

```bash
git fetch upstream
git rebase upstream/main      # fork changes: app/lingo.gradle, lingo/ package, a few one-line hooks
```
