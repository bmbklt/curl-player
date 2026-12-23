import { useEffect, useState } from "preact/hooks";
import type { Example, WooordhuntEntry } from "../../server/src/api.ts";
import { LinkIcon } from "./icons.tsx";
import { server, ServerError } from "./server.ts";
import { openLink } from "./telegram.ts";
import { t } from "./texts.ts";

const text = t.wooordhunt;
const entries = new Map<number, WooordhuntEntry>();

/** The word's entry on wooordhunt.ru, in this app's own look. */
export function WooordhuntView({ cardId }: { cardId: number }) {
  const [entry, setEntry] = useState(entries.get(cardId) ?? null);
  const [problem, setProblem] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (entry) return;
    let shown = true;
    setProblem(null);
    server.wooordhunt(cardId).then(
      (loaded) => {
        entries.set(cardId, loaded);
        if (shown) setEntry(loaded);
      },
      (e) => {
        if (!shown) return;
        const status = e instanceof ServerError ? e.status : 0;
        setProblem(status === 404 ? text.missing : status === 0 ? t.offline : text.unavailable);
      },
    );
    return () => { shown = false; };
  }, [cardId, attempt]);

  if (problem) {
    return (
      <div class="answer notice">
        <p>{problem}</p>
        {problem !== text.missing && <button class="chip" onClick={() => setAttempt(attempt + 1)}>{t.retry}</button>}
      </div>
    );
  }
  if (!entry) return <div class="answer notice"><p>{t.loading}</p></div>;
  return (
    <div class="answer">
      <p class="sounds">
        {entry.us && <span>{text.us} <span class="ipa">|{entry.us}|</span></span>}
        {entry.uk && <span>{text.uk} <span class="ipa">|{entry.uk}|</span></span>}
        {entry.rank && <span>{text.rank(entry.rank)}</span>}
      </p>
      {entry.summary && <p class="translation small">{entry.summary}</p>}
      {entry.forms && <p class="forms">{entry.forms}</p>}
      {entry.parts.map((part) => (
        <section>
          <h3>{part.partOfSpeech}</h3>
          <Folded items={part.meanings} first={4} render={(meaning) => (
            <li>{meaning.text}{meaning.examples.slice(0, 2).map((example) => <Pair {...example} />)}</li>
          )} />
        </section>
      ))}
      <Pairs title={text.phrases} pairs={entry.phrases} />
      <Pairs title={text.phrasalVerbs} pairs={entry.phrasalVerbs} />
      <Pairs title={text.examples} pairs={entry.examples} />
      <button class="chip" onClick={() => openLink(entry.url)}><LinkIcon />{text.open}</button>
    </div>
  );
}

const Pair = ({ text, translation }: Example) => <p class="pair"><span lang="en">{text}</span> {translation}</p>;

const Pairs = ({ title, pairs }: { title: string; pairs: Example[] }) =>
  pairs.length === 0 ? null : (
    <section>
      <h3>{title}</h3>
      <Folded items={pairs} first={3} render={(pair) => <li><Pair {...pair} /></li>} />
    </section>
  );

function Folded<T>({ items, first, render }: { items: T[]; first: number; render: (item: T) => preact.JSX.Element }) {
  const [open, setOpen] = useState(false);
  const hidden = items.length - first;
  return (
    <>
      <ul>{(open ? items : items.slice(0, first)).map(render)}</ul>
      {!open && hidden > 0 && <button class="unfold" onClick={() => setOpen(true)}>{text.more(hidden)}</button>}
    </>
  );
}
