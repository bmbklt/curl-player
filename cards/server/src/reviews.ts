import type { DatabaseSync } from "node:sqlite";
import { type Card as FsrsCard, createEmptyCard, fsrs, type Grade as FsrsGrade, State } from "ts-fsrs";
import type { DeckCard, Filter, Grade, Graded, Home, ReviewCard, Task } from "./api.ts";
import { transaction } from "./db.ts";
import type { UserSettings } from "./settings.ts";
import { DAY, dayNumber, dayStart, MINUTE, zoneOffset } from "./time.ts";

/** A card being learned may come back this much early when nothing else is left. */
const LEARN_AHEAD = 20 * MINUTE;
const QUEUE_SIZE = 20;
const DECK_SIZE = 30;

type Row = Record<string, unknown>;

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
      .prepare("SELECT min(due_at) AS at FROM card WHERE user_id = ? AND state > 0 AND suspended = 0")
      .get(userId)!.at as number | null;
    const newLeft = this.newLeft(userId, today);
    return {
      settings: this.settings.get(userId),
      due: count("card WHERE user_id = ? AND state > 0 AND suspended = 0 AND due_at < ?", today + DAY),
      fresh: Math.min(newLeft, count("card WHERE user_id = ? AND state = 0 AND suspended = 0")),
      newLeft,
      reviewedToday: count("review WHERE user_id = ? AND reviewed_at >= ?", today),
      streak: this.streak(userId, now),
      total: count("card WHERE user_id = ?"),
      groups: this.db
        .prepare(
          `SELECT ${SOURCE} AS source, media_episode AS episode, sum(state > 0) AS due, sum(state = 0) AS fresh
           FROM card WHERE user_id = ? AND suspended = 0 AND (state = 0 OR due_at < ?)
           GROUP BY 1, 2 ORDER BY 1, 2`,
        )
        .all(userId, today + DAY) as unknown as Home["groups"],
      tags: this.db
        .prepare(
          `SELECT min(tag) AS tag, sum(state > 0) AS due, sum(state = 0) AS fresh FROM card JOIN card_tag ON card_id = card.id
           WHERE user_id = ? AND suspended = 0 AND (state = 0 OR due_at < ?) GROUP BY tag_key ORDER BY tag_key`,
        )
        .all(userId, today + DAY) as unknown as Home["tags"],
      deck: this.deck(userId, now),
      nextDueAt: next,
    };
  }

  /** [first]: a card the user picked; it comes before the others even if its day hasn't come yet. */
  queue(userId: number, now = Date.now(), filter: Filter | null = null, first: number | null = null): ReviewCard[] {
    const rows = this.rows(userId, now, QUEUE_SIZE, filter);
    const picked = first === null ? undefined : this.db.prepare("SELECT * FROM card WHERE id = ? AND user_id = ? AND suspended = 0").get(first, userId);
    return (picked ? [picked, ...rows.filter((row) => row.id !== first)] : rows).map((row) => this.toCard(row));
  }

  /** Words to leaf through: today's in the order they will be asked, then the others by when they come up. */
  deck(userId: number, now = Date.now(), filter: Filter | null = null): DeckCard[] {
    const today = this.rows(userId, now, DECK_SIZE, filter);
    const { from, only } = narrow(filter);
    const all = this.db
      .prepare(`SELECT * FROM card WHERE user_id = ? AND suspended = 0 ${only} ORDER BY state = 0, due_at, saved_at, id LIMIT ?`)
      .all(userId, ...from, DECK_SIZE * 2); // enough to fill up after today's are left out
    const ids = new Set(today.map((row) => row.id));
    return [...today, ...all.filter((row) => !ids.has(row.id))].slice(0, DECK_SIZE).map((row) => {
      const word = this.task(row) === "recognize";
      return {
        id: row.id as number,
        text: (word ? row.term : row.translation) as string,
        language: (word ? row.source_lang : row.target_lang) as string,
      };
    });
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
      return { again: comesBack ? this.card(cardId) : null };
    });
  }

  /** Takes back the user's last answer if it was for this card, and returns the card as it was. */
  undo(userId: number, cardId: number): ReviewCard | null {
    return transaction(this.db, () => {
      const last = this.db.prepare("SELECT * FROM review WHERE user_id = ? ORDER BY id DESC LIMIT 1").get(userId);
      if (!last || last.card_id !== cardId) return null;
      this.save(cardId, JSON.parse(last.before as string));
      this.db.prepare("DELETE FROM review WHERE id = ?").run(last.id as number);
      return this.card(cardId);
    });
  }

  /** Takes back all of today's answers: every card returns to how it was before its first one. Returns how many there were. */
  resetToday(userId: number, now = Date.now()): number {
    return transaction(this.db, () => {
      const today = dayStart(now, this.settings.timeZone(userId));
      const answers = this.db
        .prepare("SELECT card_id, before FROM review WHERE user_id = ? AND reviewed_at >= ? ORDER BY id DESC")
        .all(userId, today);
      // Newest first, so the state before the first answer is written last. Deleted cards have no card_id.
      for (const { card_id, before } of answers) if (card_id !== null) this.save(card_id as number, JSON.parse(before as string));
      this.db.prepare("DELETE FROM review WHERE user_id = ? AND reviewed_at >= ?").run(userId, today);
      return answers.length;
    });
  }

  /** Pauses a card, or brings it back. */
  suspend(userId: number, cardId: number, suspended: boolean, now = Date.now()): boolean {
    // What came due during the pause is due now, not overdue: a pause is not a missed day.
    return this.db
      .prepare(
        `UPDATE card SET suspended = ?1, due_at = CASE WHEN suspended = 1 AND ?1 = 0 THEN max(due_at, ?2) ELSE due_at END
         WHERE id = ?3 AND user_id = ?4`,
      )
      .run(suspended ? 1 : 0, now, cardId, userId).changes > 0;
  }

  /**
   * Brings a word back into active review: it is due now and is learned again in short steps, as if just forgotten.
   * Not an answer, so it counts neither for the streak nor for the day.
   */
  relearn(userId: number, cardId: number, now = Date.now()): boolean {
    return transaction(this.db, () => {
      const row = this.db.prepare("SELECT * FROM card WHERE id = ? AND user_id = ?").get(cardId, userId);
      if (!row) return false;
      this.db.prepare("UPDATE card SET suspended = 0 WHERE id = ?").run(cardId);
      if (row.state === State.New) return true; // it is waiting among the new words
      const kept = schedule(row);
      if (row.state !== State.Review) this.save(cardId, { ...kept, due_at: now, learning_step: 0 });
      else {
        const { card } = this.scheduler.next(toFsrs(row, now), now, 1 as FsrsGrade);
        this.save(cardId, {
          ...kept, state: card.state, due_at: now, stability: card.stability, difficulty: card.difficulty,
          scheduled_days: card.scheduled_days, learning_step: card.learning_steps, reps: card.reps, reviewed_at: now,
        });
      }
      return true;
    });
  }

  /**
   * Counts back from today the days with reviews. A day without any ends the streak only if a card was waiting:
   * it had come due by then and was answered on a later day, or is still waiting.
   */
  private streak(userId: number, now: number): number {
    const offset = zoneOffset(now, this.settings.timeZone(userId));
    const today = dayNumber(now, offset);
    const reviewed = new Set<number>();
    const missed = new Set<number>();
    const waited = (dueAt: number | null, until: number): void => {
      if (dueAt !== null) for (let day = dayNumber(dueAt, offset); day < until; day++) missed.add(day);
    };
    let first = today;
    const answers = this.db
      .prepare("SELECT reviewed_at, json_extract(before, '$.due_at') AS due_at FROM review WHERE user_id = ?")
      .all(userId);
    for (const answer of answers) {
      const day = dayNumber(answer.reviewed_at as number, offset);
      reviewed.add(day);
      first = Math.min(first, day);
      waited(answer.due_at as number | null, day);
    }
    const waiting = this.db
      .prepare("SELECT due_at FROM card WHERE user_id = ? AND state > 0 AND suspended = 0 AND due_at < ?")
      .all(userId, now);
    for (const card of waiting) waited(card.due_at as number, today);

    let streak = 0;
    for (let day = today; day >= first; day--) {
      if (reviewed.has(day)) streak++;
      else if (missed.has(day)) break;
    }
    return streak;
  }

  private newLeft(userId: number, today: number): number {
    const started = this.db
      .prepare("SELECT count(*) AS n FROM review WHERE user_id = ? AND was_new = 1 AND reviewed_at >= ?")
      .get(userId, today)!.n as number;
    return Math.max(0, this.settings.get(userId).newPerDay - started);
  }

  /** Cards being learned first, then today's repeats, then new words in the order they were saved. */
  private rows(userId: number, now: number, limit: number, filter: Filter | null = null): Row[] {
    const today = dayStart(now, this.settings.timeZone(userId));
    const { from, only } = narrow(filter);
    const cards = (condition: string, order: string, ...values: number[]): Row[] =>
      this.db
        .prepare(`SELECT * FROM card WHERE user_id = ? AND suspended = 0 ${only} AND ${condition} ORDER BY ${order} LIMIT ?`)
        .all(userId, ...from, ...values);
    const learning = (until: number): Row[] => cards("state IN (1, 3) AND due_at <= ?", "due_at", until, limit);
    const rows = [
      ...learning(now),
      ...cards("state = 2 AND due_at < ?", "due_at", today + DAY, limit),
      ...cards("state = 0", "saved_at, id", Math.min(limit, this.newLeft(userId, today))),
    ];
    return (rows.length > 0 ? rows : learning(now + LEARN_AHEAD)).slice(0, limit);
  }

  /** For showing: the caller has checked whose card it is. */
  card(id: number): ReviewCard {
    return this.toCard(this.db.prepare("SELECT * FROM card WHERE id = ?").get(id)!);
  }

  private save(cardId: number, values: Schedule): void {
    this.db
      .prepare(`UPDATE card SET ${SCHEDULE.map((column) => `${column} = ?`).join(", ")} WHERE id = ?`)
      .run(...SCHEDULE.map((column) => values[column]), cardId);
  }

  /**
   * A new or just forgotten word is shown first. After that the tasks take turns, so one schedule covers them all.
   * It only depends on the card, so taking back an answer brings back the same task.
   */
  private task(row: Row): Task {
    if (row.state !== State.Review && row.learning_step === 0) return "recognize";
    const { recall, typing } = this.settings.get(row.user_id as number);
    const tasks: Task[] = ["recognize", ...(recall ? ["recall" as const] : []), ...(typing ? ["type" as const] : [])];
    return tasks[(row.reps as number) % tasks.length]!;
  }

  private toCard(row: Row): ReviewCard {
    const audio = this.db
      .prepare("SELECT label, sha256 FROM card_audio WHERE card_id = ? ORDER BY position")
      .all(row.id as number);
    const text = (key: string): string | null => row[key] as string | null;
    return {
      id: row.id as number,
      task: this.task(row),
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
      picture: row.picture as string | null,
      tags: this.db.prepare("SELECT tag FROM card_tag WHERE card_id = ? ORDER BY tag_key").all(row.id as number).map(({ tag }) => tag as string),
      wooordhunt: hasWooordhunt(row.source_lang as string, row.target_lang as string),
    };
  }
}

/** Wooordhunt is an English-Russian dictionary. */
export const hasWooordhunt = (source: string, target: string): boolean =>
  /^en\b/i.test(source) && /^ru\b/i.test(target);

/** The show or film a word is from. */
export const SOURCE = "coalesce(media_show, media_title)";

/** The card has the tag given in small letters. */
export const HAS_TAG = "EXISTS (SELECT 1 FROM card_tag WHERE card_id = card.id AND tag_key = ?)";

/** SQL conditions for [filter] and their values. */
function narrow(filter: Filter | null): { only: string; from: string[] } {
  const conditions = ([[filter?.source, `${SOURCE} = ?`], [filter?.episode, "media_episode = ?"], [filter?.tag?.toLowerCase(), HAS_TAG]] as const)
    .flatMap(([value, sql]) => (value ? [{ value, sql }] : []));
  return { only: conditions.map(({ sql }) => `AND ${sql}`).join(" "), from: conditions.map(({ value }) => value) };
}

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
