import type { Home } from "./api.ts";
import type { Reviews } from "./reviews.ts";
import type { UserSettings } from "./settings.ts";

/** Sends one message; false when this user can't be written to, so trying again is pointless. */
export type SendReminder = (userId: number, language: string, home: Home) => Promise<boolean>;

/** Once a day, at the time each user chose, says what there is to review. Says nothing on a day without words. */
export class Reminders {
  private readonly settings: UserSettings;
  private readonly reviews: Reviews;
  private readonly allowedUserIds: Set<number>;
  private readonly send: SendReminder;
  private busy = false;

  constructor(settings: UserSettings, reviews: Reviews, allowedUserIds: Set<number>, send: SendReminder) {
    this.settings = settings;
    this.reviews = reviews;
    this.allowedUserIds = allowedUserIds;
    this.send = send;
  }

  /** Called every minute. A message that didn't go through is tried again on the next call. */
  async check(now = Date.now()): Promise<void> {
    if (this.busy) return;
    this.busy = true;
    try {
      for (const { userId, language } of this.settings.toRemind(now)) {
        if (!this.allowedUserIds.has(userId)) continue;
        const home = this.reviews.home(userId, now);
        try {
          if (home.due + home.fresh > 0) await this.send(userId, language, home);
          this.settings.markReminded(userId, now);
        } catch {
          // No connection to Telegram: stays unmarked for the next minute.
        }
      }
    } finally {
      this.busy = false;
    }
  }
}

/** "Друзья S01E01" for today's words, without repeats. */
export const sources = (home: Home): string[] =>
  home.groups
    .filter((group) => group.source && (group.due > 0 || home.newLeft > 0))
    .map((group) => [group.source, group.episode].filter(Boolean).join(" "));
