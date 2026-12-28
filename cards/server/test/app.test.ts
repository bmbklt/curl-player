import assert from "node:assert/strict";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, test } from "node:test";
import type { Home, ReviewCard } from "../src/api.ts";
import { Cards, type NewCard } from "../src/cards.ts";
import { openDatabase } from "../src/db.ts";
import { Devices, Pairings } from "../src/devices.ts";
import { createHttp } from "../src/http.ts";
import { Reviews } from "../src/reviews.ts";
import { UserSettings } from "../src/settings.ts";
import { signInitData } from "../src/telegram.ts";
import { dayStart } from "../src/time.ts";
import { parseEntry, Wooordhunt, WooordhuntUnavailable } from "../src/wooordhunt.ts";

const OWNER = 111;
const FRIEND = 222;
const TOKEN = "1:test";
const MIN = 60_000;
const DAY = 24 * 60 * MIN;
const NOON = Date.UTC(2026, 11, 23, 12);
const MP3 = Uint8Array.from([0x49, 0x44, 0x33, 4, 0, 0, 1, 2, 3]);

/** Same structure as a Wooordhunt page, with made-up content. */
const PAGE = `<html><body><div id="wd"><div id="wd_title"><h1>Blow</h1><sup id="word_rank_box">&ensp;1 071</sup>
  <div class="trans_sound"><div id="us_tr_sound"><i>амер.</i> <span class="transcription"> |bləʊ|</span></div></div>
  <div id="word_forms"><span>p.t. — </span> blew</div></div>
  <div id="wd_content"><div id="content_in_russian"><div class="t_inline_en">удар, дуть</div>
  <h4 class="pos_item">глагол <span>&#8595;</span></h4><div class="tr">-&ensp;<span>дуть <i>(о ветре)</i></span><br/><div
    class="ex hidden">it blows&ensp;—&ensp;<i>дует &lt;сильно&gt;</i><span class="plus">x</span><br/><span><span
    class="more2">+6</span> blow hard&ensp;—&ensp;<i>дуть сильно</i></span><br/></div>-&ensp;играть<br/><div class="hidden"
    id="pos_verb">-&ensp;<i>сл. </i>хвастать<br/></div><span class="more">ещё 1 вариант</span></div>
  <h3>Словосочетания</h3><div class="block phrases"><a href="/word/strong">strong</a> blow&ensp;—&ensp;<i>удар </i><br/></div>
  <h3>Примеры с переводом</h3><div class="block"><p class="ex_o">Blow!<span class="plus">x</span></p><p class="ex_t">Дуй!</p></div>
  <h3>Фразовые глаголы</h3><div class="block"><a href="/word/blow+up">blow up</a>&ensp;—&ensp;, взорвать<br/></div>
  </div></div></div></body></html>`;

let dir: string;
let db: DatabaseSync;
let cards: Cards;
let settings: UserSettings;
let reviews: Reviews;
let pageRequests: string[];
let site: () => Response;
let app: ReturnType<typeof createHttp>;

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "curl-cards-app-"));
  writeFileSync(join(dir, "index.html"), "<title>Curl Cards</title>");
  writeFileSync(join(dir, "app-1.js"), "1");
  db = openDatabase(join(dir, "cards.db"));
  cards = new Cards(db, join(dir, "media"));
  settings = new UserSettings(db);
  reviews = new Reviews(db, settings);
  const devices = new Devices(db);
  pageRequests = [];
  site = () => new Response(PAGE);
  const wooordhunt = new Wooordhunt(db, (async (url: string) => {
    pageRequests.push(url);
    return site();
  }) as typeof fetch);
  app = createHttp({
    devices, pairings: new Pairings(devices), cards, reviews, settings, wooordhunt, artist: null, botToken: TOKEN,
    allowedUserIds: new Set([OWNER, FRIEND]), appDir: dir, botName: () => "curl_test_bot",
  });
});

afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true });
});

const add = (term: string, extra: Partial<NewCard> = {}, userId = OWNER): number =>
  cards.add(userId, {
    sourceLanguage: "en", targetLanguage: "ru", term, selection: term, translation: "перевод", senses: [], forms: [],
    pronunciation: null, transcription: null, sentence: `${term}.`, sentenceTranslation: null, mediaTitle: null,
    mediaShow: null, mediaEpisode: null, mediaPositionMs: null, savedAt: 1_000, ...extra,
  }, [{ label: "US", bytes: MP3 }]).id;

function login(userId: number, authDate = Date.now() / 1000, token = TOKEN): string {
  const fields = { auth_date: String(Math.floor(authDate)), query_id: "q", user: JSON.stringify({ id: userId }) };
  return `tma ${new URLSearchParams({ ...fields, hash: signInitData(fields, token) })}`;
}

const call = (path: string, init: RequestInit = {}, authorization = login(OWNER)) =>
  app.request(`/api/app${path}`, { ...init, headers: { authorization } });
const send = (path: string, body: unknown, method = "POST", authorization?: string) =>
  call(path, { method, body: JSON.stringify(body) }, authorization);

test("only allowed users with fresh data signed by Telegram get in", async () => {
  assert.equal((await call("/home")).status, 200);
  const refused = {
    nothing: "", garbage: "tma user=1&hash=zz", stranger: login(999), "other bot": login(OWNER, undefined, "2:other"),
    "a day old": login(OWNER, Date.now() / 1000 - 86_500), "from the future": login(OWNER, Date.now() / 1000 + 3_600),
    "changed user": login(FRIEND).replace("222", "111"),
  };
  for (const [name, header] of Object.entries(refused)) assert.equal((await call("/home", {}, header)).status, 401, name);
});

test("without a bot token nobody gets in", async () => {
  const devices = new Devices(db);
  const closed = createHttp({
    devices, pairings: new Pairings(devices), cards, reviews, settings, wooordhunt: new Wooordhunt(db), artist: null, botToken: null,
    allowedUserIds: new Set([OWNER]), appDir: dir, botName: () => null,
  });
  const authorization = login(OWNER, undefined, "");
  assert.equal((await closed.request("/api/app/home", { headers: { authorization } })).status, 401);
});

test("a new word is learned, comes back in the session, then moves to later days", () => {
  const id = add("blow");
  const [card] = reviews.queue(OWNER, NOON);
  assert.equal(card!.isNew, true);

  const first = reviews.grade(OWNER, id, 3, 0, NOON)!;
  assert.equal(first.again?.reps, 1);
  const then = db.prepare("SELECT due_at FROM card WHERE id = ?").get(id)!.due_at as number;
  assert.ok(then > NOON && then < NOON + 3_600_000);
  const second = reviews.grade(OWNER, id, 3, 1, then)!;
  assert.equal(second.again, null);
  const home = reviews.home(OWNER, then);
  assert.deepEqual([home.due, home.fresh, home.reviewedToday, home.total], [0, 0, 2, 1]);
  assert.ok(home.nextDueAt! - then > 86_400_000, "days, not minutes");
  assert.equal(reviews.queue(OWNER, home.nextDueAt!).length, 1);
});

test("a repeated answer counts once", async () => {
  const id = add("blow");
  assert.equal((await send(`/cards/${id}/grade`, { grade: 3, reps: 0 })).status, 200);
  assert.equal((await send(`/cards/${id}/grade`, { grade: 3, reps: 0 })).status, 409);
  assert.equal(db.prepare("SELECT count(*) AS n FROM review").get()!.n, 1);
  for (const body of [{ grade: 5, reps: 1 }, { grade: 3 }, null]) {
    assert.equal((await send(`/cards/${id}/grade`, body)).status, 400);
  }
});

test("undo puts the card back exactly, once, and only for the last answer", () => {
  const [a, b] = [add("one"), add("two")];
  const before = db.prepare("SELECT * FROM card WHERE id = ?").get(b);
  reviews.grade(OWNER, a, 3, 0, NOON);
  reviews.grade(OWNER, b, 1, 0, NOON);
  assert.equal(reviews.undo(OWNER, a), null);
  assert.equal(reviews.undo(OWNER, b)?.isNew, true);
  assert.deepEqual(db.prepare("SELECT * FROM card WHERE id = ?").get(b), before);
  assert.equal(reviews.undo(OWNER, b), null);
});

test("new words per day are limited, oldest first, and the limit resets at 4:00", () => {
  ["c", "a", "b"].forEach((term, i) => add(term, { savedAt: i }));
  settings.update(OWNER, { newPerDay: 2 });
  assert.deepEqual(reviews.queue(OWNER, NOON).map((c) => c.term), ["c", "a"]);
  const [first] = reviews.queue(OWNER, NOON);
  reviews.grade(OWNER, first!.id, 4, 0, NOON);
  assert.equal(reviews.home(OWNER, NOON).fresh, 1);
  const nextDay = dayStart(NOON, "UTC") + DAY;
  assert.equal(reviews.home(OWNER, nextDay - 1).fresh, 1);
  assert.equal(reviews.home(OWNER, nextDay).fresh, 2);
});

test("a day starts at 4:00 in the user's time zone", () => {
  assert.equal(dayStart(NOON, "UTC"), Date.UTC(2026, 11, 23, 4));
  assert.equal(dayStart(NOON, "Asia/Tokyo"), Date.UTC(2026, 11, 22, 19));
  assert.equal(dayStart(Date.UTC(2026, 11, 23, 3, 59), "UTC"), Date.UTC(2026, 11, 22, 4));
  settings.visit(OWNER, "Mars/Base", "ru");
  assert.equal(settings.timeZone(OWNER), "UTC");
});

test("users don't see or change each other's cards", async () => {
  const id = add("blow");
  const friend = login(FRIEND);
  const [card] = ((await (await call("/queue")).json()) as { cards: ReviewCard[] }).cards;
  const audio = card!.audio[0]!.url.replace("/api/app", "");
  assert.equal((await call(audio)).headers.get("content-type"), "audio/mpeg");
  assert.equal((await call(audio, {}, friend)).status, 404);
  assert.equal((await call(`/cards/${id}/wooordhunt`, {}, friend)).status, 404);
  assert.equal((await send(`/cards/${id}/grade`, { grade: 3, reps: 0 }, "POST", friend)).status, 409);
  assert.equal(((await (await call("/home", {}, friend)).json()) as Home).total, 0);
});

test("a card can be corrected by its owner; its schedule and a repeated save from the player leave the correction", async () => {
  const id = add("right", { translation: "право", senses: [{ partOfSpeech: "наречие", terms: ["право"] }] });
  reviews.grade(OWNER, id, 3, 0);
  const schedule = "SELECT state, due_at, reps, stability FROM card WHERE id = ?";
  const before = db.prepare(schedule).get(id);
  const edit = { translation: " правильный ", senses: [{ partOfSpeech: "прилагательное", terms: ["верный"] }], transcription: "райт" };

  assert.equal((await send(`/cards/${id}`, edit, "PUT", login(FRIEND))).status, 404);
  const card = (await (await send(`/cards/${id}`, { ...edit, term: "left" }, "PUT")).json()) as ReviewCard;
  assert.deepEqual(
    [card.term, card.translation, card.senses, card.transcription, card.sentenceTranslation],
    ["right", "правильный", edit.senses, "райт", null],
  );
  assert.deepEqual(db.prepare(schedule).get(id), before);
  assert.equal(add("right", { translation: "право" }), id);
  assert.equal(reviews.card(id).translation, "правильный");
  for (const bad of [null, {}, { ...edit, translation: " " }, { ...edit, senses: "x" }]) {
    assert.equal((await send(`/cards/${id}`, bad, "PUT")).status, 400);
  }
});

test("settings keep valid values only, per user", async () => {
  const saved = await (await send("/settings", { theme: "city", mode: "neon", newPerDay: -1, extra: 1 }, "PUT")).json();
  assert.deepEqual(saved, { theme: "city", mode: "auto", pictures: "flat", recall: true, typing: true, newPerDay: 10, autoplay: true, remindAt: 1065 });
  assert.equal(settings.get(FRIEND).theme, "sky");
});

test("a Wooordhunt page becomes plain text entries", () => {
  const entry = parseEntry(PAGE, "https://example.org");
  assert.deepEqual(entry, {
    title: "Blow", url: "https://example.org", rank: 1071, us: "bləʊ", uk: null, forms: "p.t. — blew", summary: "удар, дуть",
    parts: [{
      partOfSpeech: "глагол",
      meanings: [
        {
          text: "дуть (о ветре)",
          examples: [
            { text: "it blows", translation: "дует <сильно>" }, { text: "blow hard", translation: "дуть сильно" },
          ],
        },
        { text: "играть", examples: [] },
        { text: "сл. хвастать", examples: [] },
      ],
    }],
    phrases: [{ text: "strong blow", translation: "удар" }],
    examples: [{ text: "Blow!", translation: "Дуй!" }],
    phrasalVerbs: [{ text: "blow up", translation: "взорвать" }],
  });
  assert.throws(() => parseEntry("<html>maintenance</html>", ""), WooordhuntUnavailable);
});

test("Wooordhunt is asked once per word, and a failure is not remembered", async () => {
  const id = add("Give up");
  site = () => new Response("", { status: 503 });
  assert.equal((await call(`/cards/${id}/wooordhunt`)).status, 502);
  site = () => new Response(PAGE);
  assert.equal((await call(`/cards/${id}/wooordhunt`)).status, 200);
  assert.equal((await call(`/cards/${id}/wooordhunt`)).status, 200);
  assert.deepEqual(pageRequests, Array(2).fill("https://wooordhunt.ru/word/give%20up"));

  site = () => new Response("", { status: 404 });
  const missing = add("zzxqv");
  for (let i = 0; i < 2; i++) assert.equal((await call(`/cards/${missing}/wooordhunt`)).status, 404);
  assert.equal(pageRequests.length, 3, "a missing word is remembered too");

  const french = add("chat", { sourceLanguage: "fr" });
  assert.equal((await call(`/cards/${french}/wooordhunt`)).status, 404);
  assert.equal(pageRequests.length, 3);
});

test("the Mini App's files are served, and nothing else from the disk", async () => {
  const page = await app.request("/");
  assert.match(page.headers.get("content-security-policy")!, /frame-ancestors/);
  assert.equal((await app.request("/", { headers: { "if-none-match": page.headers.get("etag")! } })).status, 304);
  assert.match((await app.request("/app-1.js")).headers.get("cache-control")!, /immutable/);
  for (const path of ["/cards.db", "/../package.json", "/media"]) assert.equal((await app.request(path)).status, 404, path);
});

test("a phase 1 database is upgraded with its cards", () => {
  const path = join(dir, "old.db");
  const old = openDatabase(path);
  // Back to version 1: drop what version 2 added.
  old.exec("DROP TABLE card_tag; DROP TABLE drawing; DROP TABLE review; DROP TABLE user_settings; DROP TABLE wooordhunt; DROP INDEX card_due;");
  for (const column of ["picture", "suspended", "state", "due_at", "stability", "difficulty", "scheduled_days", "learning_step", "reps", "lapses", "reviewed_at"]) {
    old.exec(`ALTER TABLE card DROP COLUMN ${column}`);
  }
  old.exec(`PRAGMA user_version = 1; INSERT INTO card (user_id, source_lang, target_lang, term, term_key, selection,
    translation, senses, forms, sentence, saved_at, created_at)
    VALUES (111, 'en', 'ru', 'old', 'old', 'old', 'старый', '[]', '[]', 'Old.', 1, 1)`);
  old.close();
  const upgraded = openDatabase(path);
  const queue = new Reviews(upgraded, new UserSettings(upgraded)).queue(OWNER, NOON);
  assert.deepEqual(queue.map((card) => [card.term, card.isNew]), [["old", true]]);
  upgraded.close();
  const copy = new DatabaseSync(`${path}.v1`);
  assert.equal(copy.prepare("SELECT term FROM card").get()!.term, "old");
  assert.equal(copy.prepare("PRAGMA user_version").get()!.user_version, 1);
  copy.close();
});
