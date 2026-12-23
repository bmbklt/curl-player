import { useState } from "preact/hooks";
import type { CardEdit, ReviewCard } from "../../server/src/api.ts";
import { server } from "./server.ts";
import { haptic } from "./telegram.ts";
import { t } from "./texts.ts";

interface Props {
  card: ReviewCard;
  onSaved: (card: ReviewCard) => void;
  onCancel: () => void;
}

/** Corrects what the dictionary got wrong. The word itself stays: it is what makes the card unique. */
export function EditCard({ card, onSaved, onCancel }: Props) {
  const [translation, setTranslation] = useState(card.translation);
  const [senses, setSenses] = useState(card.senses.map(({ terms }) => terms.join(", ")));
  const [sentenceTranslation, setSentenceTranslation] = useState(card.sentenceTranslation ?? "");
  const [transcription, setTranscription] = useState(card.transcription ?? "");
  const [state, setState] = useState<"editing" | "saving" | "failed">("editing");

  const save = (e: Event): void => {
    e.preventDefault();
    const edit: CardEdit = {
      translation: translation.trim(),
      senses: card.senses
        .map(({ partOfSpeech }, i) => ({ partOfSpeech, terms: senses[i]!.split(",").map((s) => s.trim()).filter(Boolean) }))
        .filter(({ terms }) => terms.length > 0),
      sentenceTranslation: sentenceTranslation.trim() || null,
      transcription: transcription.trim() || null,
    };
    setState("saving");
    server.edit(card.id, edit).then(
      (saved) => {
        haptic.success();
        onSaved(saved);
      },
      () => {
        haptic.error();
        setState("failed"); // what was typed stays in the form
      },
    );
  };

  return (
    <form class="edit" onSubmit={save}>
      <div class="fields">
        <h2 lang={card.language}>{card.term}</h2>
        <Field label={t.edit.translation} value={translation} onInput={setTranslation} />
        {card.senses.map(({ partOfSpeech }, i) => (
          <Field label={partOfSpeech} hint={t.edit.commas} value={senses[i]!} onInput={(value) => setSenses(senses.with(i, value))} />
        ))}
        <blockquote lang={card.language}>{card.sentence}</blockquote>
        <Field label={t.edit.sentence} value={sentenceTranslation} onInput={setSentenceTranslation} />
        <Field label={t.edit.transcription} value={transcription} onInput={setTranscription} />
      </div>
      {state === "failed" && <p class="failed" role="alert">{t.edit.failed}</p>}
      <div class="actions">
        <button type="button" class="chip" onClick={onCancel}>{t.edit.cancel}</button>
        <button class="cta" disabled={state === "saving" || !translation.trim()}>{t.edit.save}</button>
      </div>
    </form>
  );
}

interface FieldProps {
  label: string;
  hint?: string;
  value: string;
  onInput: (value: string) => void;
}

const Field = ({ label, hint, value, onInput }: FieldProps) => (
  <label>
    <span>{label}{hint && <small> {hint}</small>}</span>
    <textarea rows={value.length > 34 ? 2 : 1} maxLength={1000} value={value} onInput={(e) => onInput(e.currentTarget.value)} />
  </label>
);
