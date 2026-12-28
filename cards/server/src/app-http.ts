import { Hono } from "hono";
import { bodyLimit } from "hono/body-limit";
import type { Added, Drawn, Filter, Grade, Languages, WooordhuntEntry } from "./api.ts";
import { type Cards, InvalidCard, parseEdit, parseTyped } from "./cards.ts";
import { type Artist, DrawingFailed } from "./pictures.ts";
import { hasWooordhunt, type Reviews } from "./reviews.ts";
import type { UserSettings } from "./settings.ts";
import { initDataUser } from "./telegram.ts";
import { sensesOf, suggest, type Wooordhunt, WooordhuntUnavailable } from "./wooordhunt.ts";

export interface AppDeps {
  /** Null: the Mini App can't be opened, since nothing can check who is asking. */
  botToken: string | null;
  allowedUserIds: Set<number>;
  cards: Cards;
  reviews: Reviews;
  settings: UserSettings;
  wooordhunt: Wooordhunt;
  /** Null: pictures are not set up. */
  artist: Artist | null;
}

const MAX_IDEA = 300;

type Env = { Variables: { userId: number; language: string } };

/** The Mini App's API: every call carries Telegram's signed launch data. */
export function createAppApi(deps: AppDeps): Hono<Env> {
  const { cards, reviews, settings } = deps;
  const api = new Hono<Env>();

  api.use(async (c, next) => {
    const initData = /^tma (.+)$/.exec(c.req.header("authorization") ?? "")?.[1];
    const user = initData && deps.botToken ? initDataUser(initData, deps.botToken) : null;
    if (!user || !deps.allowedUserIds.has(user.id)) return c.json({ error: "unauthorized" }, 401);
    c.set("userId", user.id);
    c.set("language", user.language);
    await next();
  });
  api.use(bodyLimit({ maxSize: 100_000 }));

  api.get("/home", (c) => {
    settings.visit(c.get("userId"), c.req.query("tz") ?? "", c.get("language"));
    return c.json(reviews.home(c.get("userId")));
  });

  api.put("/settings", async (c) =>
    c.json(settings.update(c.get("userId"), await c.req.json().catch(() => null))));

  api.get("/queue", (c) => {
    const first = Number(c.req.query("first") ?? NaN);
    return c.json({ cards: reviews.queue(c.get("userId"), Date.now(), filterOf(c.req.query()), Number.isSafeInteger(first) ? first : null) });
  });

  api.get("/deck", (c) => c.json(reviews.deck(c.get("userId"), Date.now(), filterOf(c.req.query()))));

  api.get("/words", (c) => {
    const offset = Number(c.req.query("offset") ?? 0);
    if (!Number.isSafeInteger(offset) || offset < 0) return c.json({ error: "bad offset" }, 400);
    return c.json(cards.list(c.get("userId"), (c.req.query("q") ?? "").slice(0, 100), offset, c.req.query("tag") || null));
  });

  api.get("/languages", (c) => {
    const used = cards.languages(c.get("userId"));
    const own = c.get("language").split("-")[0]!;
    const pairs = used.length > 0 ? used : [{ source: "en", target: own === "en" ? "ru" : own }];
    return c.json(pairs.map((pair): Languages => ({ ...pair, dictionary: hasWooordhunt(pair.source, pair.target) })));
  });

  /** Null when there is no dictionary for the languages, or it can't help now: the word can be added without. */
  const lookUp = async (source: string, target: string, term: string): Promise<WooordhuntEntry | null> => {
    if (!hasWooordhunt(source, target)) return null;
    try {
      return await deps.wooordhunt.lookup(term);
    } catch (e) {
      if (!(e instanceof WooordhuntUnavailable)) throw e;
      console.warn("wooordhunt:", e.message);
      return null;
    }
  };

  api.get("/lookup", async (c) => {
    const { term = "", source = "", target = "" } = c.req.query();
    if (!term.trim() || term.length > 100) return c.json({ error: "bad term" }, 400);
    const entry = await lookUp(source, target, term);
    return c.json(entry && suggest(entry));
  });

  api.post("/cards", async (c) => {
    const userId = c.get("userId");
    const added = (id: number, created: boolean) => c.json({ created, word: cards.listed(userId, id)! } satisfies Added);
    try {
      const typed = parseTyped(await c.req.json().catch(() => null));
      const existing = cards.find(userId, typed);
      if (existing !== null) return added(existing, false);
      const entry = await lookUp(typed.sourceLanguage, typed.targetLanguage, typed.term);
      const audio = entry ? await deps.wooordhunt.sounds(typed.term) : [];
      const { id, created } = cards.add(userId, {
        ...typed, selection: typed.term, senses: entry ? sensesOf(entry) : [], forms: [], pronunciation: entry?.us ?? entry?.uk ?? null,
        transcription: null, mediaTitle: null, mediaShow: null, mediaEpisode: null, mediaPositionMs: null, savedAt: Date.now(),
      }, audio);
      return added(id, created);
    } catch (e) {
      if (e instanceof InvalidCard) return c.json({ error: e.message }, 400);
      throw e;
    }
  });

  api.get("/tags", (c) => c.json(cards.tags(c.get("userId"))));

  api.get("/cards/:id{\\d+}", (c) => {
    const id = Number(c.req.param("id"));
    return cards.word(c.get("userId"), id) ? c.json(reviews.card(id)) : c.json({ error: "not_found" }, 404);
  });

  api.delete("/cards/:id{\\d+}", (c) =>
    cards.remove(c.get("userId"), Number(c.req.param("id"))) ? c.json({ ok: true }) : c.json({ error: "not_found" }, 404));

  api.put("/cards/:id{\\d+}/suspended", async (c) => {
    const suspended: unknown = await c.req.json().catch(() => null);
    if (typeof suspended !== "boolean") return c.json({ error: "true or false expected" }, 400);
    const found = reviews.suspend(c.get("userId"), Number(c.req.param("id")), suspended);
    return found ? c.json({ ok: true }) : c.json({ error: "not_found" }, 404);
  });

  api.delete("/reviews/today", (c) => c.json({ answers: reviews.resetToday(c.get("userId")) }));

  api.post("/cards/:id{\\d+}/relearn", (c) =>
    reviews.relearn(c.get("userId"), Number(c.req.param("id"))) ? c.json({ ok: true }) : c.json({ error: "not_found" }, 404));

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

  api.post("/cards/:id{\\d+}/drawings", async (c) => {
    const userId = c.get("userId");
    const id = Number(c.req.param("id"));
    const body = await c.req.json().catch(() => null);
    const text = (value: unknown): string | null => (typeof value === "string" ? value.trim().slice(0, MAX_IDEA) : "") || null;
    const card = cards.toDraw(userId, id);
    if (!card) return c.json({ error: "not_found" }, 404);
    if (!deps.artist) return c.json({ error: "not_set_up" }, 501);
    try {
      const drawing = await deps.artist.draw({
        ...card,
        translation: text(body?.translation) ?? card.translation, // as typed, maybe not saved yet
        idea: text(body?.idea),
        style: settings.get(userId).pictures,
      });
      const picture = cards.addDrawing(userId, id, drawing);
      return picture ? c.json({ picture } satisfies Drawn) : c.json({ error: "not_found" }, 404);
    } catch (e) {
      if (!(e instanceof DrawingFailed)) throw e;
      console.warn("drawing:", e.message);
      return e.limit ? c.json({ error: "limit" }, 503) : c.json({ error: "unavailable" }, 502);
    }
  });

  api.get("/pictures/:sha{[0-9a-f]{64}}", (c) => {
    const bytes = cards.picture(c.get("userId"), c.req.param("sha"));
    if (!bytes) return c.json({ error: "not_found" }, 404);
    return c.body(bytes, 200, { "content-type": "image/jpeg", "cache-control": "private, max-age=31536000, immutable" });
  });

  api.get("/audio/:sha{[0-9a-f]{64}}", (c) => {
    const bytes = cards.audio(c.get("userId"), c.req.param("sha"));
    if (!bytes) return c.json({ error: "not_found" }, 404);
    return c.body(bytes, 200, { "content-type": "audio/mpeg", "cache-control": "private, max-age=31536000, immutable" });
  });

  return api;
}

const filterOf = ({ source, episode, tag }: Record<string, string>): Filter | null =>
  source ? { source, episode } : tag ? { tag } : null;
