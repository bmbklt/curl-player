import { Hono } from "hono";
import { bodyLimit } from "hono/body-limit";
import type { Grade } from "./api.ts";
import { type Cards, InvalidCard, parseEdit } from "./cards.ts";
import { hasWooordhunt, type Reviews } from "./reviews.ts";
import type { UserSettings } from "./settings.ts";
import { initDataUser } from "./telegram.ts";
import { type Wooordhunt, WooordhuntUnavailable } from "./wooordhunt.ts";

export interface AppDeps {
  /** Null: the Mini App can't be opened, since nothing can check who is asking. */
  botToken: string | null;
  allowedUserIds: Set<number>;
  cards: Cards;
  reviews: Reviews;
  settings: UserSettings;
  wooordhunt: Wooordhunt;
}

type Env = { Variables: { userId: number } };

/** The Mini App's API: every call carries Telegram's signed launch data. */
export function createAppApi(deps: AppDeps): Hono<Env> {
  const { cards, reviews, settings } = deps;
  const api = new Hono<Env>();

  api.use(async (c, next) => {
    const initData = /^tma (.+)$/.exec(c.req.header("authorization") ?? "")?.[1];
    const userId = initData && deps.botToken ? initDataUser(initData, deps.botToken) : null;
    if (userId === null || !deps.allowedUserIds.has(userId)) return c.json({ error: "unauthorized" }, 401);
    c.set("userId", userId);
    await next();
  });
  api.use(bodyLimit({ maxSize: 100_000 }));

  api.get("/home", (c) => {
    const zone = c.req.query("tz");
    if (zone) settings.setTimeZone(c.get("userId"), zone);
    return c.json(reviews.home(c.get("userId")));
  });

  api.put("/settings", async (c) =>
    c.json(settings.update(c.get("userId"), await c.req.json().catch(() => null))));

  api.get("/queue", (c) => c.json({ cards: reviews.queue(c.get("userId")) }));

  api.post("/cards/:id{\\d+}/grade", async (c) => {
    const body = await c.req.json().catch(() => null);
    if (![1, 2, 3, 4].includes(body?.grade) || !Number.isInteger(body?.reps)) return c.json({ error: "bad grade" }, 400);
    const graded = reviews.grade(c.get("userId"), Number(c.req.param("id")), body.grade as Grade, body.reps);
    return graded ? c.json(graded) : c.json({ error: "outdated" }, 409);
  });

  api.post("/cards/:id{\\d+}/undo", (c) => {
    const card = reviews.undo(c.get("userId"), Number(c.req.param("id")));
    return card ? c.json(card) : c.json({ error: "outdated" }, 409);
  });

  api.put("/cards/:id{\\d+}", async (c) => {
    const id = Number(c.req.param("id"));
    try {
      const edit = parseEdit(await c.req.json().catch(() => null));
      return cards.edit(c.get("userId"), id, edit) ? c.json(reviews.card(id)) : c.json({ error: "not_found" }, 404);
    } catch (e) {
      if (e instanceof InvalidCard) return c.json({ error: e.message }, 400);
      throw e;
    }
  });

  api.get("/cards/:id{\\d+}/wooordhunt", async (c) => {
    const card = cards.word(c.get("userId"), Number(c.req.param("id")));
    if (!card || !hasWooordhunt(card.sourceLanguage, card.targetLanguage)) return c.json({ error: "not_found" }, 404);
    try {
      const entry = await deps.wooordhunt.lookup(card.term);
      return entry ? c.json(entry) : c.json({ error: "not_found" }, 404);
    } catch (e) {
      if (!(e instanceof WooordhuntUnavailable)) throw e;
      console.warn("wooordhunt:", e.message);
      return c.json({ error: "unavailable" }, 502);
    }
  });

  api.get("/audio/:sha{[0-9a-f]{64}}", (c) => {
    const bytes = cards.audio(c.get("userId"), c.req.param("sha"));
    if (!bytes) return c.json({ error: "not_found" }, 404);
    return c.body(bytes, 200, { "content-type": "audio/mpeg", "cache-control": "private, max-age=31536000, immutable" });
  });

  return api;
}
