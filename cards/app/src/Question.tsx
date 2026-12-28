import { useEffect, useRef } from "preact/hooks";
import type { ReviewCard } from "../../server/src/api.ts";
import { Picture } from "./Picture.tsx";
import type { Verdict } from "./practice.ts";
import { languageName, t } from "./texts.ts";

/** The other way round: the meaning is shown, and the word is to be remembered. */
export function Question({ card, hint }: { card: ReviewCard; hint: string | undefined }) {
  const shown = useRef<HTMLParagraphElement>(null);
  useEffect(() => shown.current?.scrollIntoView({ block: "nearest" }), [hint]);
  return (
    <header class="word question">
      <span class="tag">{card.task === "type" ? t.practice.type : t.practice.recall} · {languageName(card.language)}</span>
      <h2>{card.translation}</h2>
      {hint && <p ref={shown} class="hint" aria-live="polite" lang={card.language}>{hint}</p>}
      {card.senses.map(({ partOfSpeech, terms }) => (
        <p class="meaning"><i>{partOfSpeech}</i> {terms.slice(0, 4).join(", ")}</p>
      ))}
      {card.sentenceTranslation && <p class="meaning">«{card.sentenceTranslation}»</p>}
      {card.picture && <Picture picture={card.picture} />}
    </header>
  );
}

export const Checked = ({ verdict, typed }: { verdict: Verdict; typed: string }) => (
  <p class={`checked ${verdict}`} role="status">
    <b>{t.practice[verdict]}</b>{verdict !== "right" && <span>{t.practice.youWrote} {typed}</span>}
  </p>
);
