import type { DatabaseSync } from "node:sqlite";
import { type HTMLElement, NodeType, parse } from "node-html-parser";
import type { Example, Suggestion, WooordhuntEntry } from "./api.ts";
import { isMp3, type NewAudio, type Sense } from "./cards.ts";

const SITE = "https://wooordhunt.ru";
const TIMEOUT_MS = 8_000;
const SOUND_TIMEOUT_MS = 5_000;
const MAX_BYTES = 2_000_000;
const DAY = 24 * 3_600_000;
/** Entries hardly change; a missing word may be added. */
const KEEP_FOUND = 90 * DAY;
const KEEP_MISSING = 7 * DAY;

/** The site didn't answer, or its pages no longer look as expected. */
export class WooordhuntUnavailable extends Error {}

/** Dictionary entries from wooordhunt.ru, fetched when asked for and kept, so each word is requested once. */
export class Wooordhunt {
  private readonly db: DatabaseSync;
  private readonly fetchPage: typeof fetch;

  constructor(db: DatabaseSync, fetchPage: typeof fetch = fetch) {
    this.db = db;
    this.fetchPage = fetchPage;
  }

  /** Null when Wooordhunt doesn't have the word. */
  async lookup(term: string, now = Date.now()): Promise<WooordhuntEntry | null> {
    const key = term.toLowerCase().trim();
    const kept = this.db.prepare("SELECT entry, fetched_at FROM wooordhunt WHERE term_key = ?").get(key);
    const entry = kept?.entry ? (JSON.parse(kept.entry as string) as WooordhuntEntry) : null;
    if (kept && now - (kept.fetched_at as number) < (entry ? KEEP_FOUND : KEEP_MISSING)) return entry;
    try {
      const fresh = await this.load(key);
      this.db
        .prepare("INSERT OR REPLACE INTO wooordhunt (term_key, entry, fetched_at) VALUES (?, ?, ?)")
        .run(key, fresh && JSON.stringify(fresh), now);
      return fresh;
    } catch (e) {
      if (entry) return entry; // an old copy is better than none
      throw e;
    }
  }

  /** Recordings of a single word; without an answer there are simply none. */
  async sounds(term: string): Promise<NewAudio[]> {
    const word = term.toLowerCase().trim();
    if (!/^[a-z][a-z'-]*$/.test(word)) return [];
    const found = await Promise.all(["US", "UK"].map(async (label): Promise<NewAudio[]> => {
      try {
        const response = await this.fetchPage(`${SITE}/data/sound/sow/${label.toLowerCase()}/${encodeURIComponent(word)}.mp3`, {
          headers: { "user-agent": "curl-cards/1.0" },
          signal: AbortSignal.timeout(SOUND_TIMEOUT_MS),
        });
        if (!response.ok) return [];
        const bytes = new Uint8Array(await response.arrayBuffer());
        return isMp3(bytes) && bytes.length <= MAX_BYTES ? [{ label, bytes }] : [];
      } catch {
        return [];
      }
    }));
    return found.flat();
  }

  private async load(key: string): Promise<WooordhuntEntry | null> {
    const url = `${SITE}/word/${encodeURIComponent(key)}`;
    let html: string;
    try {
      const response = await this.fetchPage(url, {
        headers: { "user-agent": "curl-cards/1.0" },
        signal: AbortSignal.timeout(TIMEOUT_MS),
      });
      if (response.status === 404) return null;
      if (!response.ok) throw new WooordhuntUnavailable(`HTTP ${response.status}`);
      html = await response.text();
    } catch (e) {
      throw e instanceof WooordhuntUnavailable ? e : new WooordhuntUnavailable("no answer");
    }
    if (html.length > MAX_BYTES) throw new WooordhuntUnavailable("page too large");
    return parseEntry(html, url);
  }
}

const tidy = (text: string): string => text.replace(/\s+/g, " ").trim();
const textOf = (element: HTMLElement | null): string | null => (element && tidy(element.text)) || null;

export function parseEntry(html: string, url: string): WooordhuntEntry {
  const page = parse(html);
  const word = page.querySelector("#wd");
  const russian = page.querySelector("#content_in_russian");
  const title = textOf(word?.querySelector("h1") ?? null);
  if (!word || !russian || !title) throw new WooordhuntUnavailable("unexpected page");
  // Controls that would end up in the text.
  for (const control of russian.querySelectorAll(".plus, .more, .more2")) control.remove();

  const section = (heading: string): HTMLElement | null =>
    russian.querySelectorAll("h3").find((h) => tidy(h.text) === heading)?.nextElementSibling ?? null;
  const transcription = (id: string): string | null =>
    textOf(word.querySelector(`#${id} .transcription`))?.replaceAll("|", "").trim() || null;
  const sentences = section("Примеры с переводом");
  const translations = sentences?.querySelectorAll(".ex_t") ?? [];

  return {
    title,
    url,
    rank: Number(word.querySelector("#word_rank_box")?.text.replace(/\D/g, "")) || null,
    us: transcription("us_tr_sound"),
    uk: transcription("uk_tr_sound"),
    forms: textOf(word.querySelector("#word_forms"))?.replace(/^-\s*/, "") ?? null,
    summary: textOf(russian.querySelector(".t_inline_en")),
    parts: russian.querySelectorAll("h4.pos_item").flatMap((heading) => {
      const list = heading.nextElementSibling;
      if (!list?.classList.contains("tr")) return [];
      return [{ partOfSpeech: tidy(heading.text.replace("↓", "")), meanings: meanings(list).slice(0, 30) }];
    }),
    phrases: pairs(section("Словосочетания")).slice(0, 12),
    examples: (sentences?.querySelectorAll(".ex_o") ?? [])
      .map((text, i) => ({ text: tidy(text.text), translation: textOf(translations[i] ?? null) ?? "" }))
      .slice(0, 10),
    phrasalVerbs: pairs(section("Фразовые глаголы")).slice(0, 15),
  };
}

const MAX_TERMS = 6;
const MAX_OPTIONS = 12;

/** "верный, правильный (о решении)" → "верный", "правильный"; notes like "past от blow" are not meanings. */
const terms = (text: string): string[] =>
  text.replace(/\([^)]*\)/g, "").split(/[,;]/).map(tidy).filter((term) => term !== "" && term.length <= 40 && !/[a-z]/i.test(term));

/** The meanings the way the player saves them. */
export const sensesOf = (entry: WooordhuntEntry): Sense[] =>
  entry.parts
    .map(({ partOfSpeech, meanings }) => ({
      partOfSpeech, terms: [...new Set(meanings.flatMap(({ text }) => terms(text)))].slice(0, MAX_TERMS),
    }))
    .filter((sense) => sense.terms.length > 0);

export const suggest = (entry: WooordhuntEntry): Suggestion => ({
  translations: [...new Set([...terms(entry.summary ?? ""), ...sensesOf(entry).flatMap((sense) => sense.terms.slice(0, 4))])].slice(0, MAX_OPTIONS),
  examples: entry.examples.filter(({ translation }) => translation !== ""),
  note: entry.forms,
});

/** Lines "- meaning", each optionally followed by a block of examples; the rarer ones sit in a hidden block. */
function meanings(list: HTMLElement): WooordhuntEntry["parts"][number]["meanings"] {
  const found: WooordhuntEntry["parts"][number]["meanings"] = [];
  let line = "";
  const endLine = (): void => {
    const text = tidy(line).replace(/^-\s*/, "");
    if (text) found.push({ text, examples: [] });
    line = "";
  };
  const walk = (parent: HTMLElement): void => {
    for (const node of parent.childNodes) {
      const element = node.nodeType === NodeType.ELEMENT_NODE ? (node as HTMLElement) : null;
      if (element?.tagName === "BR") endLine();
      else if (element?.classList.contains("ex")) {
        endLine();
        found.at(-1)?.examples.push(...pairs(element).slice(0, 4));
      } else if (element?.tagName === "DIV") {
        endLine();
        walk(element);
      } else line += node.text;
    }
  };
  walk(list);
  endLine();
  return found;
}

/** Lines "text — translation". */
function pairs(block: HTMLElement | null): Example[] {
  if (!block) return [];
  const lines = block.innerHTML.split(/<br\s*\/?>/i).map((line) => tidy(parse(line).text));
  return lines.flatMap((line) => {
    const [text, ...rest] = line.split(" — ");
    const translation = rest.join(" — ").replace(/^[,\s]+/, "");
    return text && translation ? [{ text, translation }] : [];
  });
}
