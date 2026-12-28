import { useEffect, useRef, useState } from "preact/hooks";
import type { Added, Languages, Suggestion } from "../../server/src/api.ts";
import { Field } from "./EditCard.tsx";
import { BackIcon } from "./icons.tsx";
import { server } from "./server.ts";
import { TagField, withTyped } from "./TagField.tsx";
import { haptic, onBack } from "./telegram.ts";
import { languageName, t } from "./texts.ts";

interface Props {
  /** What was searched for in the list. */
  term: string;
  onAdded: (added: Added) => void;
  onClose: () => void;
  onError: (error: unknown) => void;
}

const parts = (text: string): string[] => text.split(",").map((part) => part.trim()).filter(Boolean);

/** A word typed by hand. The dictionary, where there is one, offers translations and examples. */
export function AddWord({ term: searched, onAdded, onClose, onError }: Props) {
  const [pairs, setPairs] = useState<Languages[] | null>(null);
  const [pair, setPair] = useState(0);
  const [term, setTerm] = useState(searched);
  const [translation, setTranslation] = useState("");
  const [sentence, setSentence] = useState("");
  const [sentenceTranslation, setSentenceTranslation] = useState("");
  const [tags, setTags] = useState<string[]>([]);
  const [typedTag, setTypedTag] = useState("");
  const [found, setFound] = useState<Suggestion | "searching" | "nothing" | null>(null);
  const [example, setExample] = useState(-1);
  const [state, setState] = useState<"editing" | "saving" | "failed">("editing");
  const [exists, setExists] = useState<Added | null>(null);
  const asked = useRef("");
  /** Filled in by the dictionary, so another word may replace it. */
  const offered = useRef("");
  const languages = pairs?.[pair];

  useEffect(() => {
    server.languages().then(setPairs, onError);
    const release = onBack(onClose);
    return () => { asked.current = "\n"; release(); };
  }, []);

  const lookUp = (): void => {
    const word = term.trim();
    if (!languages?.dictionary || !word || word === asked.current) return;
    asked.current = word;
    setFound("searching");
    setExample(-1);
    server.lookUp(word, languages).then((suggestion) => {
      if (asked.current !== word) return;
      setFound(suggestion ?? "nothing");
      const first = suggestion?.translations[0] ?? "";
      setTranslation((typed) => (typed.trim() && typed !== offered.current ? typed : first));
      offered.current = first;
    }, () => { if (asked.current === word) setFound("nothing"); });
  };
  /** The word came with the search, or the languages have changed. */
  useEffect(lookUp, [languages]);

  const save = (e: Event): void => {
    e.preventDefault();
    if (!languages) return;
    setState("saving");
    server.add({
      sourceLanguage: languages.source, targetLanguage: languages.target, term: term.trim(), translation: translation.trim(),
      sentence: sentence.trim(), sentenceTranslation: sentenceTranslation.trim() || null, tags: withTyped(tags, typedTag),
    }).then((added) => {
      if (added.created) {
        haptic.success();
        onAdded(added);
      } else {
        haptic.error();
        setExists(added);
        setState("editing");
      }
    }, () => { haptic.error(); setState("failed"); });
  };

  const dictionary = found !== null && typeof found === "object" ? found : null;
  const chosen = parts(translation);
  const toggle = (option: string): void => {
    haptic.select();
    setTranslation((chosen.includes(option) ? chosen.filter((one) => one !== option) : [...chosen, option]).join(", "));
  };
  const nextExample = (): void => {
    const next = (example + 1) % dictionary!.examples.length;
    haptic.select();
    setExample(next);
    setSentence(dictionary!.examples[next]!.text);
    setSentenceTranslation(dictionary!.examples[next]!.translation);
  };

  return (
    <main class="review">
      <nav>
        <button class="icon" onClick={onClose} aria-label={t.words.back}><BackIcon /></button>
        <p class="tag">{t.add.title}</p>
      </nav>
      <form class="edit" onSubmit={save}>
        <div class="fields">
          {pairs && pairs.length > 1 && (
            <div class="chips options">
              {pairs.map(({ source, target }, i) => (
                <button type="button" class="chip" aria-pressed={i === pair} onClick={() => { haptic.select(); asked.current = ""; setFound(null); setPair(i); }}>
                  {languageName(source)} → {languageName(target)}
                </button>
              ))}
            </div>
          )}
          <label>
            <span>{t.add.word}{languages && <small> {languageName(languages.source)}</small>}</span>
            <input
              type="text" class="term" value={term} maxLength={100} lang={languages?.source} autocomplete="off" autocapitalize="none" autocorrect="off" enterkeyhint="search"
              onInput={(e) => { setTerm(e.currentTarget.value); setExists(null); }} onBlur={lookUp}
              onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); lookUp(); } }}
            />
          </label>
          {found === "searching" && <p class="note" role="status">{t.add.searching}</p>}
          {found === "nothing" && <p class="note" role="status">{t.add.notFound}</p>}
          {dictionary?.note && <p class="note">{dictionary.note}</p>}
          <Field label={t.edit.translation} value={translation} onInput={setTranslation} />
          {dictionary && dictionary.translations.length > 1 && (
            <div class="chips options">
              {dictionary.translations.map((option) => (
                <button type="button" class="chip" aria-pressed={chosen.includes(option)} onClick={() => toggle(option)}>{option}</button>
              ))}
            </div>
          )}
          <Field label={t.add.sentence} hint={t.add.optional} value={sentence} onInput={setSentence} />
          {sentence.trim() && <Field label={t.edit.sentence} value={sentenceTranslation} onInput={setSentenceTranslation} />}
          {dictionary && dictionary.examples.length > 0 && (
            <div class="chips options">
              <button type="button" class="chip" onClick={nextExample}>{example < 0 ? t.add.example : t.add.another}</button>
            </div>
          )}
          <TagField tags={tags} typed={typedTag} onChange={(all, typed) => { setTags(all); setTypedTag(typed); }} />
        </div>
        {state === "failed" && <p class="failed" role="alert">{t.edit.failed}</p>}
        {exists && <p class="failed" role="alert">{t.add.exists} <button type="button" onClick={() => onAdded(exists)}>{t.add.show}</button></p>}
        <div class="actions">
          <button type="button" class="chip" onClick={onClose}>{t.edit.cancel}</button>
          <button class="cta" disabled={state === "saving" || !languages || !term.trim() || !translation.trim()}>{state === "saving" ? t.add.saving : t.add.save}</button>
        </div>
      </form>
    </main>
  );
}
