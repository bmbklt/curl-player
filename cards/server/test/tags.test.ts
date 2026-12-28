import assert from "node:assert/strict";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import type { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, test } from "node:test";
import type { CardEdit, DeckCard, Home, Queue, ReviewCard, Words } from "../src/api.ts";
import { Cards } from "../src/cards.ts";
import { openDatabase } from "../src/db.ts";
import { Devices, Pairings } from "../src/devices.ts";
import { createHttp } from "../src/http.ts";
import { Reviews } from "../src/reviews.ts";
import { UserSettings } from "../src/settings.ts";
import { signInitData } from "../src/telegram.ts";
import { Wooordhunt } from "../src/wooordhunt.ts";

const OWNER = 111;
const FRIEND = 222;
const TOKEN = "1:test";
const DAY = 24 * 3_600_000;
const EDIT: CardEdit = { translation: "перевод", senses: [], sentenceTranslation: null, transcription: null };

let dir: string;
let db: DatabaseSync;
let cards: Cards;
let reviews: Reviews;
let app: ReturnType<typeof createHttp>;

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "curl-cards-tags-"));
  writeFileSync(join(dir, "index.html"), "x");
  db = openDatabase(join(dir, "cards.db"));
  cards = new Cards(db, join(dir, "media"));
  const settings = new UserSettings(db);
  const devices = new Devices(db);
  reviews = new Reviews(db, settings);
  app = createHttp({
    devices, pairings: new Pairings(devices), cards, reviews, settings, wooordhunt: new Wooordhunt(db), artist: null,
    botToken: TOKEN, allowedUserIds: new Set([OWNER, FRIEND]), appDir: dir, botName: () => null,
  });
});

afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true });
});

const add = (term: string, userId = OWNER): number =>
  cards.add(userId, {
    sourceLanguage: "en", targetLanguage: "ru", term, selection: term, translation: "перевод", senses: [], forms: [], pronunciation: null,
    transcription: null, sentence: "x", sentenceTranslation: null, mediaTitle: null, mediaShow: null, mediaEpisode: null, mediaPositionMs: null, savedAt: 1,
  }, []).id;
const call = (path: string, method = "GET", body?: unknown, userId = OWNER) => {
  const fields = { auth_date: String(Math.floor(Date.now() / 1000)), user: JSON.stringify({ id: userId }) };
  const authorization = `tma ${new URLSearchParams({ ...fields, hash: signInitData(fields, TOKEN) })}`;
  return app.request(`/api/app${path}`, { method, headers: { authorization }, body: body === undefined ? undefined : JSON.stringify(body) });
};
const get = async <T>(path: string, userId = OWNER): Promise<T> => (await call(path, "GET", undefined, userId)).json() as Promise<T>;
const tag = async (id: number, tags: unknown, userId = OWNER) => call(`/cards/${id}`, "PUT", { ...EDIT, tags }, userId);
const tagsOf = async (id: number): Promise<string[]> => (await get<ReviewCard>(`/cards/${id}`)).tags;

test("tags are tidied, keep their first spelling, and stay when an edit doesn't mention them", async () => {
  const [a, b] = [add("a"), add("b")];
  assert.equal((await tag(a, [" #Работа ", "phrasal   verbs", "работа", "", "#"])).status, 200);
  assert.deepEqual(await tagsOf(a), ["phrasal verbs", "Работа"]);
  await tag(b, ["РАБОТА"]);
  assert.deepEqual(await tagsOf(b), ["Работа"]);
  assert.deepEqual(await get("/tags"), ["Работа", "phrasal verbs"]);
  await call(`/cards/${a}`, "PUT", EDIT);
  assert.equal((await tagsOf(a)).length, 2);
  await tag(a, []);
  assert.deepEqual([await tagsOf(a), await get("/tags")], [[], ["Работа"]]);
  for (const bad of [["x".repeat(31)], Array.from({ length: 11 }, (_, i) => `t${i}`), "text", [1]]) assert.equal((await tag(a, bad)).status, 400);
  await call(`/cards/${b}`, "DELETE");
  assert.deepEqual(await get("/tags"), []);
});

test("words and reviews can be narrowed to a tag, each user to their own", async () => {
  const [a, b, theirs] = [add("a"), add("b"), add("a", FRIEND)];
  await tag(a, ["Дом"]);
  await tag(theirs, ["чужой", "Дом"], FRIEND);
  assert.equal((await tag(theirs, ["x"])).status, 404);
  const query = `tag=${encodeURIComponent("дом")}`;
  assert.deepEqual((await get<Words>(`/words?${query}`)).words.map((word) => word.id), [a]);
  assert.equal((await get<Words>(`/words?${query}&q=zzz`)).total, 0);
  assert.equal((await get<Words>("/words?tag=")).total, 2);
  assert.deepEqual((await get<Queue>(`/queue?${query}`)).cards.map((card) => card.id), [a]);
  assert.deepEqual((await get<Queue>("/queue")).cards.map((card) => card.id), [a, b]);
  assert.deepEqual((await get<Home>("/home")).tags, [{ tag: "Дом", due: 0, fresh: 1 }]);
  assert.deepEqual(await get("/tags"), ["Дом"]);
});

test("a word can be brought back into review before its time", async () => {
  const id = add("a");
  reviews.grade(OWNER, id, 4, 0);
  const before = await get<ReviewCard>(`/cards/${id}`);
  const dueAt = (): number => db.prepare("SELECT due_at FROM card WHERE id = ?").get(id)!.due_at as number;
  const interval = dueAt() - Date.now();
  assert.ok(interval > 5 * DAY);
  assert.deepEqual((await get<Queue>("/queue")).cards, []);
  await call(`/cards/${id}/suspended`, "PUT", true);

  assert.equal((await call(`/cards/${id}/relearn`, "POST", undefined, FRIEND)).status, 404);
  assert.equal((await call(`/cards/${id}/relearn`, "POST")).status, 200);
  const [card] = (await get<Queue>("/queue")).cards;
  assert.deepEqual([card!.id, card!.task, card!.reps], [id, "recognize", 2]); // also off its pause
  const home = await get<Home>("/home");
  assert.deepEqual([home.due, home.reviewedToday], [1, 1]); // not counted as an answer
  assert.equal((await call(`/cards/${id}/grade`, "POST", { grade: 3, reps: before.reps })).status, 409);

  // Learned again in steps, then with a shorter interval than before.
  assert.equal((await call(`/cards/${id}/relearn`, "POST")).status, 200); // twice does no more harm
  assert.equal(((await get<Queue>("/queue")).cards)[0]!.reps, 2);
  const now = Date.now() + 1_000;
  reviews.grade(OWNER, id, 3, 2, now);
  assert.ok(dueAt() - now < interval, String(dueAt() - now));

  const fresh = add("new");
  assert.equal((await call(`/cards/${fresh}/relearn`, "POST")).status, 200);
  assert.equal((await get<ReviewCard>(`/cards/${fresh}`)).isNew, true);
});

test("today can be started over: cards return to how they were this morning", async () => {
  const state = (id: number) => ({ ...db.prepare("SELECT state, due_at, stability, reps, lapses, reviewed_at, suspended FROM card WHERE id = ?").get(id)! });
  const [old, fresh, gone, theirs] = [add("old"), add("fresh"), add("gone"), add("old", FRIEND)];
  const now = Date.now();
  reviews.grade(OWNER, old, 3, 0, now - 5 * DAY);
  db.prepare("UPDATE card SET due_at = ? WHERE id = ?").run(now - DAY, old);
  const before = [state(old), state(fresh)];

  reviews.grade(OWNER, old, 1, 1, now);
  reviews.grade(OWNER, old, 3, 2, now + 1);
  reviews.grade(OWNER, fresh, 4, 0, now + 2);
  reviews.grade(OWNER, gone, 4, 0, now + 3);
  reviews.grade(FRIEND, theirs, 4, 0, now);
  cards.remove(OWNER, gone);
  assert.equal((await get<Home>("/home")).reviewedToday, 4);

  const response = await call("/reviews/today", "DELETE");
  assert.deepEqual([response.status, await response.json()], [200, { answers: 4 }]);
  assert.deepEqual([state(old), state(fresh)], before);
  const home = await get<Home>("/home");
  assert.deepEqual([home.reviewedToday, home.due, home.fresh, home.newLeft], [0, 1, 1, 10]);
  assert.equal(db.prepare("SELECT count(*) AS n FROM review WHERE user_id = ?").get(OWNER)!.n, 1); // earlier days stay
  assert.equal((await get<Home>("/home", FRIEND)).reviewedToday, 1);
  assert.deepEqual(await (await call("/reviews/today", "DELETE")).json(), { answers: 0 });
});

test("the deck shows today's words first, then the others, without paused ones", async () => {
  const [later, sooner, due, fresh, paused] = [add("later"), add("sooner"), add("due"), add("fresh"), add("paused")];
  add("theirs", FRIEND);
  const now = Date.now();
  for (const [id, at] of [[later, now + 9 * DAY], [sooner, now + 3 * DAY], [due, now - DAY]] as const) {
    reviews.grade(OWNER, id, 4, 0);
    db.prepare("UPDATE card SET due_at = ? WHERE id = ?").run(at, id);
  }
  await call(`/cards/${paused}/suspended`, "PUT", true);
  const { deck } = await get<Home>("/home");
  assert.deepEqual(deck.map((card) => card.id), [due, fresh, sooner, later]);
  await tag(later, ["x"]);
  assert.deepEqual((await get<DeckCard[]>("/deck?tag=x")).map((card) => card.id), [later]);
  for (let i = 0; i < 40; i++) add(`word${i}`);
  assert.equal((await get<Home>("/home")).deck.length, 30);
});

test("a picked card comes first, also before its day", async () => {
  const [a, b, later, theirs] = [add("a"), add("b"), add("later"), add("a", FRIEND)];
  reviews.grade(OWNER, later, 4, 0);
  const queue = async (query: string) => (await get<Queue>(`/queue?${query}`)).cards.map((card) => card.id);
  assert.deepEqual(await queue(`first=${b}`), [b, a]);
  assert.deepEqual(await queue(`first=${later}`), [later, a, b]);
  for (const bad of [`first=${theirs}`, "first=x", "first=999"]) assert.deepEqual(await queue(bad), [a, b]);
  await call(`/cards/${b}/suspended`, "PUT", true);
  assert.deepEqual(await queue(`first=${b}`), [a]);
});
