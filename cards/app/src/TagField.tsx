import { useEffect, useState } from "preact/hooks";
import { MAX_TAGS, MAX_TAG_LENGTH } from "../../server/src/api.ts";
import { CloseIcon } from "./icons.tsx";
import { server } from "./server.ts";
import { haptic } from "./telegram.ts";
import { t } from "./texts.ts";

const SUGGESTIONS = 8;
const same = (a: string, b: string): boolean => a.toLowerCase() === b.toLowerCase();
const tidy = (tag: string): string => tag.replace(/^[\s#]+/, "").replace(/\s+/g, " ").trim().slice(0, MAX_TAG_LENGTH);

/** [tags] with what was typed added: one tag, or several with commas between them. */
export const withTyped = (tags: string[], typed: string): string[] =>
  typed.split(",").map(tidy).reduce((all, tag) => (tag && !all.some((other) => same(other, tag)) ? [...all, tag] : all), tags).slice(0, MAX_TAGS);

interface Props {
  tags: string[];
  /** Typed but not added yet; it is still saved with the card. */
  typed: string;
  onChange: (tags: string[], typed: string) => void;
}

/** The user's own tags: typed, or picked from the ones used before. */
export function TagField({ tags, typed, onChange }: Props) {
  const [known, setKnown] = useState<string[]>([]);
  useEffect(() => { server.tags().then(setKnown, () => {}); }, []); // without them tags can still be typed

  const add = (text: string): void => {
    haptic.select();
    onChange(withTyped(tags, text), "");
  };
  const search = tidy(typed).toLowerCase();
  const offered = known.filter((tag) => !tags.some((other) => same(other, tag)) && tag.toLowerCase().includes(search)).slice(0, SUGGESTIONS);
  const isNew = search !== "" && ![...known, ...tags].some((tag) => same(tag, search));
  return (
    <section class="tag-field">
      <h3>{t.tags.title}</h3>
      {tags.length > 0 && (
        <div class="chips">
          {tags.map((tag) => (
            <button type="button" class="chip chosen" aria-label={t.tags.remove(tag)} onClick={() => { haptic.select(); onChange(tags.filter((other) => other !== tag), typed); }}>
              #{tag}<CloseIcon />
            </button>
          ))}
        </div>
      )}
      {tags.length < MAX_TAGS && (
        <>
          <input
            type="text" placeholder={t.tags.add} aria-label={t.tags.add} value={typed} maxLength={MAX_TAG_LENGTH + 1} autocomplete="off" autocapitalize="none" enterkeyhint="done"
            onInput={(e) => { const { value } = e.currentTarget; if (value.includes(",")) add(value); else onChange(tags, value); }}
            onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); if (search) add(typed); } }}
          />
          {(isNew || offered.length > 0) && (
            <div class="chips">
              {isNew && <button type="button" class="chip" onClick={() => add(typed)}>+ #{tidy(typed)}</button>}
              {offered.map((tag) => <button type="button" class="chip" onClick={() => add(tag)}>+ #{tag}</button>)}
            </div>
          )}
        </>
      )}
    </section>
  );
}
