import type { DatabaseSync } from "node:sqlite";
import { type Card as FsrsCard, createEmptyCard, fsrs, type Grade as FsrsGrade, State } from "ts-fsrs";
import type { Grade, Graded, Home, ReviewCard } from "./api.ts";
import { transaction } from "./db.ts";
import type { UserSettings } from "./settings.ts";

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
/** Reviews after midnight still belong to the evening before. */
const DAY_STARTS_AT = 4 * HOUR;
/** A card being learned may come back this much early when nothing else is left. */
const LEARN_AHEAD = 20 * 60_000;
const QUEUE_SIZE = 20;

type Row = Record<string, unknown>;

/** When the user's current day began: 4:00 in their time zone. */
export function dayStart(now: number, timeZone: string): number {
  const parts = new Intl.DateTimeFormat("en", {
    timeZone, hourCycle: "h23", year: "numeric", month: "numeric", day: "numeric",
    hour: "numeric", minute: "numeric", second: "numeric",
  }).formatToParts(now);
  const part = (type: string): number => Number(parts.find((p) => p.type === type)!.value);
  const local = Date.UTC(part("year"), part("month") - 1, part("day"), part("hour"), part("minute"), part("second"));
  const offset = local - Math.floor(now / 1000) * 1000;
  return Math.floor((now + offset - DAY_STARTS_AT) / DAY) * DAY + DAY_STARTS_AT - offset;
}

/** Decides what to review and when (FSRS with its default parameters). */
export class Reviews {
  private readonly db: DatabaseSync;
  private readonly settings: UserSettings;
  private readonly scheduler = fsrs();

  constructor(db: DatabaseSync, settings: UserSettings) {
    this.db = db;
    this.settings = settings;
  }

  home(userId: number, now = Date.now()): Home {
    const today = dayStart(now, this.settings.timeZone(userId));
    const count = (sql: string, ...values: number[]): number =>
      this.db.prepare(`SELECT count(*) AS n FROM ${sql}`).get(userId, ...values)!.n as number;
    const next = this.db
      .prepare("SELECT min(due_at) AS at FROM card WHERE user_id = ? AND state > 0")
      .get(userId)!.at as number | null;
    return {
      settings: this.settings.get(userId),
      due: count("card WHERE user_id = ? AND state > 0 AND due_at < ?", today + DAY),
      fresh: Math.min(this.newLeft(userId, today), count("card WHERE user_id = ? AND state = 0")),
      reviewedToday: count("review WHERE user_id = ? AND reviewed_at >= ?", today),
      total: count("card WHERE user_id = ?"),
      peek: this.rows(userId, now, 3).map((row) => row.term as string),
      nextDueAt: next,
    };
  }

  queue(userId: number, now = Date.now()): ReviewCard[] {
    return this.rows(userId, now, QUEUE_SIZE).map((row) => this.toCard(row, now));
  }

  /** Null when [reps] is out of date: the card was already graded. */
  grade(userId: number, cardId: number, grade: Grade, reps: number, now = Date.now()): Graded | null {
    return transaction(this.db, () => {
      const row = this.db.prepare("SELECT * FROM card WHERE id = ? AND user_id = ?").get(cardId, userId);
      if (!row || row.reps !== reps) return null;
      const before = toFsrs(row, now);
      const { card } = this.scheduler.next(before, now, grade as FsrsGrade);
      this.db
        .prepare(
          "INSERT INTO review (card_id, user_id, grade, reviewed_at, was_new, before) VALUES (?, ?, ?, ?, ?, ?)",
        )
        .run(cardId, userId, grade, now, before.state === State.New ? 1 : 0, JSON.stringify(schedule(row)));
      this.save(cardId, {
        state: card.state, due_at: card.due.getTime(), stability: card.stability, difficulty: card.difficulty,
        scheduled_days: card.scheduled_days, learning_step: card.learning_steps, reps: card.reps, lapses: card.lapses,
        reviewed_at: now,
      });
      const comesBack = card.state !== State.Review && card.due.getTime() <= now + LEARN_AHEAD;
      return { again: comesBack ? this.card(cardId, now) : null };
    });
  }

  /** Takes back the user's last answer if it was for this card, and returns the card as it was. */
  undo(userId: number, cardId: number, now = Date.now()): ReviewCard | null {
    return transaction(this.db, () => {
      const last = this.db.prepare("SELECT * FROM review WHERE user_id = ? ORDER BY id DESC LIMIT 1").get(userId);
      if (!last || last.card_id !== cardId) return null;
      this.save(cardId, JSON.parse(last.before as string));
      this.db.prepare("DELETE FROM review WHERE id = ?").run(last.id as number);
      return this.card(cardId, now);
    });
  }

  private newLeft(userId: number, today: number): number {
    const started = this.db
      .prepare("SELECT count(*) AS n FROM review WHERE user_id = ? AND was_new = 1 AND reviewed_at >= ?")
      .get(userId, today)!.n as number;
    return Math.max(0, this.settings.get(userId).newPerDay - started);
  }

  /** Cards being learned first, then today's repeats, then new words in the order they were saved. */
  private rows(userId: number, now: number, limit: number): Row[] {
    const today = dayStart(now, this.settings.timeZone(userId));
    const learning = "SELECT * FROM card WHERE user_id = ? AND state IN (1, 3) AND due_at <= ? ORDER BY due_at LIMIT ?";
    const rows: Row[] = this.db.prepare(learning).all(userId, now, limit);
    rows.push(
      ...this.db
        .prepare("SELECT * FROM card WHERE user_id = ? AND state = 2 AND due_at < ? ORDER BY due_at LIMIT ?")
        .all(userId, today + DAY, limit),
      ...this.db
        .prepare("SELECT * FROM card WHERE user_id = ? AND state = 0 ORDER BY saved_at, id LIMIT ?")
        .all(userId, Math.min(limit, this.newLeft(userId, today))),
    );
    return (rows.length > 0 ? rows : this.db.prepare(learning).all(userId, now + LEARN_AHEAD, limit)).slice(0, limit);
  }

  /** For showing: the caller has checked whose card it is. */
  card(id: number, now = Date.now()): ReviewCard {
    return this.toCard(this.db.prepare("SELECT * FROM card WHERE id = ?").get(id)!, now);
  }

  private save(cardId: number, values: Schedule): void {
    this.db
      .prepare(`UPDATE card SET ${SCHEDULE.map((column) => `${column} = ?`).join(", ")} WHERE id = ?`)
      .run(...SCHEDULE.map((column) => values[column]), cardId);
  }

  private toCard(row: Row, now: number): ReviewCard {
    const card = toFsrs(row, now);
    const preview = this.scheduler.repeat(card, now);
    const wait = (grade: Grade): number => preview[grade as FsrsGrade].card.due.getTime() - now;
    const audio = this.db
      .prepare("SELECT label, sha256 FROM card_audio WHERE card_id = ? ORDER BY position")
      .all(row.id as number);
    const text = (key: string): string | null => row[key] as string | null;
    return {
      id: row.id as number,
      reps: row.reps as number,
      isNew: row.state === State.New,
      language: row.source_lang as string,
      term: row.term as string,
      translation: row.translation as string,
      senses: JSON.parse(row.senses as string),
      forms: JSON.parse(row.forms as string),
      pronunciation: text("pronunciation"),
      transcription: text("transcription"),
      sentence: row.sentence as string,
      selection: row.selection as string,
      sentenceTranslation: text("sentence_translation"),
      mediaTitle: text("media_title"),
      mediaShow: text("media_show"),
      mediaEpisode: text("media_episode"),
      mediaPositionMs: row.media_pos_ms as number | null,
      audio: audio.map((file) => ({ label: file.label as string | null, url: `/api/app/audio/${file.sha256}` })),
      wooordhunt: hasWooordhunt(row.source_lang as string, row.target_lang as string),
      intervals: [wait(1), wait(2), wait(3), wait(4)],
    };
  }
}

/** Wooordhunt is an English-Russian dictionary. */
export const hasWooordhunt = (source: string, target: string): boolean =>
  /^en\b/i.test(source) && /^ru\b/i.test(target);

const SCHEDULE = [
  "state", "due_at", "stability", "difficulty", "scheduled_days", "learning_step", "reps", "lapses", "reviewed_at",
] as const;
type Schedule = Record<(typeof SCHEDULE)[number], number | null>;

const schedule = (row: Row): Schedule =>
  Object.fromEntries(SCHEDULE.map((column) => [column, row[column]])) as Schedule;

function toFsrs(row: Row, now: number): FsrsCard {
  const { state, due_at, stability, difficulty, scheduled_days, learning_step, reps, lapses, reviewed_at } = schedule(row);
  if (state === State.New) return createEmptyCard(now);
  return {
    ...createEmptyCard(now),
    state: state as State,
    due: new Date(due_at!),
    stability: stability!,
    difficulty: difficulty!,
    scheduled_days: scheduled_days!,
    learning_steps: learning_step!,
    reps: reps!,
    lapses: lapses!,
    last_review: new Date(reviewed_at!),
  };
}
