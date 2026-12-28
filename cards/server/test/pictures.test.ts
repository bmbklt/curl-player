import assert from "node:assert/strict";
import { existsSync, mkdtempSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import type { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, test } from "node:test";
import type { CardEdit, Drawn, ReviewCard } from "../src/api.ts";
import { Cards } from "../src/cards.ts";
import { readConfig } from "../src/config.ts";
import { openDatabase } from "../src/db.ts";
import { Devices, Pairings } from "../src/devices.ts";
import { createHttp } from "../src/http.ts";
import { Artist } from "../src/pictures.ts";
import { Reviews } from "../src/reviews.ts";
import { UserSettings } from "../src/settings.ts";
import { signInitData } from "../src/telegram.ts";
import { Wooordhunt } from "../src/wooordhunt.ts";

const OWNER = 111;
const FRIEND = 222;
const TOKEN = "1:test";
const DAY = 24 * 3_600_000;
const EDIT: CardEdit = { translation: "правильный", senses: [], sentenceTranslation: null, transcription: null };

let dir: string;
let db: DatabaseSync;
let cards: Cards;
let app: ReturnType<typeof createHttp>;
/** What Cloudflare was asked, and how it answers. */
let asked: { url: string; auth: string; text: string }[];
let answer: (url: string) => Response;
let drawn: number;

const jpeg = (n: number): Uint8Array => Uint8Array.from([0xff, 0xd8, 0xff, 0xe0, n]);
const painter = (url: string): Response =>
  Response.json({ result: url.includes("llama") ? { response: ` Scene\n${drawn} ` } : { image: Buffer.from(jpeg(drawn++)).toString("base64") } });

function build(artist: Artist | null): ReturnType<typeof createHttp> {
  const settings = new UserSettings(db);
  const devices = new Devices(db);
  return createHttp({
    devices, pairings: new Pairings(devices), cards, reviews: new Reviews(db, settings), settings, wooordhunt: new Wooordhunt(db),
    artist, botToken: TOKEN, allowedUserIds: new Set([OWNER, FRIEND]), appDir: dir, botName: () => null,
  });
}

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "curl-cards-pictures-"));
  writeFileSync(join(dir, "index.html"), "x");
  db = openDatabase(join(dir, "cards.db"));
  cards = new Cards(db, join(dir, "media"));
  asked = [];
  drawn = 0;
  answer = painter;
  app = build(new Artist({ id: "acc", token: "secret" }, (async (url: string, init: RequestInit) => {
    const text = typeof init.body === "string" ? init.body : String((init.body as FormData).get("prompt"));
    asked.push({ url, auth: (init.headers as Record<string, string>).authorization!, text });
    return answer(url);
  }) as typeof fetch));
});

afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true });
});

const add = (term: string, userId = OWNER): number =>
  cards.add(userId, {
    sourceLanguage: "en", targetLanguage: "ru", term, selection: term, translation: "право", forms: [],
    senses: [{ partOfSpeech: "adj", terms: ["верный"] }], pronunciation: null, transcription: null, sentence: "You were right.",
    sentenceTranslation: null, mediaTitle: "Secret Show", mediaShow: null, mediaEpisode: null, mediaPositionMs: null, savedAt: 1,
  }, []).id;

const call = (path: string, method = "GET", body?: unknown, userId = OWNER) => {
  const fields = { auth_date: String(Math.floor(Date.now() / 1000)), user: JSON.stringify({ id: userId, first_name: "Name" }) };
  const authorization = `tma ${new URLSearchParams({ ...fields, hash: signInitData(fields, TOKEN) })}`;
  return app.request(`/api/app${path}`, { method, headers: { authorization }, body: body === undefined ? undefined : JSON.stringify(body) });
};
const draw = async (id: number, body: unknown = {}): Promise<string> => {
  const response = await call(`/cards/${id}/drawings`, "POST", body);
  assert.equal(response.status, 200);
  return ((await response.json()) as Drawn).picture;
};
const pictureOf = async (id: number): Promise<string | null> => ((await (await call(`/cards/${id}`)).json()) as ReviewCard).picture;
const files = (): string[] => readdirSync(join(dir, "media"));

test("a drawing is a draft until the card is saved with it; other drafts then go", async () => {
  const id = add("right");
  const first = await draw(id);
  const second = await draw(id);
  assert.equal(await pictureOf(id), null);
  const file = await call(`/pictures/${second}`);
  assert.equal(file.headers.get("content-type"), "image/jpeg");
  assert.deepEqual(new Uint8Array(await file.arrayBuffer()), jpeg(1));

  const saved = (await (await call(`/cards/${id}`, "PUT", { ...EDIT, picture: second })).json()) as ReviewCard;
  assert.equal(saved.picture, second);
  assert.equal((await call(`/pictures/${first}`)).status, 404);
  assert.deepEqual(files(), [`${second}.jpg`]);

  // An app opened before pictures existed says nothing about them.
  await call(`/cards/${id}`, "PUT", EDIT);
  assert.equal(await pictureOf(id), second);
  await call(`/cards/${id}`, "PUT", { ...EDIT, picture: null });
  assert.equal(await pictureOf(id), null);
  assert.deepEqual(files(), []);
});

test("the artist gets the word, the corrected meaning, the idea and the style, and nothing about the user", async () => {
  const id = add("right");
  await draw(id, { translation: "правильный", idea: "  учитель ставит галочку " });
  assert.deepEqual(asked.map(({ url, auth }) => [url.split("/ai/run/")[0], auth]), Array(2).fill(["https://api.cloudflare.com/client/v4/accounts/acc", "Bearer secret"]));
  const [brief, prompt] = asked.map(({ text }) => text);
  for (const part of ["Word: right", "(in Russian): правильный", "верный", "You were right.", "exactly this: учитель ставит галочку"]) assert.ok(brief!.includes(part), part);
  assert.ok(!/право\b|Secret Show|111|Name/.test(brief!));
  assert.match(prompt!, /^Scene 0 Modern flat vector/);

  await call("/settings", "PUT", { pictures: "film" });
  await draw(id);
  assert.match(asked[3]!.text, /Cinematic/);
  assert.match(asked[2]!.text, /not liked.*- Scene 0/s);
});

test("nobody can draw for, see or use a picture of someone else's card", async () => {
  const mine = add("right");
  const theirs = add("right", FRIEND);
  const picture = await draw(mine);
  assert.equal((await call(`/cards/${mine}/drawings`, "POST", {}, FRIEND)).status, 404);
  assert.equal((await call(`/pictures/${picture}`, "GET", undefined, FRIEND)).status, 404);
  assert.equal((await call(`/cards/${theirs}`, "PUT", { ...EDIT, picture }, FRIEND)).status, 400);
  assert.equal((await call(`/cards/${mine}`, "PUT", { ...EDIT, picture: "../../cards" })).status, 400);
  assert.equal((await (await call(`/cards/${theirs}`, "GET", undefined, FRIEND)).json() as ReviewCard).translation, "право"); // nothing half-saved
  assert.equal((await app.request(`/api/app/pictures/${picture}`)).status, 401);
});

test("says when the free allowance is used up, and survives other failures", async () => {
  const id = add("right");
  const status = async (response: () => Response): Promise<number> => {
    answer = response;
    return (await call(`/cards/${id}/drawings`, "POST", {})).status;
  };
  assert.equal(await status(() => Response.json({ errors: [{ code: 4006, message: "you have used up your daily free allocation" }] }, { status: 429 })), 503);
  assert.equal(await status(() => Response.json({ errors: [{ code: 3040, message: "busy" }] }, { status: 429 })), 502);
  assert.equal(await status(() => Response.json({ result: { response: "A scene", image: "bm8=" } })), 502);
  assert.equal(await status(() => { throw new Error("offline"); }), 502);
  assert.deepEqual(files(), []);
  app = build(null);
  assert.equal(await status(() => new Response()), 501);
});

test("unsaved drawings go after a day, saved ones stay, and deleting a card deletes its pictures", async () => {
  const id = add("right");
  const saved = await draw(id);
  await call(`/cards/${id}`, "PUT", { ...EDIT, picture: saved });
  const draft = await draw(id);
  const other = add("left");
  const later = cards.addDrawing(OWNER, other, { jpeg: jpeg(99), scene: "s" }, Date.now() + DAY + 1_000)!;
  assert.equal(existsSync(join(dir, "media", `${draft}.jpg`)), false);
  assert.deepEqual(files().sort(), [`${saved}.jpg`, `${later}.jpg`].sort());
  await call(`/cards/${id}`, "DELETE");
  assert.deepEqual(files(), [`${later}.jpg`]);
});

test("drawing needs both Cloudflare values", () => {
  assert.deepEqual(readConfig({ CLOUDFLARE_ACCOUNT_ID: " a ", CLOUDFLARE_API_TOKEN: '"b"' }).cloudflare, { id: "a", token: "b" });
  assert.equal(readConfig({ CLOUDFLARE_ACCOUNT_ID: "a" }).cloudflare, null);
});
