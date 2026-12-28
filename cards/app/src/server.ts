import type { Added, CardEdit, DeckCard, Drawn, Filter, Grade, Graded, Home, Languages, Queue, ReviewCard, Settings, Suggestion, TypedWord, WooordhuntEntry, Words } from "../../server/src/api.ts";
import { initData } from "./telegram.ts";

/** [status] 0: no connection. */
export class ServerError extends Error {
  readonly status: number;
  constructor(status: number) {
    super(`server: ${status}`);
    this.status = status;
  }
}

async function request(path: string, method = "GET", body?: unknown, timeout = 15_000): Promise<Response> {
  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers: { authorization: `tma ${initData}`, ...(body === undefined ? {} : { "content-type": "application/json" }) },
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(timeout),
    });
  } catch {
    throw new ServerError(0);
  }
  if (!response.ok) throw new ServerError(response.status);
  return response;
}

const json = async <T>(path: string, method?: string, body?: unknown, timeout?: number): Promise<T> =>
  (await request(`/api/app${path}`, method, body, timeout)).json() as Promise<T>;

export const server = {
  home: () => json<Home>(`/home?tz=${encodeURIComponent(Intl.DateTimeFormat().resolvedOptions().timeZone)}`),
  settings: (changes: Partial<Settings>) => json<Settings>("/settings", "PUT", changes),
  /** [first]: the card to begin with. */
  queue: async (filter: Filter | null, first: number | null = null) =>
    (await json<Queue>(`/queue?${new URLSearchParams({ ...filter, ...(first === null ? {} : { first: String(first) }) })}`)).cards,
  deck: (filter: Filter) => json<DeckCard[]>(`/deck?${new URLSearchParams({ ...filter })}`),
  words: (q: string, tag: string | null, offset: number) =>
    json<Words>(`/words?${new URLSearchParams({ q, tag: tag ?? "", offset: String(offset) })}`),
  languages: () => json<Languages[]>("/languages"),
  lookUp: (term: string, { source, target }: Languages) =>
    json<Suggestion | null>(`/lookup?${new URLSearchParams({ term, source, target })}`),
  /** Also waits for the dictionary's recordings. */
  add: (word: TypedWord) => json<Added>("/cards", "POST", word, 30_000),
  tags: () => json<string[]>("/tags"),
  card: (cardId: number) => json<ReviewCard>(`/cards/${cardId}`),
  suspend: (cardId: number, suspended: boolean) => request(`/api/app/cards/${cardId}/suspended`, "PUT", suspended),
  relearn: (cardId: number) => request(`/api/app/cards/${cardId}/relearn`, "POST"),
  resetToday: () => request("/api/app/reviews/today", "DELETE"),
  remove: (cardId: number) => request(`/api/app/cards/${cardId}`, "DELETE"),
  grade: (card: ReviewCard, grade: Grade) => json<Graded>(`/cards/${card.id}/grade`, "POST", { grade, reps: card.reps }),
  undo: (cardId: number) => json<ReviewCard>(`/cards/${cardId}/undo`, "POST"),
  edit: (cardId: number, edit: CardEdit) => json<ReviewCard>(`/cards/${cardId}`, "PUT", edit),
  /** Usually takes a few seconds, sometimes much longer. */
  draw: (cardId: number, translation: string, idea: string) => json<Drawn>(`/cards/${cardId}/drawings`, "POST", { translation, idea }, 90_000),
  wooordhunt: (cardId: number) => json<WooordhuntEntry>(`/cards/${cardId}/wooordhunt`),
  file: async (path: string) => (await request(path)).blob(),
};
