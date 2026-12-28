import assert from "node:assert/strict";
import { mkdtempSync, readdirSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, test } from "node:test";
import { createBot } from "../src/bot.ts";
import { Cards } from "../src/cards.ts";
import { readConfig } from "../src/config.ts";
import { openDatabase } from "../src/db.ts";
import { Devices, Pairings } from "../src/devices.ts";
import { createHttp } from "../src/http.ts";
import { Reviews } from "../src/reviews.ts";
import { UserSettings } from "../src/settings.ts";
import { Wooordhunt } from "../src/wooordhunt.ts";

const OWNER = 111;
const STRANGER = 999;
const MP3 = Uint8Array.from([0x49, 0x44, 0x33, 4, 0, 0, 1, 2, 3]);
const BLOW = {
  sourceLanguage: "en", targetLanguage: "ru", term: "blow", selection: "blew", translation: "дуть",
  senses: [{ partOfSpeech: "глагол", terms: ["дуть", "взрывать"] }], forms: ["blow", "blew", "blown"],
  pronunciation: "blō", transcription: "блоу", sentence: "He blew it.", sentenceTranslation: null,
  mediaTitle: "Друзья · S1 E1", mediaShow: "Друзья", mediaEpisode: "S01E01", mediaPositionMs: 61_000, savedAt: 1_000,
};

let dir: string;
let db: ReturnType<typeof openDatabase>;
let devices: Devices;
let pairings: Pairings;
let cards: Cards;
let reviews: Reviews;
let allowed: Set<number>;
let app: ReturnType<typeof createHttp>;

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "curl-cards-"));
  db = openDatabase(join(dir, "cards.db"));
  devices = new Devices(db);
  pairings = new Pairings(devices);
  cards = new Cards(db, join(dir, "media"));
  const settings = new UserSettings(db);
  reviews = new Reviews(db, settings);
  allowed = new Set([OWNER]);
  app = createHttp({
    devices, pairings, cards, reviews, settings, wooordhunt: new Wooordhunt(db), artist: null, allowedUserIds: allowed,
    botToken: null, appDir: dir,
    botName: () => "curl_test_bot",
  });
});

afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true });
});

/** Response JSON, loosely typed: the assertions check it. */
const json = async (response: Response | Promise<Response>) => (await (await response).json()) as Record<string, any>;

const post = async (path: string, body: unknown) =>
  app.request(path, { method: "POST", body: JSON.stringify(body), headers: { "content-type": "application/json" } });

function sendCard(token: string, card: unknown = BLOW, audio: [string, Uint8Array][] = []) {
  const form = new FormData();
  form.set("card", JSON.stringify(card));
  for (const [name, bytes] of audio) form.append("audio", new File([Buffer.from(bytes)], name, { type: "audio/mpeg" }));
  return app.request("/api/player/cards", { method: "POST", body: form, headers: { authorization: `Bearer ${token}` } });
}

test("a player pairs with the code its owner sends to the bot", async () => {
  const started = await json(post("/api/player/pair", { device: "Redmi Pad" }));
  assert.match(started.code, /^\d{6}$/);
  assert.equal(started.bot, "curl_test_bot");
  const status = () => json(post("/api/player/pair/status", { secret: started.secret }));
  assert.deepEqual(await status(), { status: "waiting" });

  assert.equal(pairings.confirm(started.code, OWNER), "Redmi Pad");
  assert.equal(pairings.confirm(started.code, OWNER), null, "a code works once");
  const linked = await status();
  assert.equal(linked.status, "linked");
  assert.deepEqual(await status(), { status: "expired" }, "the token is handed out once");

  const me = await app.request("/api/player/me", { headers: { authorization: `Bearer ${linked.token}` } });
  assert.deepEqual(await me.json(), { device: "Redmi Pad", bot: "curl_test_bot", cards: 0 });
});

test("the code alone doesn't give out the token, and it expires", () => {
  const { code, secret } = pairings.start("TV", 0)!;
  assert.deepEqual(pairings.collect(code, 1), { status: "expired" });
  assert.equal(pairings.confirm(code, OWNER, Pairings.TTL_MS), null);
  assert.deepEqual(pairings.collect(secret, Pairings.TTL_MS), { status: "expired" });
});

test("the token itself is not stored", () => {
  const token = devices.add(OWNER, "TV");
  assert.ok(!JSON.stringify(db.prepare("SELECT * FROM device").all()).includes(token));
});

test("cards need a paired device of an allowed user", async () => {
  assert.equal((await sendCard("wrong")).status, 401);
  assert.equal((await app.request("/api/player/me")).status, 401);
  assert.equal((await sendCard(devices.add(STRANGER, "Phone"))).status, 401);
  const token = devices.add(OWNER, "TV");
  assert.equal((await sendCard(token)).status, 201);
  allowed.delete(OWNER);
  assert.equal((await sendCard(token)).status, 401, "removing the ID locks out existing devices");
});

test("a card is stored once with its audio", async () => {
  const token = devices.add(OWNER, "TV");
  const audio: [string, Uint8Array][] = [["US.mp3", MP3], ["UK.mp3", Uint8Array.from([...MP3, 9])]];
  const first = await sendCard(token, BLOW, audio);
  assert.equal(first.status, 201);
  const { id } = await json(first);
  const again = await sendCard(devices.add(OWNER, "Tablet"), { ...BLOW, term: "Blow" }, audio);
  assert.equal(again.status, 200);
  assert.deepEqual(await again.json(), { id, created: false });

  assert.equal(cards.count(OWNER), 1);
  const labels = db.prepare("SELECT label FROM card_audio WHERE card_id = ? ORDER BY position").all(id);
  assert.deepEqual(labels.map((row) => row.label), ["US", "UK"]);
  assert.equal(readdirSync(join(dir, "media")).length, 2);
  const row = db.prepare("SELECT * FROM card").get()!;
  assert.equal(row.media_show, "Друзья");
  assert.deepEqual(JSON.parse(row.forms as string), BLOW.forms);
});

test("Cyrillic terms are one card whatever their case", async () => {
  const token = devices.add(OWNER, "TV");
  const card = { ...BLOW, sourceLanguage: "ru", targetLanguage: "en" };
  assert.equal((await sendCard(token, { ...card, term: "Дуть" })).status, 201);
  assert.equal((await sendCard(token, { ...card, term: "дуть" })).status, 200);
});

test("malformed cards are refused and leave nothing behind", async () => {
  const token = devices.add(OWNER, "TV");
  const bad: unknown[] = [
    null, [], { ...BLOW, term: " " }, { ...BLOW, sourceLanguage: "../en" }, { ...BLOW, senses: [null] },
    { ...BLOW, forms: "blew" }, { ...BLOW, mediaPositionMs: 1.5 }, { ...BLOW, sentence: "x".repeat(5_000) },
  ];
  for (const card of bad) assert.equal((await sendCard(token, card)).status, 400, JSON.stringify(card)?.slice(0, 60));
  assert.equal((await sendCard(token, BLOW, [["US.mp3", new TextEncoder().encode("<html>")]])).status, 400);
  assert.equal(cards.count(OWNER), 0);
});

test("a device can disconnect itself; the bot only removes its own user's devices", async () => {
  const token = devices.add(OWNER, "TV");
  const id = devices.list(OWNER)[0]!.id;
  assert.equal(devices.remove(STRANGER, id), false);
  const headers = { authorization: `Bearer ${token}` };
  assert.equal((await app.request("/api/player/me", { method: "DELETE", headers })).status, 200);
  assert.equal((await app.request("/api/player/me", { headers })).status, 401);
});

test("settings tolerate quotes and spaces, and refuse a malformed ID", () => {
  const config = readConfig({ BOT_TOKEN: ' "1:abc" ', ALLOWED_USER_IDS: "'111, 222'" });
  assert.equal(config.botToken, "1:abc");
  assert.deepEqual([...config.allowedUserIds], [111, 222]);
  assert.equal(readConfig({ BOT_TOKEN: "" }).botToken, null);
  assert.throws(() => readConfig({ ALLOWED_USER_IDS: "@name" }));
});

test("the bot links for allowed users and only gives strangers their ID", async () => {
  const bot = createBot("1:test", { devices, pairings, cards, reviews, allowedUserIds: allowed, appUrl: null });
  bot.botInfo = { id: 1, is_bot: true, first_name: "b", username: "curl_test_bot" } as typeof bot.botInfo;
  const sent: string[] = [];
  bot.api.config.use((async (_prev: unknown, _method: string, payload: { text?: string }) => {
    sent.push(payload.text ?? "");
    return { ok: true, result: true };
  }) as never);
  let update = 0;
  const say = (from: number, text: string) => {
    const entities = text.startsWith("/")
      ? [{ type: "bot_command", offset: 0, length: text.split(" ")[0]!.length }] : [];
    return bot.handleUpdate({
      update_id: ++update,
      message: {
        message_id: update, date: 0, text, entities, chat: { id: from, type: "private", first_name: "x" },
        from: { id: from, is_bot: false, first_name: "x", language_code: "ru" },
      },
    } as never);
  };
  const { code, secret } = pairings.start("TV")!;
  await say(STRANGER, "/start");
  await say(STRANGER, code);
  assert.equal(sent.length, 1);
  assert.match(sent[0]!, /999/);
  assert.equal(pairings.collect(secret).status, "waiting", "a stranger can't pair");

  await say(OWNER, `/link ${code}`);
  assert.match(sent[1]!, /TV/);
  assert.equal(pairings.collect(secret).status, "linked");

  const second = pairings.start("Tablet")!;
  await say(OWNER, `/start link_${second.code}`);
  assert.equal(pairings.collect(second.secret).status, "linked");
  const third = pairings.start("Phone")!;
  await say(OWNER, `${third.code.slice(0, 3)} ${third.code.slice(3)}`);
  assert.equal(pairings.collect(third.secret).status, "linked");
  assert.equal(devices.list(OWNER).length, 3);
});
