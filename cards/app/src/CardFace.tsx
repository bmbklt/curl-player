import type { ReviewCard } from "../../server/src/api.ts";
import { play } from "./audio.ts";
import { SoundIcon } from "./icons.tsx";
import { Picture } from "./Picture.tsx";
import { findWords } from "./practice.ts";
import { position, t } from "./texts.ts";

/** The player's labels for recordings; any other label is shown as it is. */
const FLAGS: Record<string, string> = { US: "🇺🇸", UK: "🇬🇧" };

/** Long words get smaller letters so that they stay on one line. */
const longestWord = (term: string): number => Math.max(5, ...term.split(/\s+/).map((word) => word.length));

/** The word, how it sounds, and nothing that gives the answer away. */
export function Front({ card }: { card: ReviewCard }) {
  return (
    <header class="word">
      <h2 style={{ "--letters": longestWord(card.term) }} lang={card.language}>{card.term}</h2>
      {(card.transcription || card.pronunciation) && (
        <p class="sounds">
          {card.transcription && <span>[{card.transcription}]</span>}
          {card.pronunciation && <span class="ipa">{card.pronunciation}</span>}
        </p>
      )}
      <div class="chips">
        {card.audio.map(({ label, url }) => (
          <button class="chip" aria-label={t.listen(label)} onClick={(e) => { e.stopPropagation(); void play(url); }}>
            <SoundIcon />{label && <span class="flag" aria-hidden="true">{FLAGS[label] ?? label}</span>}
          </button>
        ))}
        {card.isNew && <span class="tag">{t.newWord}</span>}
      </div>
    </header>
  );
}

function Sentence({ text, words }: { text: string; words: string }) {
  const at = findWords(text, words);
  if (!at) return <>{text}</>;
  return <>{text.slice(0, at.start)}<mark>{text.slice(at.start, at.end)}</mark>{text.slice(at.end)}</>;
}

export function Answer({ card }: { card: ReviewCard }) {
  const source = [card.mediaShow ?? card.mediaTitle, card.mediaEpisode].filter(Boolean).join(" · ");
  return (
    <div class="answer">
      <p class="translation">{card.translation}</p>
      {card.picture && <Picture picture={card.picture} />}
      {card.forms.length > 1 && <p class="forms">{card.forms.join(" · ")}</p>}
      {card.senses.map(({ partOfSpeech, terms }) => (
        <p class="sense"><i>{partOfSpeech}</i>{terms.join(", ")}</p>
      ))}
      {(card.sentence || source) && (
        <figure>
          <blockquote lang={card.language}><Sentence text={card.sentence} words={card.selection} /></blockquote>
          {card.sentenceTranslation && <p>{card.sentenceTranslation}</p>}
          {source && (
            <figcaption>
              <span class="tag">{source}</span>
              {card.mediaPositionMs !== null && position(card.mediaPositionMs)}
            </figcaption>
          )}
        </figure>
      )}
      {card.tags.length > 0 && <div class="chips">{card.tags.map((tag) => <span class="tag">#{tag}</span>)}</div>}
    </div>
  );
}
