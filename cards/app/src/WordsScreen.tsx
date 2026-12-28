import { useEffect, useRef, useState } from "preact/hooks";
import type { Added, ReviewCard, Word, Words } from "../../server/src/api.ts";
import { AddWord } from "./AddWord.tsx";
import { stop } from "./audio.ts";
import { Answer, Front } from "./CardFace.tsx";
import { EditCard } from "./EditCard.tsx";
import { AddIcon, AgainIcon, BackIcon, CloseIcon, EditIcon } from "./icons.tsx";
import { server } from "./server.ts";
import { haptic, onBack } from "./telegram.ts";
import { moment, t } from "./texts.ts";
import { WooordhuntView } from "./Wooordhunt.tsx";

interface Props {
  onClose: () => void;
  onError: (error: unknown) => void;
}

const status = (word: Word): string =>
  word.suspended ? t.words.paused : word.isNew ? t.newWord : word.dueAt! <= Date.now() ? t.words.now : moment(word.dueAt!);

/** Every saved word: search, and open one to correct, pause or delete it. */
export function WordsScreen({ startAdding = false, onClose, onError }: Props & { startAdding?: boolean }) {
  const [adding, setAdding] = useState(startAdding);
  /** Leaving the form leads back to where it was opened. */
  const [fromHome, setFromHome] = useState(startAdding);
  const [search, setSearch] = useState("");
  const [tags, setTags] = useState<string[]>([]);
  const [tag, setTag] = useState<string | null>(null);
  const [found, setFound] = useState<Words | null>(null);
  const [opened, setOpened] = useState<Word | null>(null);
  const latest = useRef(0);

  /** Answers to an older search are dropped. */
  const load = (offset: number, q = search, only = tag): void => {
    const request = ++latest.current;
    server.words(q, only, offset).then((page) => {
      if (request !== latest.current) return;
      setFound(offset === 0 ? page : { total: page.total, words: [...found!.words, ...page.words] });
    }, (e) => { if (request === latest.current) onError(e); });
  };
  useEffect(() => {
    const typing = setTimeout(() => load(0), found ? 250 : 0);
    return () => clearTimeout(typing);
  }, [search, tag]);
  /** After a word was open: its tags may have changed. */
  useEffect(() => {
    if (opened) return;
    server.tags().then((all) => {
      setTags(all);
      if (tag && !all.includes(tag)) setTag(null);
    }, () => {});
  }, [opened]);
  useEffect(() => () => { latest.current = -1; }, []);
  useEffect(() => { if (!opened && !adding) return onBack(onClose); }, [opened, adding]);

  const change = (word: Word): void => {
    if (found) setFound({ ...found, words: found.words.map((w) => (w.id === word.id ? word : w)) });
    setOpened(word);
  };
  const remove = (word: Word): void => {
    if (found) setFound({ total: found.total - 1, words: found.words.filter((w) => w.id !== word.id) });
    setOpened(null);
  };

  const added = ({ word }: Added): void => {
    setAdding(false);
    setFromHome(false);
    setSearch("");
    setTag(null);
    load(0, "", null);
    setOpened(word);
  };
  const searched = search.trim();

  return (
    <>
      {adding && <AddWord term={searched} onAdded={added} onClose={() => (fromHome ? onClose() : setAdding(false))} onError={onError} />}
      {opened && <WordDetails word={opened} onChange={change} onRemoved={() => remove(opened)} onClose={() => setOpened(null)} onError={onError} />}
      {/* Stays in place under an open word, so the list keeps its position. */}
      <main class="words" hidden={opened !== null || adding}>
        <header>
          <h1><span>{t.words.title}</span></h1>
          <button class="icon" onClick={onClose} aria-label={t.close}><CloseIcon /></button>
        </header>
        <input type="search" placeholder={t.words.search} aria-label={t.words.search} value={search} autocomplete="off" autocorrect="off" onInput={(e) => setSearch(e.currentTarget.value)} />
        {tags.length > 0 && (
          <div class="filters"><div>
            {tags.map((one) => <button class="chip" aria-pressed={one === tag} onClick={() => { haptic.select(); setTag(one === tag ? null : one); }}>#{one}</button>)}
          </div></div>
        )}
        <div class="list">
          {!found && <p class="nothing">{t.loading}</p>}
          {found?.words.length === 0 && <p class="nothing">{search || tag ? t.words.nothing : t.empty}</p>}
          {found?.words.map((word) => (
            <button key={word.id} class={word.suspended ? "paused" : ""} onClick={() => { haptic.select(); setOpened(word); }}>
              <span><b lang={word.language}>{word.term}</b>{word.translation}</span>
              <small>{status(word)}</small>
            </button>
          ))}
          {found && found.words.length < found.total && (
            <button class="unfold" onClick={() => load(found.words.length)}>{t.wooordhunt.more(found.total - found.words.length)}</button>
          )}
        </div>
        <button class="cta add-word" onClick={() => { haptic.select(); setAdding(true); }}>
          <AddIcon /><span>{searched && found?.words.length === 0 ? t.add.this(searched) : t.add.open}</span>
        </button>
      </main>
    </>
  );
}

interface DetailsProps extends Props {
  word: Word;
  onChange: (word: Word) => void;
  onRemoved: () => void;
}

function WordDetails({ word, onChange, onRemoved, onClose, onError }: DetailsProps) {
  const [card, setCard] = useState<ReviewCard | null>(null);
  const [wooordhunt, setWooordhunt] = useState(false);
  const [editing, setEditing] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    server.card(word.id).then(setCard, onError);
    const release = onBack(onClose);
    return () => {
      release();
      stop();
    };
  }, []);

  const run = (work: Promise<unknown>, done: () => void): void => {
    setBusy(true);
    work.then(() => {
      haptic.success();
      setBusy(false);
      done();
    }, onError);
  };
  const pause = (): void => {
    const suspended = !word.suspended;
    run(server.suspend(word.id, suspended), () => onChange({ ...word, suspended }));
  };

  const relearn = (): void => run(server.relearn(word.id), () => onChange({ ...word, suspended: false, dueAt: Date.now() }));
  /** Nothing to do for a word that already waits for review. */
  const canRelearn = !word.isNew && (word.suspended || word.dueAt! > Date.now());

  return (
    <main class="review">
      <nav>
        <button class="icon" onClick={onClose} aria-label={t.words.back}><BackIcon /></button>
        <p class="tag">{status(word)}</p>
      </nav>
      {!card && <p class="waiting">{t.loading}</p>}
      {card && editing && (
        <EditCard card={card} onCancel={() => setEditing(false)} onSaved={(saved) => {
          setCard(saved);
          setEditing(false);
          setWooordhunt(false);
          onChange({ ...word, translation: saved.translation });
        }} />
      )}
      {card && !editing && (
        <>
          <article class="card open">
            <div class="scroll">
              <div class="tools">
                <button class="chip" aria-label={t.edit.open} onClick={() => { haptic.select(); setEditing(true); }}><EditIcon /></button>
                {card.wooordhunt && (
                  <button class="chip" aria-pressed={wooordhunt} onClick={() => { haptic.select(); setWooordhunt(!wooordhunt); }}>Wooordhunt</button>
                )}
              </div>
              <Front card={card} />
              {wooordhunt ? <WooordhuntView cardId={card.id} /> : <Answer card={card} />}
            </div>
          </article>
          {deleting ? (
            <footer class="confirm">
              <p>{t.words.deleteQuestion}</p>
              <div class="grades">
                <button class="chip" onClick={() => setDeleting(false)}>{t.edit.cancel}</button>
                <button class="grade again" disabled={busy} onClick={() => run(server.remove(word.id), onRemoved)}><b>{t.words.delete}</b></button>
              </div>
            </footer>
          ) : (
            <footer class="grades">
              {canRelearn && <button class="chip wide" disabled={busy} onClick={relearn}><AgainIcon />{t.words.relearn}</button>}
              <button class="chip" disabled={busy} onClick={pause}>{word.suspended ? t.words.resume : t.words.pause}</button>
              <button class="chip" disabled={busy} onClick={() => setDeleting(true)}>{t.words.delete}</button>
            </footer>
          )}
        </>
      )}
    </main>
  );
}
