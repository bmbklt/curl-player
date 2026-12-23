/**
 * Runs the server with sample cards in a temporary folder and prints links that open the Mini App in a browser,
 * signed with a made-up bot token exactly as Telegram would. Never used on the real server.
 */
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { serve } from "@hono/node-server";
import { Cards, type NewCard } from "../src/cards.ts";
import { openDatabase } from "../src/db.ts";
import { Devices, Pairings } from "../src/devices.ts";
import { createHttp } from "../src/http.ts";
import { Reviews } from "../src/reviews.ts";
import { UserSettings } from "../src/settings.ts";
import { signInitData } from "../src/telegram.ts";
import { Wooordhunt } from "../src/wooordhunt.ts";

const USER = 1;
const TOKEN = "1:dev";
const port = Number(process.env.PORT || 8099);
const dir = mkdtempSync(join(tmpdir(), "curl-cards-dev-"));
const db = openDatabase(join(dir, "cards.db"));
const cards = new Cards(db, join(dir, "media"));
const devices = new Devices(db);
const settings = new UserSettings(db);
const reviews = new Reviews(db, settings);

const samples: Partial<NewCard>[] = [
  {
    term: "reluctant", translation: "неохотный", forms: [], pronunciation: "rəˈləktənt", transcription: "рила́ктэнт",
    senses: [{ partOfSpeech: "прилагательное", terms: ["неохотный", "сопротивляющийся", "вынужденный"] }],
    sentence: "I was a little reluctant to tell you this over the phone.",
    sentenceTranslation: "Мне не очень хотелось говорить тебе это по телефону.",
  },
  {
    term: "blow", selection: "blew", translation: "дуть", forms: ["blow", "blew", "blown"], pronunciation: "blō",
    transcription: "бло́у", sentence: "You totally blew it with her, man.", sentenceTranslation: "Ты всё с ней испортил, чувак.",
    senses: [
      { partOfSpeech: "глагол", terms: ["дуть", "взрывать", "упустить", "раздувать"] },
      { partOfSpeech: "существительное", terms: ["удар", "дуновение"] },
    ],
  },
  { term: "figure out", translation: "выяснить", sentence: "We'll figure out the rest tomorrow.", sentenceTranslation: "С остальным разберёмся завтра." },
  { term: "misunderstanding", translation: "недоразумение", sentence: "It's all a big misunderstanding!", sentenceTranslation: "Это всё большое недоразумение!" },
];
const quiet = Uint8Array.from([0xff, 0xfb, 0x90, 0x00, ...new Array(413).fill(0)]);
samples.forEach((sample, i) =>
  cards.add(USER, {
    sourceLanguage: "en", targetLanguage: "ru", term: "", selection: sample.term!, translation: "", senses: [], forms: [],
    pronunciation: null, transcription: null, sentence: "", sentenceTranslation: null, mediaTitle: "Друзья · S1 E1",
    mediaShow: "Друзья", mediaEpisode: "S01E01", mediaPositionMs: 754_000 + i * 60_000, savedAt: i, ...sample,
  }, [{ label: "US", bytes: quiet }, { label: "UK", bytes: Uint8Array.from([...quiet, 0]) }]));

const app = createHttp({
  devices, pairings: new Pairings(devices), cards, reviews, settings, wooordhunt: new Wooordhunt(db), botToken: TOKEN,
  allowedUserIds: new Set([USER]), appDir: "../app/dist", botName: () => null,
});
serve({ fetch: app.fetch, port, hostname: "127.0.0.1" }, () => {
  for (const language of ["ru", "en"]) {
    const fields = {
      auth_date: String(Math.floor(Date.now() / 1000)),
      user: JSON.stringify({ id: USER, first_name: "Dev", language_code: language }),
    };
    const data = new URLSearchParams({ ...fields, hash: signInitData(fields, TOKEN) });
    const hash = new URLSearchParams({ tgWebAppData: String(data), tgWebAppVersion: "8.0", tgWebAppPlatform: "ios" });
    console.log(`${language}: http://127.0.0.1:${port}/#${hash}`);
  }
});
