import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, renameSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import type { DatabaseSync } from "node:sqlite";
import { type CardEdit, MAX_TAG_LENGTH, MAX_TAGS, type TypedWord, type Word, type Words } from "./api.ts";
import { transaction } from "./db.ts";
import type { Drawing, DrawingRequest } from "./pictures.ts";
import { HAS_TAG, SOURCE } from "./reviews.ts";

export interface Sense {
  partOfSpeech: string;
  terms: string[];
}

/** A saved word as the player sends it. */
export interface NewCard {
  sourceLanguage: string;
  targetLanguage: string;
  term: string;
  selection: string;
  translation: string;
  senses: Sense[];
  forms: string[];
  pronunciation: string | null;
  transcription: string | null;
  sentence: string;
  sentenceTranslation: string | null;
  mediaTitle: string | null;
  mediaShow: string | null;
  mediaEpisode: string | null;
  mediaPositionMs: number | null;
  savedAt: number;
  tags?: string[];
}

export interface NewAudio {
  /** "US", "UK", or null for a single recording. */
  label: string | null;
  bytes: Uint8Array;
}

/** The request is malformed; the message is safe to send back. */
export class InvalidCard extends Error {}

const MAX_TEXT = 2_000;
const MAX_LIST = 40;
const MAX_TERM = 100;
const PAGE = 100;
/** Pictures that were drawn but not saved are kept this long. */
const DRAFT_MS = 24 * 3_600_000;
/** The scenes a new picture should differ from. */
const EARLIER = 4;

/** Reads checked values out of JSON from outside. */
function reader(input: unknown) {
  if (typeof input !== "object" || input === null || Array.isArray(input)) throw new InvalidCard("card must be an object");
  const o = input as Record<string, unknown>;
  const optional = (key: string): string | null => {
    const value = o[key];
    if (value === undefined || value === null) return null;
    if (typeof value !== "string" || value.length > MAX_TEXT) throw new InvalidCard(`${key} must be a short text`);
    return value.trim() || null;
  };
  const required = (key: string): string => {
    const value = optional(key);
    if (value === null) throw new InvalidCard(`${key} is missing`);
    return value;
  };
  const language = (key: string): string => {
    const value = required(key);
    if (!/^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$/.test(value)) throw new InvalidCard(`${key} must be a language code`);
    return value;
  };
  const time = (key: string): number | null => {
    const value = o[key];
    if (value === undefined || value === null) return null;
    if (!Number.isSafeInteger(value) || (value as number) < 0) throw new InvalidCard(`${key} must be milliseconds`);
    return value as number;
  };
  const texts = (value: unknown, key: string): string[] => {
    if (value === undefined || value === null) return [];
    const valid =
      Array.isArray(value) &&
      value.length <= MAX_LIST &&
      value.every((v) => typeof v === "string" && v.length <= MAX_TEXT);
    if (!valid) throw new InvalidCard(`${key} must be a list of texts`);
    return value;
  };
  const senses = (): Sense[] => {
    const value = o.senses ?? [];
    if (!Array.isArray(value) || value.length > MAX_LIST) throw new InvalidCard("senses must be a list");
    return value.map((sense: Record<string, unknown> | null) => {
      const partOfSpeech = sense?.partOfSpeech;
      if (typeof partOfSpeech !== "string" || partOfSpeech.length > MAX_TEXT) throw new InvalidCard("senses are malformed");
      return { partOfSpeech, terms: texts(sense?.terms, "senses.terms") };
    });
  };
  return { optional, required, language, time, list: (key: string) => texts(o[key], key), senses };
}

/** Checks the player's JSON and keeps only known fields. */
export function parseCard(input: unknown): NewCard {
  const { optional, required, language, time, list, senses } = reader(input);
  return {
    sourceLanguage: language("sourceLanguage"),
    targetLanguage: language("targetLanguage"),
    term: required("term"),
    selection: required("selection"),
    translation: required("translation"),
    senses: senses(),
    forms: list("forms"),
    pronunciation: optional("pronunciation"),
    transcription: optional("transcription"),
    sentence: required("sentence"),
    sentenceTranslation: optional("sentenceTranslation"),
    mediaTitle: optional("mediaTitle"),
    mediaShow: optional("mediaShow"),
    mediaEpisode: optional("mediaEpisode"),
    mediaPositionMs: time("mediaPositionMs"),
    savedAt: time("savedAt") ?? Date.now(),
  };
}

/** Tags without "#" and extra spaces, each one once. */
function parseTags(texts: string[]): string[] {
  const tags = new Map<string, string>();
  for (const text of texts) {
    const tag = text.replace(/^[\s#]+/, "").replace(/[\s,]+/g, " ").trim();
    if (tag.length > MAX_TAG_LENGTH) throw new InvalidCard("a tag is too long");
    if (tag && !tags.has(tag.toLowerCase())) tags.set(tag.toLowerCase(), tag);
  }
  if (tags.size > MAX_TAGS) throw new InvalidCard("too many tags");
  return [...tags.values()];
}

/** Checks a word typed in the Mini App. */
export function parseTyped(input: unknown): TypedWord {
  const { optional, required, language, list } = reader(input);
  const term = required("term").replace(/\s+/g, " ");
  if (term.length > MAX_TERM) throw new InvalidCard("term is too long");
  return {
    sourceLanguage: language("sourceLanguage"),
    targetLanguage: language("targetLanguage"),
    term,
    translation: required("translation"),
    sentence: optional("sentence") ?? "",
    sentenceTranslation: optional("sentenceTranslation"),
    tags: parseTags(list("tags")),
  };
}

/** Checks a correction made in the Mini App. */
export function parseEdit(input: unknown): CardEdit {
  const { optional, required, list, senses } = reader(input);
  const picture = optional("picture");
  const tags = parseTags(list("tags"));
  const sentence = optional("sentence") ?? "";
  return {
    ...((input as CardEdit).sentence === undefined ? {} : { sentence }),
    ...((input as CardEdit).tags === undefined ? {} : { tags }),
    ...((input as CardEdit).picture === undefined ? {} : { picture }),
    translation: required("translation"),
    senses: senses(),
    sentenceTranslation: optional("sentenceTranslation"),
    transcription: optional("transcription"),
  };
}

/** MP3 data starts with an ID3 tag or an MPEG frame header. */
export function isMp3(bytes: Uint8Array): boolean {
  const id3 = bytes[0] === 0x49 && bytes[1] === 0x44 && bytes[2] === 0x33;
  return id3 || (bytes[0] === 0xff && ((bytes[1] ?? 0) & 0xe0) === 0xe0);
}

const WORD = `id, source_lang, term, translation, ${SOURCE} AS source, media_episode, state, due_at, suspended`;

const toWord = (row: Record<string, unknown>): Word => ({
  id: row.id as number,
  language: row.source_lang as string,
  term: row.term as string,
  translation: row.translation as string,
  source: row.source as string | null,
  episode: row.media_episode as string | null,
  isNew: row.state === 0,
  dueAt: row.due_at as number | null,
  suspended: row.suspended === 1,
});

export class Cards {
  private readonly db: DatabaseSync;
  private readonly mediaDir: string;

  constructor(db: DatabaseSync, mediaDir: string) {
    this.db = db;
    this.mediaDir = mediaDir;
    mkdirSync(mediaDir, { recursive: true });
  }

  /**
   * Adds the card, or returns the one that exists: a word is unique per user and language pair,
   * so a retry, or the same word saved on another device, never makes a second card.
   */
  add(userId: number, card: NewCard, audio: NewAudio[], now = Date.now()): { id: number; created: boolean } {
    const files = audio.map(({ label, bytes }) => ({ label, sha256: this.store(bytes, "mp3") }));
    return transaction(this.db, () => {
      const key = card.term.toLowerCase();
      const added = this.db
        .prepare(
          `INSERT INTO card (user_id, source_lang, target_lang, term, term_key, selection, translation, senses, forms,
             pronunciation, transcription, sentence, sentence_translation, media_title, media_show, media_episode,
             media_pos_ms, saved_at, created_at)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
           ON CONFLICT DO NOTHING RETURNING id`,
        )
        .get(
          userId, card.sourceLanguage, card.targetLanguage, card.term, key, card.selection, card.translation,
          JSON.stringify(card.senses), JSON.stringify(card.forms), card.pronunciation, card.transcription,
          card.sentence, card.sentenceTranslation, card.mediaTitle, card.mediaShow, card.mediaEpisode,
          card.mediaPositionMs, card.savedAt, now,
        );
      const row =
        added ??
        this.db
          .prepare("SELECT id FROM card WHERE user_id = ? AND source_lang = ? AND target_lang = ? AND term_key = ?")
          .get(userId, card.sourceLanguage, card.targetLanguage, key);
      const id = row!.id as number;
      if (added && card.tags) this.setTags(userId, id, card.tags);
      // Also fills in audio for a card that was first sent without any.
      const hasAudio = this.db.prepare("SELECT 1 FROM card_audio WHERE card_id = ?").get(id) !== undefined;
      if (!hasAudio) {
        const insert = this.db.prepare("INSERT INTO card_audio (card_id, position, label, sha256) VALUES (?, ?, ?, ?)");
        files.forEach((file, position) => insert.run(id, position, file.label, file.sha256));
      }
      return { id, created: added !== undefined };
    });
  }

  find(userId: number, { sourceLanguage, targetLanguage, term }: Pick<NewCard, "sourceLanguage" | "targetLanguage" | "term">): number | null {
    const row = this.db
      .prepare("SELECT id FROM card WHERE user_id = ? AND source_lang = ? AND target_lang = ? AND term_key = ?")
      .get(userId, sourceLanguage, targetLanguage, term.toLowerCase());
    return (row?.id as number | undefined) ?? null;
  }

  /** The language pairs of the user's cards, the last used first. */
  languages(userId: number): { source: string; target: string }[] {
    return this.db
      .prepare("SELECT source_lang AS source, target_lang AS target FROM card WHERE user_id = ? GROUP BY 1, 2 ORDER BY max(saved_at) DESC, max(id) DESC")
      .all(userId) as { source: string; target: string }[];
  }

  count(userId: number): number {
    return this.db.prepare("SELECT count(*) AS n FROM card WHERE user_id = ?").get(userId)!.n as number;
  }

  word(userId: number, id: number): Pick<NewCard, "term" | "sourceLanguage" | "targetLanguage"> | null {
    const row = this.db.prepare("SELECT term, source_lang, target_lang FROM card WHERE id = ? AND user_id = ?").get(id, userId);
    return row
      ? { term: row.term as string, sourceLanguage: row.source_lang as string, targetLanguage: row.target_lang as string }
      : null;
  }

  /** Corrects the user's own card; its review schedule stays. False when there is no such card. */
  edit(userId: number, id: number, { translation, senses, sentenceTranslation, transcription, picture, tags, sentence }: CardEdit): boolean {
    const unused = transaction(this.db, () => {
      const changed = this.db
        .prepare(
          `UPDATE card SET translation = ?, senses = ?, sentence_translation = ?, transcription = ?
           WHERE id = ? AND user_id = ?`,
        )
        .run(translation, JSON.stringify(senses), sentenceTranslation, transcription, id, userId).changes;
      if (changed === 0) return null;
      if (tags) this.setTags(userId, id, tags);
      if (sentence !== undefined) {
        this.db.prepare("UPDATE card SET sentence = ? WHERE id = ? AND media_title IS NULL AND media_show IS NULL").run(sentence, id);
      }
      if (picture === undefined) return [];
      if (picture && !this.db.prepare("SELECT 1 FROM drawing WHERE card_id = ? AND sha256 = ?").get(id, picture)) {
        throw new InvalidCard("picture was not drawn for this card");
      }
      this.db.prepare("UPDATE card SET picture = ? WHERE id = ?").run(picture, id);
      return this.db.prepare("DELETE FROM drawing WHERE card_id = ? AND sha256 IS NOT ? RETURNING sha256").all(id, picture);
    });
    this.deletePictures(unused ?? []);
    return unused !== null;
  }

  /** The user's tags, the most used first. */
  tags(userId: number): string[] {
    return this.db
      .prepare(
        `SELECT min(tag) AS tag FROM card_tag JOIN card ON card.id = card_id WHERE user_id = ?
         GROUP BY tag_key ORDER BY count(*) DESC, tag_key`,
      )
      .all(userId)
      .map((row) => row.tag as string);
  }

  /** A tag the user already has keeps its spelling: "Work" and "work" are one tag. */
  private setTags(userId: number, id: number, tags: string[]): void {
    const known = new Map(this.tags(userId).map((tag) => [tag.toLowerCase(), tag]));
    this.db.prepare("DELETE FROM card_tag WHERE card_id = ?").run(id);
    const insert = this.db.prepare("INSERT INTO card_tag (card_id, tag_key, tag) VALUES (?, ?, ?)");
    for (const tag of tags) insert.run(id, tag.toLowerCase(), known.get(tag.toLowerCase()) ?? tag);
  }

  /** What the artist needs to know about the user's card. */
  toDraw(userId: number, id: number): Omit<DrawingRequest, "style" | "idea"> | null {
    const row = this.db
      .prepare("SELECT term, translation, senses, sentence, target_lang FROM card WHERE id = ? AND user_id = ?")
      .get(id, userId);
    if (!row) return null;
    const earlier = this.db.prepare("SELECT scene FROM drawing WHERE card_id = ? ORDER BY drawn_at DESC LIMIT ?").all(id, EARLIER);
    return {
      term: row.term as string,
      translation: row.translation as string,
      senses: JSON.parse(row.senses as string) as Sense[],
      sentence: row.sentence as string,
      targetLanguage: row.target_lang as string,
      earlier: earlier.map(({ scene }) => scene as string),
    };
  }

  /** Keeps a new picture as a draft and clears away old drafts. Null when the card is gone by now. */
  addDrawing(userId: number, id: number, { jpeg, scene }: Drawing, now = Date.now()): string | null {
    if (!this.word(userId, id)) return null;
    const sha256 = this.store(jpeg, "jpg");
    this.db.prepare("INSERT OR REPLACE INTO drawing (card_id, sha256, scene, drawn_at) VALUES (?, ?, ?, ?)").run(id, sha256, scene, now);
    this.deletePictures(this.db
      .prepare(
        `DELETE FROM drawing WHERE drawn_at < ?
         AND sha256 IS NOT (SELECT picture FROM card WHERE card.id = card_id) RETURNING sha256`,
      )
      .all(now - DRAFT_MS));
    return sha256;
  }

  /** A picture drawn for one of the user's cards. */
  picture(userId: number, sha256: string): Uint8Array<ArrayBuffer> | null {
    const own = this.db
      .prepare("SELECT 1 FROM drawing JOIN card ON card.id = card_id WHERE sha256 = ? AND user_id = ?")
      .get(sha256, userId);
    return own ? this.read(`${sha256}.jpg`) : null;
  }

  /** The user's words, newest first; [search] looks in the word and its translation, [tag] keeps the words that have it. */
  list(userId: number, search: string, offset: number, tag: string | null = null): Words {
    const pattern = `%${search.toLowerCase().trim().replace(/[\\%_]/g, "\\$&")}%`;
    const where =
      "user_id = ? AND (term_key LIKE ? ESCAPE '\\' OR fold(translation) LIKE ? ESCAPE '\\')" +
      (tag === null ? "" : ` AND ${HAS_TAG}`);
    const values = [userId, pattern, pattern, ...(tag === null ? [] : [tag.toLowerCase()])];
    const total = this.db.prepare(`SELECT count(*) AS n FROM card WHERE ${where}`).get(...values)!.n;
    const rows = this.db
      .prepare(
        `SELECT ${WORD}
         FROM card WHERE ${where} ORDER BY saved_at DESC, id DESC LIMIT ${PAGE} OFFSET ?`,
      )
      .all(...values, offset);
    return {
      total: total as number,
      words: rows.map(toWord),
    };
  }

  /** One of the user's words as the list shows it. */
  listed(userId: number, id: number): Word | null {
    const row = this.db.prepare(`SELECT ${WORD} FROM card WHERE id = ? AND user_id = ?`).get(id, userId);
    return row ? toWord(row) : null;
  }

  /** Deletes the user's card, its pictures, and the recordings no other card uses. Its past answers still count. */
  remove(userId: number, id: number): boolean {
    const unused = transaction(this.db, () => {
      const files = this.db
        .prepare("SELECT sha256 FROM card_audio JOIN card ON card.id = card_id WHERE card_id = ? AND user_id = ?")
        .all(id, userId);
      const pictures = this.db
        .prepare("SELECT sha256 FROM drawing JOIN card ON card.id = card_id WHERE card_id = ? AND user_id = ?")
        .all(id, userId);
      if (this.db.prepare("DELETE FROM card WHERE id = ? AND user_id = ?").run(id, userId).changes === 0) return null;
      const used = this.db.prepare("SELECT 1 FROM card_audio WHERE sha256 = ?");
      return { audio: files.filter((file) => used.get(file.sha256!) === undefined), pictures };
    });
    for (const { sha256 } of unused?.audio ?? []) rmSync(join(this.mediaDir, `${sha256}.mp3`), { force: true });
    this.deletePictures(unused?.pictures ?? []);
    return unused !== null;
  }

  /** A recording that belongs to one of the user's cards. */
  audio(userId: number, sha256: string): Uint8Array<ArrayBuffer> | null {
    const own = this.db
      .prepare("SELECT 1 FROM card_audio JOIN card ON card.id = card_id WHERE sha256 = ? AND user_id = ?")
      .get(sha256, userId);
    return own ? this.read(`${sha256}.mp3`) : null;
  }

  private read(name: string): Uint8Array<ArrayBuffer> | null {
    const path = join(this.mediaDir, name);
    return existsSync(path) ? new Uint8Array(readFileSync(path)) : null;
  }

  /** Deletes the files of drawings already gone from the database, unless another card has the same one. */
  private deletePictures(drawings: Record<string, unknown>[]): void {
    const used = this.db.prepare("SELECT 1 FROM drawing WHERE sha256 = ?");
    for (const { sha256 } of drawings) {
      if (used.get(sha256 as string) === undefined) rmSync(join(this.mediaDir, `${sha256}.jpg`), { force: true });
    }
  }

  /** Files are named by content, so the same one is kept once. */
  private store(bytes: Uint8Array, type: "mp3" | "jpg"): string {
    const sha256 = createHash("sha256").update(bytes).digest("hex");
    const path = join(this.mediaDir, `${sha256}.${type}`);
    if (!existsSync(path)) {
      writeFileSync(`${path}.tmp`, bytes);
      renameSync(`${path}.tmp`, path);
    }
    return sha256;
  }
}
