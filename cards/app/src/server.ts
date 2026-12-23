import type { CardEdit, Grade, Graded, Home, Queue, ReviewCard, Settings, WooordhuntEntry } from "../../server/src/api.ts";
import { initData } from "./telegram.ts";

/** [status] 0: no connection. */
export class ServerError extends Error {
  readonly status: number;
  constructor(status: number) {
    super(`server: ${status}`);
    this.status = status;
  }
}

async function request(path: string, method = "GET", body?: unknown): Promise<Response> {
  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers: { authorization: `tma ${initData}`, ...(body === undefined ? {} : { "content-type": "application/json" }) },
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(15_000),
    });
  } catch {
    throw new ServerError(0);
  }
  if (!response.ok) throw new ServerError(response.status);
  return response;
}

const json = async <T>(path: string, method?: string, body?: unknown): Promise<T> =>
  (await request(`/api/app${path}`, method, body)).json() as Promise<T>;

export const server = {
  home: () => json<Home>(`/home?tz=${encodeURIComponent(Intl.DateTimeFormat().resolvedOptions().timeZone)}`),
  settings: (changes: Partial<Settings>) => json<Settings>("/settings", "PUT", changes),
  queue: async () => (await json<Queue>("/queue")).cards,
  grade: (card: ReviewCard, grade: Grade) => json<Graded>(`/cards/${card.id}/grade`, "POST", { grade, reps: card.reps }),
  undo: (cardId: number) => json<ReviewCard>(`/cards/${cardId}/undo`, "POST"),
  edit: (cardId: number, edit: CardEdit) => json<ReviewCard>(`/cards/${cardId}`, "PUT", edit),
  wooordhunt: (cardId: number) => json<WooordhuntEntry>(`/cards/${cardId}/wooordhunt`),
  file: async (path: string) => (await request(path)).blob(),
};
