# Curl Cards: plan

A private Telegram Mini App and bot for reviewing the words saved in Curl Player. It replaces AnkiDroid for
day-to-day review. Every word still goes to AnkiDroid as well, as a local copy that works without the server.

## Decisions

| Topic | Decision |
|---|---|
| Host | A private Linux server with Docker Compose, behind a Traefik that already runs there |
| Address | Own subdomain (`CARDS_HOST`) with its own DNS record; HTTPS through Traefik. The real address is only in git-ignored files (`cards/.deploy.env`, `local.properties`) and on the server |
| Access | Only Telegram user IDs listed in `ALLOWED_USER_IDS`; everyone else gets nothing from the bot or the API |
| Destinations | Every saved word goes to **both** AnkiDroid and Curl Cards, each with its own pending queue on the device |
| Start | Fresh: no import of existing Anki cards |
| Secrets | `BOT_TOKEN` lives only in `~/curl-cards/.env` on the server (mode 600), written by the user. Never in git or chat |

## How it fits together

```
Curl Player (TV / tablet / phone)
  Save ─▶ local SQLite (saved_term) ─┬─▶ AnkiDroid        (on the device, always available)
                                     └─▶ Curl Cards API   (when reachable; retried until accepted)

Server: one container "curl-cards"
  Traefik ─▶ :8080  Hono HTTP server
                     /api/player/*   device token (from pairing)
                     /api/app/*      Telegram initData, checked with the bot token + allowlist
                     /               Mini App (static files)
                 grammY bot          long polling (no inbound webhook), reminders, pairing, /devices
                 node:sqlite         /data/cards.db (built into Node 24, no native modules)
                 ts-fsrs             scheduling (FSRS, same family as Anki's newer scheduler)
                 wooordhunt          a word's entry from wooordhunt.ru, fetched when asked for and kept
                 media               /data/media/<sha256>.mp3
                 jobs                reminder check every minute, nightly DB backup (keep 7)
```

**Sync semantics.** There is no sync between AnkiDroid and Curl Cards. Both receive the same cards; review progress
lives separately in each. The intent: review in Telegram; AnkiDroid is the offline copy. If the server or Telegram is down,
new words wait on the device and go up later, and are in AnkiDroid at once.

## Code layout (this repo, fork-only)

```
cards/
  PLAN.md                this file
  server/                Node 24 + TypeScript (Hono, grammY, ts-fsrs, node:sqlite)
    src/config.ts        environment
    src/db.ts            SQLite, migrations (append only)
    src/devices.ts       device tokens (stored hashed), pairing codes (in memory)
    src/cards.ts         card validation and storage, audio files
    src/http.ts          player API; app-http.ts: Mini App API; static.ts: the Mini App's files; api.ts: types both use
    src/telegram.ts      checks Telegram's signature on the Mini App's launch data
    src/reviews.ts       what to review and when (FSRS), grading, undo; settings.ts: per-user settings
    src/reminders.ts     the daily reminder; backups.ts: the daily database copy (main.ts calls both every minute)
    src/wooordhunt.ts    reads a Wooordhunt page into plain text; kept 90 days, "no such word" 7 days
    src/bot.ts, texts.ts bot commands; Russian and English texts
    test/                node:test against the real HTTP app and SQLite; `npm run dev`: sample cards + a link for a browser
  app/                   Mini App: Preact + TypeScript, esbuild, Telegram's script; themes.css has the three styles
  Dockerfile             node:24-alpine + one bundled server.mjs; nothing to install or compile on the server
  docker-compose.yml     joins the existing external network "webproxy"; Traefik labels; mem_limit
  .env.example           for ~/curl-cards/.env on the server
  .deploy.env.example    for .deploy.env here (SSH target, address)
  deploy.sh              typecheck, test, bundle with esbuild → copy over SSH → docker compose up -d --build;
                         leaves the public route off while the address has no DNS record
```

On the server: `~/curl-cards/` with `docker-compose.yml`, `Dockerfile`, `server.mjs`, `.env`, `data/` (DB, media, backups). Other
stacks on the server are not edited. The Mini App router has no extra login page in front
(Telegram's web view can't log in there); it has its own rate limit.

## Access control

- **Mini App:** every `/api/app` call carries Telegram's `initData`. The server checks its HMAC with the bot token,
  rejects anything older than 24 h, and requires `user.id` in `ALLOWED_USER_IDS`.
- **Player (pairing, no typing on a TV):** Settings → "Connect Curl Cards" shows a 6-digit code and the bot name.
  You send `/link 123456` to the bot. The server issues a random device token (stored hashed), the player picks it up
  by polling and keeps it. `/devices` in the bot lists and revokes devices. Codes expire after 10 minutes.
- **Bot:** ignores everyone not in the allowlist (one reply: "not allowed", plus their ID so the owner can add them).
- **Server address in the player:** default from `local.properties` (`lingo.cardsUrl`, git-ignored) into `BuildConfig`,
  so the private domain isn't committed; can also be changed in settings.

## Player changes (Android)

- `LingoDb` v3: `saved_term.cards_id` next to `anki_note_id` (null = pending for that destination; 0 = saved
  before Curl Cards, only sent when saved again).
- `LearningStore`: exports to each enabled destination independently; pending per destination; retried whenever the
  player resumes (as now).
- `CurlCardsExporter : CardExporter`: `POST /api/player/cards`, multipart: card JSON (term, translation, senses, forms,
  pronunciation, transcription, sentence, sentence translation, media title, position, tags, language pair)
  + the audio files already fetched for Anki (WooordHunt US/UK, Google fallback).
- Idempotent without a client id: a word is unique per user and language pair on the server.
- Settings → Telegram: connect/disconnect, server address, status ("3 words waiting"). The token is kept with the
  server it came from (`CurlCardsAccount`), so changing the address never sends it elsewhere.

## Mini App

- **Home:** due today, new today, streak, big "Review" button, filter by show and episode. The streak counts
  days with reviews; a day without any breaks it only if a card was waiting (paused cards don't).
- **Review:** word large; US/UK chips (first plays automatically); transcription in Russian letters and the original;
  tap to reveal forms, meanings by part of speech, the sentence with the word highlighted, the translated line, show,
  episode and time. Two answers: red «Не помню» (Again) and green «Помню» (Good); swipe left / right does the same;
  haptic feedback; undo for the last answers.
- **Correcting a card:** the pencil next to it edits the translation, meanings, translation of the line and transcription.
  AnkiDroid's copy doesn't change, and saving the word again in the player doesn't undo a correction.
- **Wooordhunt:** a button in the card's corner (after the answer is shown, English → Russian cards) switches between the
  saved card and the word's entry on wooordhunt.ru, in the app's own look, with a link to the page.
- **Words:** all saved words with search; open one to correct, pause or delete it. Deleting keeps its past answers, so
  the streak stays. The copy in AnkiDroid isn't touched.
- **Settings:** style, light/dark, new cards per day, autoplay, reminder on/off and time. Time zone comes from the device;
  a day starts at 4:00.
- **Styles**, switched in the app and kept on the server: «Небо» (after Aviasales), «Урок» (after Skyeng), «Город» (after
  Yandex Go), each light and dark. Colours and shapes only: open fonts, no logos. Light/dark follows Telegram unless
  set. Russian or English UI from the Telegram language.

## Bot

- `/start`: welcome, sets the chat's menu button to open the Mini App.
- Daily reminder at the chosen time (17:45 at first) when there are words: "14 слов на сегодня · Друзья S01E01 …", the
  streak, and an Open button. Silent if there is nothing. Sent up to 3 hours late after an outage, never twice a day.
  Only for people who have opened the Mini App, which is how their time zone is known.
- `/link CODE`, `/devices`, `/stats`.

## Phases

| # | Scope | Done when | Est. |
|---|---|---|---|
| 1 | Server skeleton, compose on the server, bot with allowlist, pairing, `POST /api/player/cards`; player: LingoDb v3, two destinations, `CurlCardsExporter`, settings | A word saved on the tablet is in AnkiDroid **and** on the server (no bot message per word: the user doesn't want them), and a word saved while the server is stopped goes up after it's back. **Built:** server and bot run on the server; saving, offline queue and pairing checked in the emulator against a local server. Public HTTPS address works. Confirmed by the user on a real device | ~3–4M |
| 2 | Mini App review: FSRS, audio, design, home screen, Wooordhunt view | Daily review works in Telegram on the phone, looks good in light and dark. **Built:** checked in a phone-sized browser against a local server; runs on the server. Confirmed by the user in Telegram | ~4–6M |
| 3 | Reminders, stats and streak, words list, show filters, nightly backups | Reminder arrives at the set time; backups rotate. **Built:** checked by tests and in a phone-sized browser; runs on the server, to be confirmed by the user in Telegram | ~2–3M |
| 4 | Pictures drawn by AI for the answer side, on request in the edit form | The picture shows the meaning in one modern style. **Built:** Cloudflare Workers AI (`server/src/pictures.ts`): a text model describes a scene from the word, meaning and sentence, an image model draws it (about 120 of the 10,000 free neurons a day). Drafts until the card is saved; files in `data/media`. Checked by tests and in a phone-sized browser; to be confirmed by the user in Telegram | ~1M |
| 5 | Tasks from the translation to the word: remember it, or type it, with hints | One schedule per word: a new or just forgotten word is shown first, then recognize, recall and type take turns (`Reviews.task`). Each hint replaces the one before: first letter, half of the word, that half in its line. "Remembered" after a hint is sent as Hard. Typed answers are checked in the app (`app/src/practice.ts`); the user still grades. Each task can be turned off. **Built:** checked by tests and in a phone-sized browser; runs on the server, to be confirmed in Telegram | ~1M |
| 6 | Tags and "Learn again" | Tags are typed or picked in the edit form (`card_tag`, up to 10 per card, case ignored, private to each user); they filter the word list and the home screen. "Learn again" in the word list makes a word due now, takes it off pause and puts it back into short learning steps without counting as an answer (`Reviews.relearn`). "Start today over" (home screen when all is done, and settings) takes back today's answers after asking (`Reviews.resetToday`). **Built:** checked by tests and in a phone-sized browser; runs on the server, to be confirmed in Telegram | ~0.3M |
| 7 | The words on the home screen as a pile of cards; a swipe to either side puts the top card under the pile, a tap on it starts the review with this word | Up to 30 words of the chosen show or tag: today's in the order they will be asked, then the others by when they come up, without paused ones, round and round (`Reviews.deck`, `Deck.tsx`). A card shows what will be asked, so it never gives the answer away. **Built:** checked by tests and in a phone-sized browser; runs on the server, to be confirmed in Telegram | ~0.2M |
| 8 | Adding a word by hand | A button on the home screen and in the word list. The dictionary (Wooordhunt, English to Russian) offers translations and examples; on saving the server adds its meanings, transcription and recordings. Other languages, or no answer from the site: the word is saved as typed (`AddWord.tsx`, `POST /cards`). **Built:** checked by tests and in a phone-sized browser; runs on the server, to be confirmed in Telegram | ~0.4M |

## Operations

- Logs: on the server, `cd ~/curl-cards && docker compose logs -f`
- Deploy: `cards/deploy.sh` from the Mac.
- Memory: Node's heap is capped at 96 MB. The compose `mem_limit` only works if the
  server's kernel has the memory cgroup enabled.
- If `api.telegram.org` ever becomes unreachable from the server, the bot can use a proxy: `NODE_USE_ENV_PROXY=1` and
  `HTTPS_PROXY` in `.env`.
- Backups: `data/backups/cards-YYYY-MM-DD.db`, made after midnight UTC (or at the next start), last 7 kept; `data/media`
  holds the audio. They are on the same disk as the database. To restore: `docker compose stop`, copy one over
  `data/cards.db`, delete `data/cards.db-wal` and `-shm`, `docker compose start`.
