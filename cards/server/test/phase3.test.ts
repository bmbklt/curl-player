import assert from "node:assert/strict";
import { existsSync, mkdtempSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, test } from "node:test";
import type { Home } from "../src/api.ts";
import { backUp } from "../src/backups.ts";
import { Cards, type NewAudio, type NewCard } from "../src/cards.ts";
import { openDatabase } from "../src/db.ts";
import { Devices, Pairings } from "../src/devices.ts";
import { createHttp } from "../src/http.ts";
import { Reminders, sources } from "../src/reminders.ts";
import { Reviews } from "../src/reviews.ts";
import { UserSettings } from "../src/settings.ts";
import { signInitData } from "../src/telegram.ts";
import { texts } from "../src/texts.ts";
import { DAY, HOUR, MINUTE } from "../src/time.ts";
import { Wooordhunt } from "../src/wooordhunt.ts";

const OWNER = 111;
const FRIEND = 222;
const NOON = Date.UTC(2026, 11, 23, 12);
const DUE = NOON + 5 * HOUR + 45 * MINUTE; // the default reminder time
const mp3 = (n: number): Uint8Array => Uint8Array.from([0x49, 0x44, 0x33, 4, 0, 0, n]);

let dir: string;
let db: DatabaseSync;
let cards: Cards;
let settings: UserSettings;
let reviews: Reviews;
let app: ReturnType<typeof createHttp>;

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "curl-cards-3-"));
  db = openDatabase(join(dir, "cards.db"));
  cards = new Cards(db, join(dir, "media"));
  settings = new UserSettings(db);
  reviews = new Reviews(db, settings);
  const devices = new Devices(db);
  writeFileSync(join(dir, "index.html"), "x");
  app = createHttp({
    devices, pairings: new Pairings(devices), cards, reviews, settings, wooordhunt: new Wooordhunt(db), artist: null, botToken: "1:t",
    allowedUserIds: new Set([OWNER, FRIEND]), appDir: dir, botName: () => null,
  });
});

afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true });
});

const add = (term: string, extra: Partial<NewCard> = {}, audio: NewAudio[] = [], userId = OWNER): number =>
  cards.add(userId, {
    sourceLanguage: "en", targetLanguage: "ru", term, selection: term, translation: "перевод", senses: [], forms: [],
    pronunciation: null, transcription: null, sentence: `${term}.`, sentenceTranslation: null, mediaTitle: null,
    mediaShow: null, mediaEpisode: null, mediaPositionMs: null, savedAt: 1_000, ...extra,
  }, audio).id;
/** Makes a card that comes due at [dueAt], as if learned long ago. */
const due = (id: number, dueAt: number) =>
  db.prepare("UPDATE card SET state = 2, reps = 2, stability = 5, difficulty = 5, scheduled_days = 5, due_at = ?, reviewed_at = ? WHERE id = ?")
    .run(dueAt, dueAt - 5 * DAY, id);
const reps = (id: number): number => db.prepare("SELECT reps FROM card WHERE id = ?").get(id)!.reps as number;

function call(path: string, init: { method?: string; body?: unknown } = {}, userId = OWNER) {
  const fields = { auth_date: String(Math.floor(Date.now() / 1000)), user: JSON.stringify({ id: userId, language_code: "ru" }) };
  return app.request(`/api/app${path}`, {
    method: init.method ?? "GET", body: init.body === undefined ? undefined : JSON.stringify(init.body),
    headers: { authorization: `tma ${new URLSearchParams({ ...fields, hash: signInitData(fields, "1:t") })}` },
  });
}

test("the streak counts days with reviews and only breaks when a card was waiting", () => {
  const ids = ["a", "b", "c"].map((term) => add(term));
  const streak = (now: number) => reviews.home(OWNER, now).streak;
  assert.equal(streak(NOON), 0);
  reviews.grade(OWNER, ids[0]!, 4, 0, NOON); // Easy: due many days later
  assert.equal(streak(NOON), 1);
  assert.equal(streak(NOON + DAY), 1, "not broken before the day is over");
  assert.equal(streak(NOON + 3 * DAY), 1, "nothing was due on the days between");
  reviews.grade(OWNER, ids[1]!, 4, 0, NOON + 3 * DAY);
  assert.equal(streak(NOON + 3 * DAY), 2);

  due(ids[2]!, NOON + 4 * DAY);
  assert.equal(streak(NOON + 4 * DAY), 2);
  assert.equal(streak(NOON + 5 * DAY), 0, "the card due yesterday wasn't answered");
  reviews.grade(OWNER, ids[2]!, 3, reps(ids[2]!), NOON + 5 * DAY);
  assert.equal(streak(NOON + 5 * DAY), 1, "answering it later doesn't repair the missed day");
});

test("a pause doesn't break the streak, and a deleted word still counts", () => {
  const [a, b] = [add("a"), add("b")];
  reviews.grade(OWNER, a, 4, 0, NOON);
  due(b, NOON + DAY);
  reviews.suspend(OWNER, b, true, NOON);
  assert.deepEqual([reviews.home(OWNER, NOON + DAY).due, reviews.queue(OWNER, NOON + DAY).length], [0, 0]);
  reviews.suspend(OWNER, b, false, NOON + 4 * DAY);
  assert.deepEqual([reviews.home(OWNER, NOON + 4 * DAY).due, reviews.home(OWNER, NOON + 4 * DAY).streak], [1, 1]);

  cards.remove(OWNER, a);
  const home = reviews.home(OWNER, NOON);
  assert.deepEqual([home.streak, home.reviewedToday, home.newLeft, home.total], [1, 1, 9, 1]);
  assert.equal(reviews.undo(OWNER, a), null);
});

test("words can be reviewed by show or by episode", async () => {
  const friends = { mediaShow: "Друзья", mediaTitle: "Друзья · S1 E1" };
  add("one", { ...friends, mediaEpisode: "S01E01" });
  add("two", { ...friends, mediaEpisode: "S01E02" });
  due(add("three", { ...friends, mediaEpisode: "S01E02" }), NOON);
  add("film", { mediaTitle: "Dune" });
  const home = reviews.home(OWNER, NOON);
  assert.deepEqual(home.groups.map((g) => ({ ...g })), [
    { source: "Dune", episode: null, due: 0, fresh: 1 },
    { source: "Друзья", episode: "S01E01", due: 0, fresh: 1 },
    { source: "Друзья", episode: "S01E02", due: 1, fresh: 1 },
  ]);
  assert.deepEqual(sources(home), ["Dune", "Друзья S01E01", "Друзья S01E02"]);
  const terms = async (query: string) =>
    ((await (await call(`/queue?${new URLSearchParams(query)}`)).json()) as { cards: { term: string }[] }).cards.map((c) => c.term);
  assert.deepEqual(await terms("source=Друзья"), ["three", "one", "two"]);
  assert.deepEqual(await terms("source=Друзья&episode=S01E02"), ["three", "two"]);
  assert.deepEqual(await terms("source=Dune"), ["film"]);
  assert.deepEqual(await terms("source=' OR 1=1"), []);
});

test("the word list searches words and translations in any case, and treats % as a character", () => {
  add("Blow", { translation: "Дуть", savedAt: 1 });
  add("reluctant", { translation: "неохотный", savedAt: 2 });
  add("100%", { translation: "целиком", savedAt: 3 });
  add("blow", {}, [], FRIEND);
  const find = (search: string) => cards.list(OWNER, search, 0).words.map((word) => word.term);
  assert.deepEqual(find(""), ["100%", "reluctant", "Blow"]);
  assert.deepEqual(find("BLO"), ["Blow"]);
  assert.deepEqual(find("дуТЬ"), ["Blow"]);
  assert.deepEqual(find("%"), ["100%"]);
  assert.deepEqual(find("_"), []);
  for (let i = 0; i < 100; i++) add(`w${i}`, { savedAt: 10 + i });
  const second = cards.list(OWNER, "", 100);
  assert.deepEqual([second.total, second.words.map((word) => word.term)], [103, ["100%", "reluctant", "Blow"]]);
});

test("only the owner can open, pause or delete a card; shared recordings stay", async () => {
  const id = add("blow", {}, [{ label: "US", bytes: mp3(1) }, { label: "UK", bytes: mp3(2) }]);
  add("blow", {}, [{ label: "US", bytes: mp3(1) }], FRIEND);
  for (const [path, init] of [[`/cards/${id}`, {}], [`/cards/${id}/suspended`, { method: "PUT", body: true }], [`/cards/${id}`, { method: "DELETE" }]] as const) {
    assert.equal((await call(path, init, FRIEND)).status, 404);
  }
  assert.equal((await call(`/cards/${id}/suspended`, { method: "PUT", body: "yes" })).status, 400);
  assert.equal((await call(`/cards/${id}`)).status, 200);
  assert.equal(readdirSync(join(dir, "media")).length, 2);
  assert.equal((await call(`/cards/${id}`, { method: "DELETE" })).status, 200);
  assert.equal((await call(`/cards/${id}`)).status, 404);
  assert.equal(readdirSync(join(dir, "media")).length, 1, "the friend still uses one");
  assert.equal(cards.count(FRIEND), 1);
});

function reminders(result: () => Promise<boolean> = async () => true) {
  const sent: { userId: number; language: string; home: Home }[] = [];
  const job = new Reminders(settings, reviews, new Set([OWNER]), async (userId, language, home) => {
    sent.push({ userId, language, home });
    return result();
  });
  return { sent, job };
}

test("one reminder a day at the chosen time, on the user's clock", async () => {
  add("a");
  settings.visit(OWNER, "Europe/Helsinki", "ru", NOON); // 14:00 there
  const { sent, job } = reminders();
  await job.check(DUE - 2 * HOUR - MINUTE);
  assert.equal(sent.length, 0);
  await job.check(DUE - 2 * HOUR);
  await job.check(DUE - 2 * HOUR + MINUTE);
  assert.deepEqual(sent.map((s) => [s.userId, s.language, s.home.fresh]), [[OWNER, "ru", 1]]);
  await job.check(DUE - 2 * HOUR + DAY);
  assert.equal(sent.length, 2);
});

test("no reminder without words, when turned off, for strangers, or long after its time", async () => {
  const { sent, job } = reminders();
  settings.visit(OWNER, "UTC", "ru", NOON);
  await job.check(DUE);
  add("a");
  await job.check(DUE + MINUTE); // a word saved in the evening waits for tomorrow
  assert.equal(sent.length, 0);
  settings.visit(FRIEND, "UTC", "ru", NOON); // not in the allowed list of this job
  add("a", {}, [], FRIEND);
  await job.check(DUE + DAY + 3 * HOUR);
  settings.update(OWNER, { remindAt: null }, NOON + DAY);
  await job.check(DUE + 2 * DAY);
  assert.equal(sent.length, 0);
});

test("a time already past starts tomorrow, a later one works today", async () => {
  add("a");
  const { sent, job } = reminders();
  settings.visit(OWNER, "UTC", "ru", DUE + HOUR); // first opened at 18:45
  await job.check(DUE + HOUR);
  settings.update(OWNER, { remindAt: 12 * 60 }, DUE + HOUR);
  await job.check(DUE + HOUR);
  assert.equal(sent.length, 0);
  settings.update(OWNER, { remindAt: 19 * 60 + 30 }, DUE + HOUR);
  await job.check(DUE + 2 * HOUR);
  assert.equal(sent.length, 1);
});

test("a reminder that didn't go through is sent again, unless the user blocked the bot", async () => {
  add("a");
  settings.visit(OWNER, "UTC", "ru", NOON);
  let online = false;
  const { sent, job } = reminders(async () => {
    if (!online) throw new Error("no network");
    return false;
  });
  await job.check(DUE);
  online = true;
  await job.check(DUE + MINUTE);
  await job.check(DUE + 2 * MINUTE);
  assert.equal(sent.length, 2);
});

test("reminder texts", () => {
  assert.equal(texts("ru").reminder(2, "Друзья S01E01", 5), "2 слова на сегодня · Друзья S01E01\nВы занимаетесь 5 дней подряд.");
  assert.equal(texts("en").reminder(1, "", 1), "1 word for today");
});

test("a daily backup is a complete database, and seven are kept", () => {
  const backups = join(dir, "backups");
  add("blow");
  for (let day = 0; day < 9; day++) backUp(db, backups, NOON + day * DAY);
  writeFileSync(join(backups, "mine.db"), "not a backup of ours");
  add("later");
  backUp(db, backups, NOON + 8 * DAY + HOUR);
  const names = readdirSync(backups).filter((name) => name !== "mine.db");
  assert.deepEqual([names.length, names[0], names.at(-1)], [7, "cards-2026-12-25.db", "cards-2026-12-31.db"]);
  assert.ok(existsSync(join(backups, "mine.db")));
  const copy = new DatabaseSync(join(backups, names.at(-1)!), { readOnly: true });
  assert.deepEqual(copy.prepare("SELECT term FROM card").all().map((row) => row.term), ["blow"]);
  assert.equal(copy.prepare("PRAGMA integrity_check").get()!.integrity_check, "ok");
  copy.close();
});

test("the phase 2 history survives the upgrade", () => {
  const path = join(dir, "old.db");
  const old = openDatabase(path);
  old.exec(`DROP TABLE card_tag; DROP TABLE drawing; DROP TABLE review;
    CREATE TABLE review (id INTEGER PRIMARY KEY, card_id INTEGER NOT NULL REFERENCES card(id) ON DELETE CASCADE,
      user_id INTEGER NOT NULL, grade INTEGER NOT NULL, reviewed_at INTEGER NOT NULL, was_new INTEGER NOT NULL, before TEXT NOT NULL) STRICT;
    ALTER TABLE card DROP COLUMN picture; ALTER TABLE card DROP COLUMN suspended; ALTER TABLE user_settings DROP COLUMN language; ALTER TABLE user_settings DROP COLUMN reminded_on;
    INSERT INTO user_settings (user_id, settings, time_zone) VALUES (111, '{"theme":"city"}', 'Europe/Helsinki');
    INSERT INTO card (id, user_id, source_lang, target_lang, term, term_key, selection, translation, senses, forms, sentence, saved_at, created_at,
      state, due_at, stability, difficulty, reps, reviewed_at)
      VALUES (5, 111, 'en', 'ru', 'old', 'old', 'old', 'старый', '[]', '[]', 'Old.', 1, 1, 2, ${NOON + 5 * DAY}, 5, 5, 1, ${NOON});
    INSERT INTO review VALUES (9, 5, 111, 3, ${NOON}, 1, '{"state":0,"due_at":null,"reps":0}'); PRAGMA user_version = 2;`);
  old.close();
  const upgraded = openDatabase(path);
  const s = new UserSettings(upgraded);
  const home = new Reviews(upgraded, s).home(OWNER, NOON);
  assert.deepEqual([home.total, home.streak, home.reviewedToday, home.settings.theme, home.settings.remindAt], [1, 1, 1, "city", 1065]);
  assert.equal(s.timeZone(OWNER), "Europe/Helsinki");
  upgraded.close();
});
