import { Hono } from "hono";
import { bodyLimit } from "hono/body-limit";
import { type AppDeps, createAppApi } from "./app-http.ts";
import { InvalidCard, isMp3, type NewAudio, parseCard } from "./cards.ts";
import { type Device, type Devices, Pairings } from "./devices.ts";
import { serveApp } from "./static.ts";

export interface HttpDeps extends AppDeps {
  devices: Devices;
  pairings: Pairings;
  /** The built Mini App. */
  appDir: string;
  /** The bot's @name once it is connected, null before. */
  botName: () => string | null;
}

const MAX_AUDIO_FILES = 4;
const MAX_AUDIO_BYTES = 1_000_000;
const MAX_CARD_BODY = 4_500_000;
const MAX_DEVICE_NAME = 60;

type Env = { Variables: { device: Device } };

export function createHttp(deps: HttpDeps): Hono<Env> {
  const app = new Hono<Env>();

  app.get("/healthz", (c) => c.json({ ok: true }));

  // ---- Pairing: no login yet, so nothing here says more than the caller already knows.

  app.post("/api/player/pair", bodyLimit({ maxSize: 2_000 }), async (c) => {
    const botName = deps.botName();
    if (!botName) return c.json({ error: "bot_offline" }, 503);
    const body = await c.req.json().catch(() => null);
    const name = String(body?.device ?? "").replace(/\s+/g, " ").trim().slice(0, MAX_DEVICE_NAME) || "Curl Player";
    const pairing = deps.pairings.start(name);
    if (!pairing) return c.json({ error: "busy" }, 429);
    return c.json({ ...pairing, bot: botName, expiresInSec: Pairings.TTL_MS / 1000 });
  });

  app.post("/api/player/pair/status", bodyLimit({ maxSize: 2_000 }), async (c) => {
    const body = await c.req.json().catch(() => null);
    return c.json(deps.pairings.collect(String(body?.secret ?? "")));
  });

  // ---- Everything below needs a paired device whose owner is still allowed.

  app.use("/api/player/*", async (c, next) => {
    const token = /^Bearer (\S+)$/.exec(c.req.header("authorization") ?? "")?.[1];
    const device = token ? deps.devices.byToken(token) : null;
    if (!device || !deps.allowedUserIds.has(device.userId)) return c.json({ error: "unauthorized" }, 401);
    c.set("device", device);
    await next();
  });

  app.get("/api/player/me", (c) => {
    const { name, userId } = c.get("device");
    return c.json({ device: name, bot: deps.botName(), cards: deps.cards.count(userId) });
  });

  app.delete("/api/player/me", (c) => {
    const { id, userId } = c.get("device");
    deps.devices.remove(userId, id);
    return c.json({ ok: true });
  });

  /** Multipart: "card" (JSON) and up to four "audio" MP3s; a file's name is its label ("US.mp3"). */
  app.post("/api/player/cards", bodyLimit({ maxSize: MAX_CARD_BODY }), async (c) => {
    const { userId } = c.get("device");
    const form = await c.req.formData().catch(() => null);
    if (!form) return c.json({ error: "expected multipart form data" }, 400);
    try {
      const card = parseCard(parseJson(form.get("card")));
      const audio = await readAudio(form.getAll("audio"));
      const { id, created } = deps.cards.add(userId, card, audio);
      return c.json({ id, created }, created ? 201 : 200);
    } catch (e) {
      if (e instanceof InvalidCard) return c.json({ error: e.message }, 400);
      throw e;
    }
  });

  app.route("/api/app", createAppApi(deps));
  app.route("/", serveApp(deps.appDir));
  app.notFound((c) => c.json({ error: "not_found" }, 404));
  app.onError((e, c) => {
    if ("getResponse" in e) return e.getResponse();
    console.error(`${c.req.method} ${c.req.path} failed:`, e);
    return c.json({ error: "server_error" }, 500);
  });
  return app;
}

function parseJson(value: unknown): unknown {
  if (typeof value !== "string") throw new InvalidCard("card is missing");
  try {
    return JSON.parse(value);
  } catch {
    throw new InvalidCard("card is not valid JSON");
  }
}

async function readAudio(entries: unknown[]): Promise<NewAudio[]> {
  if (entries.length > MAX_AUDIO_FILES) throw new InvalidCard("too many audio files");
  const audio: NewAudio[] = [];
  for (const file of entries) {
    if (!(file instanceof File) || file.size > MAX_AUDIO_BYTES) throw new InvalidCard("audio must be a file up to 1 MB");
    const bytes = new Uint8Array(await file.arrayBuffer());
    if (!isMp3(bytes)) throw new InvalidCard("audio must be MP3");
    audio.push({ label: /^([A-Z]{2})\.mp3$/.exec(file.name)?.[1] ?? null, bytes });
  }
  return audio;
}
