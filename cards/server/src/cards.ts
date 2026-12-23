import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import type { DatabaseSync } from "node:sqlite";
import type { CardEdit } from "./api.ts";
import { transaction } from "./db.ts";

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

/** Checks a correction made in the Mini App. */
export function parseEdit(input: unknown): CardEdit {
  const { optional, required, senses } = reader(input);
  return {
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
    const files = audio.map(({ label, bytes }) => ({ label, sha256: this.store(bytes) }));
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
      // Also fills in audio for a card that was first sent without any.
      const hasAudio = this.db.prepare("SELECT 1 FROM card_audio WHERE card_id = ?").get(id) !== undefined;
      if (!hasAudio) {
        const insert = this.db.prepare("INSERT INTO card_audio (card_id, position, label, sha256) VALUES (?, ?, ?, ?)");
        files.forEach((file, position) => insert.run(id, position, file.label, file.sha256));
      }
      return { id, created: added !== undefined };
    });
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
  edit(userId: number, id: number, { translation, senses, sentenceTranslation, transcription }: CardEdit): boolean {
    return this.db
      .prepare(
        `UPDATE card SET translation = ?, senses = ?, sentence_translation = ?, transcription = ?
         WHERE id = ? AND user_id = ?`,
      )
      .run(translation, JSON.stringify(senses), sentenceTranslation, transcription, id, userId).changes > 0;
  }

  /** A recording that belongs to one of the user's cards. */
  audio(userId: number, sha256: string): Uint8Array<ArrayBuffer> | null {
    const own = this.db
      .prepare("SELECT 1 FROM card_audio JOIN card ON card.id = card_id WHERE sha256 = ? AND user_id = ?")
      .get(sha256, userId);
    const path = join(this.mediaDir, `${sha256}.mp3`);
    return own && existsSync(path) ? new Uint8Array(readFileSync(path)) : null;
  }

  /** Files are named by content, so the same recording is kept once. */
  private store(bytes: Uint8Array): string {
    const sha256 = createHash("sha256").update(bytes).digest("hex");
    const path = join(this.mediaDir, `${sha256}.mp3`);
    if (!existsSync(path)) {
      writeFileSync(`${path}.tmp`, bytes);
      renameSync(`${path}.tmp`, path);
    }
    return sha256;
  }
}
