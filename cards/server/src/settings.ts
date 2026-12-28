import type { DatabaseSync } from "node:sqlite";
import { DEFAULT_REMIND_AT, MAX_NEW_PER_DAY, MODES, PICTURE_STYLES, type Settings, THEMES } from "./api.ts";
import { localClock, zoneOffset } from "./time.ts";

const DEFAULTS: Settings = { theme: "sky", mode: "auto", pictures: "flat", recall: true, typing: true, newPerDay: 10, autoplay: true, remindAt: DEFAULT_REMIND_AT };
/** A reminder held up by an outage still goes out this much later, but not at night. */
const REMIND_WITHIN_MIN = 3 * 60;

/** Keeps the known, valid values of [input]; the rest come from [base]. */
function merge(base: Settings, input: unknown): Settings {
  const o = (typeof input === "object" && input !== null ? input : {}) as Partial<Record<keyof Settings, unknown>>;
  const { newPerDay, remindAt } = o;
  const validTime = remindAt === null || (Number.isInteger(remindAt) && (remindAt as number) >= 0 && (remindAt as number) < 24 * 60);
  const validCount = Number.isInteger(newPerDay) && (newPerDay as number) >= 0 && (newPerDay as number) <= MAX_NEW_PER_DAY;
  return {
    theme: THEMES.find((theme) => theme === o.theme) ?? base.theme,
    mode: MODES.find((mode) => mode === o.mode) ?? base.mode,
    pictures: PICTURE_STYLES.find((style) => style === o.pictures) ?? base.pictures,
    recall: typeof o.recall === "boolean" ? o.recall : base.recall,
    typing: typeof o.typing === "boolean" ? o.typing : base.typing,
    newPerDay: validCount ? (newPerDay as number) : base.newPerDay,
    autoplay: typeof o.autoplay === "boolean" ? o.autoplay : base.autoplay,
    remindAt: validTime ? (remindAt as number | null) : base.remindAt,
  };
}

const isTimeZone = (zone: string): boolean => {
  try {
    zoneOffset(0, zone);
    return zone.length <= 64;
  } catch {
    return false;
  }
};

export class UserSettings {
  private readonly db: DatabaseSync;

  constructor(db: DatabaseSync) {
    this.db = db;
  }

  get(userId: number): Settings {
    const row = this.db.prepare("SELECT settings FROM user_settings WHERE user_id = ?").get(userId);
    return merge(DEFAULTS, row ? JSON.parse(row.settings as string) : null);
  }

  update(userId: number, changes: unknown, now = Date.now()): Settings {
    const before = this.get(userId);
    const settings = merge(before, changes);
    this.db
      .prepare(
        `INSERT INTO user_settings (user_id, settings) VALUES (?, ?)
         ON CONFLICT (user_id) DO UPDATE SET settings = excluded.settings`,
      )
      .run(userId, JSON.stringify(settings));
    if (settings.remindAt !== before.remindAt) this.startReminders(userId, now);
    return settings;
  }

  timeZone(userId: number): string {
    const row = this.db.prepare("SELECT time_zone FROM user_settings WHERE user_id = ?").get(userId);
    return (row?.time_zone as string | undefined) ?? "UTC";
  }

  /**
   * The Mini App was opened: remembers the phone's time zone, which decides when a day starts, and the language
   * for reminders. An unknown zone is ignored.
   */
  visit(userId: number, zone: string, language: string, now = Date.now()): void {
    const known = this.db.prepare("SELECT 1 FROM user_settings WHERE user_id = ?").get(userId) !== undefined;
    this.db
      .prepare(
        `INSERT INTO user_settings (user_id, settings, time_zone, language) VALUES (?, '{}', ?, ?)
         ON CONFLICT (user_id) DO UPDATE SET time_zone = excluded.time_zone, language = excluded.language`,
      )
      .run(userId, isTimeZone(zone) ? zone : this.timeZone(userId), language);
    if (!known) this.startReminders(userId, now);
  }

  /** Users whose reminder time has come today and who haven't been reminded yet. */
  toRemind(now: number): { userId: number; language: string }[] {
    return this.db.prepare("SELECT * FROM user_settings").all().flatMap((row) => {
      const userId = row.user_id as number;
      const { remindAt } = this.get(userId);
      const { date, minutes } = localClock(now, row.time_zone as string);
      const late = remindAt === null ? -1 : minutes - remindAt;
      const due = late >= 0 && late < REMIND_WITHIN_MIN && row.reminded_on !== date;
      return due ? [{ userId, language: row.language as string }] : [];
    });
  }

  markReminded(userId: number, now: number): void {
    this.setRemindedOn(userId, localClock(now, this.timeZone(userId)).date);
  }

  /** A time that has already passed today counts from tomorrow; a later one still works today. */
  private startReminders(userId: number, now: number): void {
    const { remindAt } = this.get(userId);
    const { date, minutes } = localClock(now, this.timeZone(userId));
    this.setRemindedOn(userId, remindAt !== null && minutes > remindAt ? date : null);
  }

  private setRemindedOn(userId: number, date: string | null): void {
    this.db.prepare("UPDATE user_settings SET reminded_on = ? WHERE user_id = ?").run(date, userId);
  }
}
