import assert from "node:assert/strict";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { after, test } from "node:test";
import type { Added, Languages, ReviewCard, Suggestion, TypedWord } from "../src/api.ts";
import { Cards } from "../src/cards.ts";
import { openDatabase } from "../src/db.ts";
import { Devices, Pairings } from "../src/devices.ts";
import { createHttp } from "../src/http.ts";
import { Reviews } from "../src/reviews.ts";
import { UserSettings } from "../src/settings.ts";
import { signInitData } from "../src/telegram.ts";
import { Wooordhunt } from "../src/wooordhunt.ts";

const PAGE = `<div id="wd"><h1>Right</h1><div id="us_tr_sound"><span class="transcription">|raɪt|</span></div></div>
<div id="content_in_russian"><div class="t_inline_en">правый, прямой</div>
<h4 class="pos_item">прилагательное ↓</h4><div class="tr">- верный, правильный (о решении)<br>- past от blow<br></div>
<h3>Примеры с переводом</h3><div><p class="ex_o">What is the right time?</p><p class="ex_t">Каково точное время?</p></div></div>`;
const MP3 = Uint8Array.from([0xff, 0xfb, 0x90, 0x00, 1, 2, 3]);
let online = true;
const asked: string[] = [];
const site = (async (url: string) => {
  asked.push(url);
  if (!online) throw new Error("offline");
  if (url.endsWith("/us/right.mp3")) return new Response(MP3);
  if (url.endsWith("/word/right")) return new Response(PAGE);
  return new Response("<html>not found</html>", { status: 404 });
}) as typeof fetch;

const dir = mkdtempSync(join(tmpdir(), "curl-cards-typed-"));
const db = openDatabase(join(dir, "cards.db"));
const cards = new Cards(db, join(dir, "media"));
const settings = new UserSettings(db);
const devices = new Devices(db);
const app = createHttp({
  devices, pairings: new Pairings(devices), cards, reviews: new Reviews(db, settings), settings, wooordhunt: new Wooordhunt(db, site), artist: null,
  botToken: "1:test", allowedUserIds: new Set([1, 2]), appDir: dir, botName: () => null,
});
after(() => { db.close(); rmSync(dir, { recursive: true }); });

const call = async <T>(path: string, method = "GET", body?: unknown, userId = 1): Promise<{ status: number; json: T }> => {
  const fields = { auth_date: String(Math.floor(Date.now() / 1000)), user: JSON.stringify({ id: userId, language_code: "ru" }) };
  const authorization = `tma ${new URLSearchParams({ ...fields, hash: signInitData(fields, "1:test") })}`;
  const response = await app.request(`/api/app${path}`, { method, headers: { authorization }, body: body === undefined ? undefined : JSON.stringify(body) });
  return { status: response.status, json: await response.json() as T };
};
const typed = (values: Partial<TypedWord>): TypedWord => ({
  sourceLanguage: "en", targetLanguage: "ru", term: "right", translation: "правильный", sentence: "", sentenceTranslation: null, tags: [], ...values,
});

test("a typed word gets meanings, transcription and sound from the dictionary", async () => {
  assert.deepEqual((await call<Languages[]>("/languages")).json, [{ source: "en", target: "ru", dictionary: true }]);
  const { json: found } = await call<Suggestion>("/lookup?term=right&source=en&target=ru");
  assert.deepEqual(found.translations, ["правый", "прямой", "верный", "правильный"]);
  assert.equal(found.examples[0]!.translation, "Каково точное время?");

  const { json: added } = await call<Added>("/cards", "POST", typed({ term: "  right ", tags: ["#Работа"] }));
  assert.deepEqual([added.created, added.word.term, added.word.isNew], [true, "right", true]);
  const { json: card } = await call<ReviewCard>(`/cards/${added.word.id}`);
  assert.deepEqual([card.translation, card.pronunciation, card.tags, card.sentence], ["правильный", "raɪt", ["Работа"], ""]);
  assert.deepEqual(card.senses, [{ partOfSpeech: "прилагательное", terms: ["верный", "правильный"] }]);
  assert.deepEqual(card.audio.map(({ label }) => label), ["US"]);

  // The same word again: nothing changes, for this user only.
  const again = (await call<Added>("/cards", "POST", typed({ term: "Right", translation: "x" }))).json;
  assert.deepEqual([again.created, again.word.id, again.word.translation], [false, added.word.id, "правильный"]);
  assert.equal((await call<Added>("/cards", "POST", typed({}), 2)).json.created, true);
});

test("a word can be added without the dictionary", async () => {
  online = false;
  assert.equal((await call("/lookup?term=qwerty&source=en&target=ru")).json, null);
  assert.equal((await call<Added>("/cards", "POST", typed({ term: "qwerty" }))).json.created, true);
  online = true;
  const before = asked.length;
  assert.equal((await call("/lookup?term=chien&source=fr&target=ru")).json, null);
  assert.equal((await call<Added>("/cards", "POST", typed({ sourceLanguage: "fr", term: "chien" }))).json.created, true);
  assert.equal(asked.length, before); // not an English word: nobody is asked
  assert.deepEqual((await call<Languages[]>("/languages")).json.map(({ source }) => source), ["fr", "en"]);
});

test("the phrase of a typed word can be changed later, one from a show can't", async () => {
  const edit = { translation: "x", senses: [], sentenceTranslation: null, transcription: null, sentence: "New line." };
  const own = (await call<Added>("/cards", "POST", typed({ term: "own" }))).json.word.id;
  assert.equal((await call<ReviewCard>(`/cards/${own}`, "PUT", edit)).json.sentence, "New line.");
  const shown = cards.add(1, { ...typed({ term: "shown" }), selection: "shown", sentence: "Said.", senses: [], forms: [], pronunciation: null, transcription: null, mediaTitle: "Film", mediaShow: null, mediaEpisode: null, mediaPositionMs: null, savedAt: 1 }, []).id;
  assert.equal((await call<ReviewCard>(`/cards/${shown}`, "PUT", edit)).json.sentence, "Said.");
});

test("a malformed word is refused", async () => {
  for (const bad of [null, {}, typed({ term: " " }), typed({ translation: "" }), typed({ term: "x".repeat(101) }), typed({ sourceLanguage: "?" })]) {
    assert.equal((await call("/cards", "POST", bad)).status, 400);
  }
  assert.equal((await call("/lookup?term=")).status, 400);
});
