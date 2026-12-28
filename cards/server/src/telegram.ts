import { createHmac, timingSafeEqual } from "node:crypto";

const MAX_AGE_SEC = 24 * 60 * 60;
/** Allows for clocks that are a little apart. */
const MAX_AHEAD_SEC = 5 * 60;

const hmac = (key: string | Buffer, data: string): Buffer => createHmac("sha256", key).update(data).digest();

/** Telegram's signature over the Mini App's launch data. */
export function signInitData(fields: Record<string, string>, botToken: string): string {
  const lines = Object.entries(fields).map(([key, value]) => `${key}=${value}`).sort().join("\n");
  return hmac(hmac("WebAppData", botToken), lines).toString("hex");
}

export interface TelegramUser {
  id: number;
  language: string;
}

/** The Telegram user who opened the Mini App, or null unless Telegram signed [initData] in the last 24 hours. */
export function initDataUser(initData: string, botToken: string, now = Date.now()): TelegramUser | null {
  const { hash, ...fields } = Object.fromEntries(new URLSearchParams(initData));
  if (!hash || !/^[0-9a-f]{64}$/.test(hash)) return null;
  if (!timingSafeEqual(Buffer.from(hash, "hex"), Buffer.from(signInitData(fields, botToken), "hex"))) return null;
  const age = now / 1000 - Number(fields.auth_date);
  if (!(age <= MAX_AGE_SEC && age >= -MAX_AHEAD_SEC)) return null;
  try {
    const user = JSON.parse(fields.user ?? "") as { id: unknown; language_code?: unknown };
    if (!Number.isSafeInteger(user.id)) return null;
    return { id: user.id as number, language: typeof user.language_code === "string" ? user.language_code : "en" };
  } catch {
    return null;
  }
}
