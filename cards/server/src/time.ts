export const MINUTE = 60_000;
export const HOUR = 60 * MINUTE;
export const DAY = 24 * HOUR;
/** Reviews after midnight still belong to the evening before. */
const DAY_STARTS_AT = 4 * HOUR;

const formats = new Map<string, Intl.DateTimeFormat>();

/** How far the zone's clock is ahead of UTC at [at]. Throws for an unknown zone. */
export function zoneOffset(at: number, timeZone: string): number {
  let format = formats.get(timeZone);
  if (!format) {
    format = new Intl.DateTimeFormat("en", {
      timeZone, hourCycle: "h23", year: "numeric", month: "numeric", day: "numeric",
      hour: "numeric", minute: "numeric", second: "numeric",
    });
    formats.set(timeZone, format);
  }
  const parts = format.formatToParts(at);
  const part = (type: string): number => Number(parts.find((p) => p.type === type)!.value);
  const local = Date.UTC(part("year"), part("month") - 1, part("day"), part("hour"), part("minute"), part("second"));
  return local - Math.floor(at / 1000) * 1000;
}

/** Number of the learning day that [at] falls in, for a clock [offset] ahead of UTC. */
export const dayNumber = (at: number, offset: number): number => Math.floor((at + offset - DAY_STARTS_AT) / DAY);

/** When the user's current day began: 4:00 in their time zone. */
export function dayStart(now: number, timeZone: string): number {
  const offset = zoneOffset(now, timeZone);
  return dayNumber(now, offset) * DAY + DAY_STARTS_AT - offset;
}

/** The calendar date and the minutes since midnight on the user's clock. */
export function localClock(now: number, timeZone: string): { date: string; minutes: number } {
  const local = new Date(now + zoneOffset(now, timeZone));
  return { date: local.toISOString().slice(0, 10), minutes: local.getUTCHours() * 60 + local.getUTCMinutes() };
}
