import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { serve } from "@hono/node-server";
import { backUp } from "./backups.ts";
import { createBot, reminderSender, runBot } from "./bot.ts";
import { Cards } from "./cards.ts";
import { readConfig } from "./config.ts";
import { openDatabase } from "./db.ts";
import { Devices, Pairings } from "./devices.ts";
import { createHttp } from "./http.ts";
import { Artist } from "./pictures.ts";
import { Reminders } from "./reminders.ts";
import { Reviews } from "./reviews.ts";
import { UserSettings } from "./settings.ts";
import { Wooordhunt } from "./wooordhunt.ts";

const config = readConfig(process.env);
mkdirSync(config.dataDir, { recursive: true });
const db = openDatabase(join(config.dataDir, "cards.db"));
const devices = new Devices(db);
const pairings = new Pairings(devices);
const cards = new Cards(db, join(config.dataDir, "media"));
const settings = new UserSettings(db);
const reviews = new Reviews(db, settings);
const { allowedUserIds, appUrl, botToken } = config;

const bot = botToken ? createBot(botToken, { devices, pairings, cards, reviews, allowedUserIds, appUrl }) : null;
if (!bot) console.warn("BOT_TOKEN is empty: running without the bot");
if (!config.cloudflare) console.warn("CLOUDFLARE_ACCOUNT_ID or CLOUDFLARE_API_TOKEN is empty: no pictures");
if (allowedUserIds.size === 0) console.warn("ALLOWED_USER_IDS is empty: nobody can use the bot");

const http = createHttp({
  devices,
  pairings,
  cards,
  reviews,
  settings,
  wooordhunt: new Wooordhunt(db),
  artist: config.cloudflare && new Artist(config.cloudflare),
  botToken,
  allowedUserIds,
  appDir: config.appDir,
  botName: () => (bot?.isInited() ? (bot.botInfo.username ?? null) : null),
});

const server = serve({ fetch: http.fetch, port: config.port }, ({ port }) => console.log(`listening on :${port}`));
if (bot) void runBot(bot, { appUrl, allowedUserIds });

const reminders = bot ? new Reminders(settings, reviews, allowedUserIds, reminderSender(bot, appUrl)) : null;
const everyMinute = (): void => {
  try {
    backUp(db, join(config.dataDir, "backups"));
  } catch (e) {
    console.error("backup failed:", e);
  }
  reminders?.check().catch((e: unknown) => console.error("reminders failed:", e));
};
everyMinute();
const timer = setInterval(everyMinute, 60_000);

for (const signal of ["SIGINT", "SIGTERM"] as const) {
  process.once(signal, () => {
    console.log("stopping");
    clearInterval(timer);
    // Telegram's long poll may take a while to end: don't let it hold up the shutdown.
    setTimeout(() => process.exit(0), 3_000).unref();
    void Promise.allSettled([bot?.isRunning() ? bot.stop() : undefined]);
    server.close(() => {
      db.close();
      process.exit(0);
    });
  });
}
