import type { ReviewCard } from "../../server/src/api.ts";
import { play } from "./audio.ts";
import { SoundIcon } from "./icons.tsx";
import { position, t } from "./texts.ts";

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
          <button class="chip" onClick={(e) => { e.stopPropagation(); void play(url); }}><SoundIcon />{label}</button>
        ))}
        {card.isNew && <span class="tag">{t.newWord}</span>}
      </div>
    </header>
  );
}

function Sentence({ text, words }: { text: string; words: string }) {
  const pattern = words.trim().split(/\s+/).map((word) => word.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join("\\s+");
  const match =
    new RegExp(`(?<![\\p{L}\\p{N}])${pattern}(?![\\p{L}\\p{N}])`, "iu").exec(text) ?? new RegExp(pattern, "iu").exec(text);
  if (!match) return <>{text}</>;
  const end = match.index + match[0].length;
  return <>{text.slice(0, match.index)}<mark>{match[0]}</mark>{text.slice(end)}</>;
}

export function Answer({ card }: { card: ReviewCard }) {
  const source = [card.mediaShow ?? card.mediaTitle, card.mediaEpisode].filter(Boolean).join(" · ");
  return (
    <div class="answer">
      <p class="translation">{card.translation}</p>
      {card.forms.length > 1 && <p class="forms">{card.forms.join(" · ")}</p>}
      {card.senses.map(({ partOfSpeech, terms }) => (
        <p class="sense"><i>{partOfSpeech}</i>{terms.join(", ")}</p>
      ))}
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
    </div>
  );
}
