import type { DatabaseSync } from "node:sqlite";
import { MAX_NEW_PER_DAY, MODES, type Settings, THEMES } from "./api.ts";

const DEFAULTS: Settings = { theme: "sky", mode: "auto", newPerDay: 10, autoplay: true };

/** Keeps the known, valid values of [input]; the rest come from [base]. */
function merge(base: Settings, input: unknown): Settings {
  const o = (typeof input === "object" && input !== null ? input : {}) as Partial<Record<keyof Settings, unknown>>;
  const { newPerDay } = o;
  const validCount = Number.isInteger(newPerDay) && (newPerDay as number) >= 0 && (newPerDay as number) <= MAX_NEW_PER_DAY;
  return {
    theme: THEMES.find((theme) => theme === o.theme) ?? base.theme,
    mode: MODES.find((mode) => mode === o.mode) ?? base.mode,
    newPerDay: validCount ? (newPerDay as number) : base.newPerDay,
    autoplay: typeof o.autoplay === "boolean" ? o.autoplay : base.autoplay,
  };
}

const isTimeZone = (zone: string): boolean => {
  try {
    return zone.length <= 64 && Boolean(new Intl.DateTimeFormat("en", { timeZone: zone }));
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

  update(userId: number, changes: unknown): Settings {
    const settings = merge(this.get(userId), changes);
    this.db
      .prepare(
        `INSERT INTO user_settings (user_id, settings) VALUES (?, ?)
         ON CONFLICT (user_id) DO UPDATE SET settings = excluded.settings`,
      )
      .run(userId, JSON.stringify(settings));
    return settings;
  }

  timeZone(userId: number): string {
    const row = this.db.prepare("SELECT time_zone FROM user_settings WHERE user_id = ?").get(userId);
    return (row?.time_zone as string | undefined) ?? "UTC";
  }

  /** The phone's time zone, which decides when a day starts. Anything unknown is ignored. */
  setTimeZone(userId: number, zone: string): void {
    if (!isTimeZone(zone) || zone === this.timeZone(userId)) return;
    this.db
      .prepare(
        `INSERT INTO user_settings (user_id, settings, time_zone) VALUES (?, '{}', ?)
         ON CONFLICT (user_id) DO UPDATE SET time_zone = excluded.time_zone`,
      )
      .run(userId, zone);
  }
}
