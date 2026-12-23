import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { serve } from "@hono/node-server";
import { createBot, runBot } from "./bot.ts";
import { Cards } from "./cards.ts";
import { readConfig } from "./config.ts";
import { openDatabase } from "./db.ts";
import { Devices, Pairings } from "./devices.ts";
import { createHttp } from "./http.ts";

const config = readConfig(process.env);
mkdirSync(config.dataDir, { recursive: true });
const db = openDatabase(join(config.dataDir, "cards.db"));
const devices = new Devices(db);
const pairings = new Pairings(devices);
const cards = new Cards(db, join(config.dataDir, "media"));
const { allowedUserIds } = config;

const bot = config.botToken ? createBot(config.botToken, { devices, pairings, cards, allowedUserIds }) : null;
if (!bot) console.warn("BOT_TOKEN is empty: running without the bot");
if (allowedUserIds.size === 0) console.warn("ALLOWED_USER_IDS is empty: nobody can use the bot");

const http = createHttp({
  devices,
  pairings,
  cards,
  allowedUserIds,
  botName: () => (bot?.isInited() ? (bot.botInfo.username ?? null) : null),
});

const server = serve({ fetch: http.fetch, port: config.port }, ({ port }) => console.log(`listening on :${port}`));
if (bot) void runBot(bot);

for (const signal of ["SIGINT", "SIGTERM"] as const) {
  process.once(signal, () => {
    console.log("stopping");
    // Telegram's long poll may take a while to end: don't let it hold up the shutdown.
    setTimeout(() => process.exit(0), 3_000).unref();
    void Promise.allSettled([bot?.isRunning() ? bot.stop() : undefined]);
    server.close(() => {
      db.close();
      process.exit(0);
    });
  });
}
