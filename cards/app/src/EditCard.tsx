import { useState } from "preact/hooks";
import type { CardEdit, ReviewCard } from "../../server/src/api.ts";
import { PictureField } from "./Picture.tsx";
import { server } from "./server.ts";
import { TagField, withTyped } from "./TagField.tsx";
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
  const [sentence, setSentence] = useState(card.sentence);
  const [transcription, setTranscription] = useState(card.transcription ?? "");
  const [tags, setTags] = useState(card.tags);
  const [typedTag, setTypedTag] = useState("");
  const [picture, setPicture] = useState(card.picture);
  const [drawing, setDrawing] = useState(false);
  const [state, setState] = useState<"editing" | "saving" | "failed">("editing");

  /** What was said in a show stays; a phrase added by hand can be changed. */
  const fromShow = card.mediaTitle !== null || card.mediaShow !== null;

  const save = (e: Event): void => {
    e.preventDefault();
    const edit: CardEdit = {
      translation: translation.trim(),
      senses: card.senses
        .map(({ partOfSpeech }, i) => ({ partOfSpeech, terms: senses[i]!.split(",").map((s) => s.trim()).filter(Boolean) }))
        .filter(({ terms }) => terms.length > 0),
      sentenceTranslation: sentenceTranslation.trim() || null,
      transcription: transcription.trim() || null,
      picture,
      ...(fromShow ? {} : { sentence: sentence.trim() }),
      tags: withTyped(tags, typedTag),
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
        {fromShow
          ? <blockquote lang={card.language}>{card.sentence}</blockquote>
          : <Field label={t.add.sentence} hint={t.add.optional} value={sentence} onInput={setSentence} />}
        <Field label={t.edit.sentence} value={sentenceTranslation} onInput={setSentenceTranslation} />
        <Field label={t.edit.transcription} value={transcription} onInput={setTranscription} />
        <TagField tags={tags} typed={typedTag} onChange={(chosen, typed) => { setTags(chosen); setTypedTag(typed); }} />
        <PictureField card={card} translation={translation} picture={picture} onChange={setPicture} onBusy={setDrawing} />
      </div>
      {state === "failed" && <p class="failed" role="alert">{t.edit.failed}</p>}
      <div class="actions">
        <button type="button" class="chip" onClick={onCancel}>{t.edit.cancel}</button>
        <button class="cta" disabled={drawing || state === "saving" || !translation.trim()}>{t.edit.save}</button>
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

export const Field = ({ label, hint, value, onInput }: FieldProps) => (
  <label>
    <span>{label}{hint && <small> {hint}</small>}</span>
    <textarea rows={value.length > 34 ? 2 : 1} maxLength={1000} value={value} onInput={(e) => onInput(e.currentTarget.value)} />
  </label>
);
