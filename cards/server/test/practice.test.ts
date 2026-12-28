import assert from "node:assert/strict";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { check, hints } from "../../app/src/practice.ts";
import type { Grade } from "../src/api.ts";
import { Cards } from "../src/cards.ts";
import { openDatabase } from "../src/db.ts";
import { Reviews } from "../src/reviews.ts";
import { UserSettings } from "../src/settings.ts";

const USER = 1;
const DAY = 24 * 3_600_000;
const NOON = Date.UTC(2026, 11, 23, 12);

test("the tasks take turns, and a forgotten word is shown first", () => {
  const dir = mkdtempSync(join(tmpdir(), "curl-cards-practice-"));
  const db = openDatabase(join(dir, "cards.db"));
  const settings = new UserSettings(db);
  const reviews = new Reviews(db, settings);
  const { id } = new Cards(db, join(dir, "media")).add(USER, {
    sourceLanguage: "en", targetLanguage: "ru", term: "blow", selection: "blew", translation: "дуть", senses: [], forms: [],
    pronunciation: null, transcription: null, sentence: "x", sentenceTranslation: null, mediaTitle: null, mediaShow: null,
    mediaEpisode: null, mediaPositionMs: null, savedAt: 1,
  }, []);
  let now = NOON;
  const task = (): string => reviews.card(id).task;
  const answer = (grade: Grade): string => {
    now = Math.max(now + 1, (db.prepare("SELECT due_at FROM card").get()!.due_at as number | null) ?? 0);
    assert.ok(reviews.grade(USER, id, grade, reviews.card(id).reps, now));
    return task();
  };
  assert.deepEqual([task(), reviews.home(USER, now).deck.map((card) => card.text)], ["recognize", ["blow"]]);
  assert.equal(answer(1), "recognize"); // still being shown
  assert.equal(answer(3), "type");
  assert.equal(answer(3), "recognize");
  assert.equal(answer(3), "recall");
  assert.deepEqual(reviews.home(USER, now + 400 * DAY).deck.map((card) => card.text), ["дуть"]); // the preview doesn't give the word away
  assert.equal(answer(1), "recognize"); // forgotten
  assert.equal(reviews.undo(USER, id)!.task, "recall");

  settings.update(USER, { recall: false, typing: false });
  assert.equal(task(), "recognize");
  settings.update(USER, { typing: true });
  assert.deepEqual([task(), answer(3)].sort(), ["recognize", "type"]);
  db.close();
  rmSync(dir, { recursive: true });
});

test("hints start with the word itself and end with its line", () => {
  const card = { term: "blow", selection: "blew", sentence: "You totally blew it. It blew up, a blow!" };
  assert.deepEqual(hints(card), ["b___", "bl__", "You totally bl__ it. It bl__ up, a bl__!"]);
  assert.deepEqual(hints({ term: "give up", selection: "gave up", sentence: "Never seen." }), ["g___ u_", "gi__ u_"]);
  assert.deepEqual(hints({ term: "well-off", selection: "well-off", sentence: "Well-off." }), ["w___-___", "well-___"]);
  assert.deepEqual(hints({ term: "go", selection: "go", sentence: "Let's go, good dog." }), ["g_", "Let's g_, good dog."]);
  assert.deepEqual(hints({ term: "go", selection: "go", sentence: "go" }), ["g_"]);
});

test("typed answers: capitals and punctuation don't matter, slips and other forms are close", () => {
  const blow = { term: "blow", selection: "blew", forms: ["blow", "blew", "blown"] };
  const word = (term: string) => ({ term, selection: term, forms: [] });
  for (const typed of ["blow", " Blow! ", "to blow", "a blow"]) assert.equal(check(blow, typed), "right", typed);
  for (const typed of ["blew", "blown", "blwo", "blo", "bloow"]) assert.equal(check(blow, typed), "close", typed);
  for (const typed of ["wind", "", "to", "b"]) assert.equal(check(blow, typed), "wrong", typed);
  assert.equal(check(word("don't"), "don’t"), "right");
  assert.equal(check(word("well-off"), "well off"), "right");
  assert.equal(check(word("misunderstanding"), "missunderstandng"), "close");
  assert.equal(check(word("go on"), "on"), "wrong");
  assert.equal(check(word("cat"), "car"), "wrong"); // another word, not a slip
  assert.equal(check(word("café"), "cafe"), "close");
});
