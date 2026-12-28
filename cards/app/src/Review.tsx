import { useEffect, useRef, useState } from "preact/hooks";
import type { Filter, Grade, ReviewCard } from "../../server/src/api.ts";
import { play, stop } from "./audio.ts";
import { Answer, Front } from "./CardFace.tsx";
import { EditCard } from "./EditCard.tsx";
import { preload } from "./files.ts";
import { AgainIcon, CloseIcon, DoneIcon, EditIcon, UndoIcon } from "./icons.tsx";
import { pictureUrl } from "./Picture.tsx";
import { check, hints } from "./practice.ts";
import { Checked, Question } from "./Question.tsx";
import { server, ServerError } from "./server.ts";
import { haptic, onBack } from "./telegram.ts";
import { t } from "./texts.ts";
import { WooordhuntView } from "./Wooordhunt.tsx";

interface Props {
  autoplay: boolean;
  filter: Filter | null;
  /** The card picked on the home screen. */
  first: number | null;
  /** [saved] ends when every answer has been sent. */
  onClose: (saved: Promise<void>) => void;
  onError: (error: unknown) => void;
}

const SWIPE_PX = 90;
const AGAIN = 1;
const HARD = 2;
const REMEMBERED = 3;

/** What has been done with the card on screen; belongs to one showing of it. */
const UNTOUCHED = { showing: "", hints: 0, typed: "", checked: false };

export function ReviewScreen({ autoplay, filter, first, onClose, onError }: Props) {
  const [queue, setQueue] = useState<ReviewCard[] | null>(null);
  const [answered, setAnswered] = useState<number[]>([]);
  const [revealed, setRevealed] = useState(false);
  const [wooordhunt, setWooordhunt] = useState(false);
  const [editing, setEditing] = useState(false);
  /** Answers are sent one after another in the background, so the next card appears at once. */
  const sending = useRef<Promise<void>>(Promise.resolve());
  const open = useRef(true);
  const card = queue?.[0];
  const showing = card ? `${card.id}-${card.reps}` : "";
  const [latest, setLatest] = useState(UNTOUCHED);
  const attempt = latest.showing === showing ? latest : { ...UNTOUCHED, showing };
  const allHints = card && card.task !== "recognize" ? hints(card) : [];
  /** Remembered with help counts as hard: the word comes back sooner. */
  const remembered: Grade = attempt.hints > 0 ? HARD : REMEMBERED;

  const load = (): void => {
    void sending.current
      .then(() => server.queue(filter, first))
      .then((cards) => { if (open.current) setQueue(cards); })
      .catch((e: unknown) => { if (open.current) onError(e); });
  };

  /** Runs after the answers before it. An outdated card means another device was faster: start from the server's list. */
  const send = (work: () => Promise<void>): void => {
    sending.current = sending.current.then(work).catch((e: unknown) => {
      if (!open.current) return;
      if (e instanceof ServerError && e.status === 409) return server.queue(filter).then(setQueue).catch(onError);
      onError(e);
    });
  };

  const close = (): void => onClose(sending.current);

  useEffect(() => {
    load();
    const release = onBack(close);
    return () => {
      release();
      open.current = false;
      stop();
    };
  }, []);

  useEffect(() => {
    if (!card) return;
    const first = card.audio[0]?.url;
    if (first && autoplay && card.task === "recognize") void play(first);
    const next = queue?.[1];
    for (const url of [card.picture && pictureUrl(card.picture), next?.audio[0]?.url, next?.picture && pictureUrl(next.picture)]) {
      if (url) preload(url).catch(() => {});
    }
  }, [card?.id, card?.reps]);

  const reveal = (): void => {
    setRevealed(true);
    const first = card?.audio[0]?.url;
    if (first && autoplay && card.task !== "recognize") void play(first);
  };
  const submit = (e: Event): void => {
    e.preventDefault();
    if (!card || !attempt.typed.trim()) return;
    if (check(card, attempt.typed) === "wrong") haptic.error();
    else haptic.success();
    (document.activeElement as HTMLElement | null)?.blur(); // the keyboard makes room for the answer
    setLatest({ ...attempt, checked: true });
    reveal();
  };
  const hint = (): void => {
    haptic.select();
    setLatest({ ...attempt, hints: attempt.hints + 1 });
  };

  const answer = (grade: Grade): void => {
    if (!card || !revealed) return;
    haptic.tap();
    stop();
    setRevealed(false);
    setLatest(UNTOUCHED); // an undone answer starts afresh
    setAnswered([...answered, card.id]);
    const rest = queue!.slice(1);
    setQueue(rest.length > 0 ? rest : null);
    send(async () => {
      const { again } = await server.grade(card, grade);
      if (again) setQueue((cards) => [...(cards ?? []), again]);
    });
    if (rest.length === 0) {
      // The list on the phone ran out: see whether the server has more.
      send(async () => {
        const cards = await server.queue(filter);
        setQueue((current) => (current?.length ? current : cards));
        if (cards.length === 0) haptic.success();
      });
    }
  };

  const undo = (): void => {
    const last = answered.at(-1);
    if (last === undefined) return;
    haptic.tap();
    setAnswered(answered.slice(0, -1));
    setRevealed(false);
    setEditing(false);
    send(async () => {
      const restored = await server.undo(last);
      setQueue((cards) => [restored, ...(cards ?? []).filter((c) => c.id !== restored.id)]);
    });
  };

  const left = queue?.length ?? 0;
  return (
    <main class="review">
      <nav>
        <button class="icon" onClick={close} aria-label={t.close}><CloseIcon /></button>
        <progress max={answered.length + left || 1} value={answered.length} />
        <button class="icon" onClick={undo} disabled={answered.length === 0} aria-label={t.undo}><UndoIcon /></button>
      </nav>
      {queue === null && <p class="waiting">{t.loading}</p>}
      {queue?.length === 0 && (
        <section class="finished">
          <h1><span>{t.finished}</span></h1>
          <p>{t.finishedHint(answered.length)}</p>
          <button class="cta" onClick={close}>{t.home}</button>
        </section>
      )}
      {card && editing && (
        <EditCard
          card={card}
          onCancel={() => setEditing(false)}
          onSaved={(saved) => {
            setQueue((cards) => cards?.map((c) => (c.id === saved.id ? saved : c)) ?? null);
            setEditing(false);
            setWooordhunt(false);
          }}
        />
      )}
      {card && !editing && (
        <>
          <SwipeCard key={showing} enabled={revealed} remembered={remembered} onSwipe={answer} onTap={card.task === "type" ? null : reveal}>
            {revealed && (
              <div class="tools">
                <button class="chip" aria-label={t.edit.open} onClick={() => { haptic.select(); setEditing(true); }}><EditIcon /></button>
                {card.wooordhunt && (
                  <button class="chip" aria-pressed={wooordhunt} onClick={() => { haptic.select(); setWooordhunt(!wooordhunt); }}>
                    Wooordhunt
                  </button>
                )}
              </div>
            )}
            {revealed || card.task === "recognize" ? <Front card={card} /> : <Question card={card} hint={allHints[attempt.hints - 1]} />}
            {revealed && attempt.checked && <Checked verdict={check(card, attempt.typed)} typed={attempt.typed.trim()} />}
            {revealed && (wooordhunt && card.wooordhunt ? <WooordhuntView cardId={card.id} /> : <Answer card={card} />)}
          </SwipeCard>
          <footer>
            {revealed ? (
              <div class="grades">
                <button class="grade again" onClick={() => answer(AGAIN)}>
                  <b><AgainIcon />{t.forgot}</b>
                </button>
                <button class="grade remembered" onClick={() => answer(remembered)}>
                  <b><DoneIcon />{t.remembered}</b>
                </button>
              </div>
            ) : card.task === "recognize" ? (
              <button class="cta" onClick={() => { haptic.tap(); reveal(); }}>{t.show}</button>
            ) : (
              <form class="attempt" onSubmit={submit}>
                {card.task === "type" && (
                  <input
                    key={showing} type="text" placeholder={t.practice.type} aria-label={t.practice.type} lang={card.language} maxLength={200} value={attempt.typed}
                    autocomplete="off" autocapitalize="none" autocorrect="off" spellcheck={false} enterkeyhint="done"
                    onInput={(e) => setLatest({ ...attempt, typed: e.currentTarget.value })}
                  />
                )}
                <button type="button" class="chip" disabled={attempt.hints >= allHints.length} onClick={hint}>{t.practice.hint}</button>
                {card.task === "type" && attempt.typed.trim()
                  ? <button class="cta">{t.practice.check}</button>
                  : <button type="button" class="cta" onClick={() => { haptic.tap(); reveal(); }}>{t.show}</button>}
              </form>
            )}
          </footer>
        </>
      )}
    </main>
  );
}

interface SwipeProps {
  enabled: boolean;
  /** The grade for a swipe to the right. */
  remembered: Grade;
  onSwipe: (grade: Grade) => void;
  onTap: (() => void) | null;
  children: preact.ComponentChildren;
}

/** Once the answer is shown: left is Forgot, right is Remembered, like the buttons. Before that a tap shows the answer. */
function SwipeCard({ enabled, remembered, onSwipe, onTap, children }: SwipeProps) {
  const [shift, setShift] = useState(0);
  const from = useRef<{ x: number; id: number } | null>(null);
  const end = (e: PointerEvent): void => {
    if (from.current?.id !== e.pointerId) return;
    from.current = null;
    if (e.type === "pointerup" && Math.abs(shift) >= SWIPE_PX) onSwipe(shift < 0 ? AGAIN : remembered);
    setShift(0);
  };
  return (
    <article
      class={`card ${enabled ? "open" : ""}`}
      style={shift ? { transform: `translateX(${shift}px) rotate(${shift / 40}deg)`, transition: "none" } : undefined}
      onClick={() => { if (!enabled && onTap) { haptic.tap(); onTap(); } }}
      onPointerDown={(e) => { if (enabled && e.pointerType !== "mouse" && e.isPrimary) from.current = { x: e.clientX, id: e.pointerId }; }}
      onPointerMove={(e) => {
        if (from.current?.id !== e.pointerId) return;
        const dx = e.clientX - from.current.x;
        setShift(Math.abs(dx) < 12 ? 0 : dx);
      }}
      onPointerUp={end}
      onPointerCancel={end}
    >
      {Math.abs(shift) > 30 && (
        <span class={`verdict ${shift < 0 ? "again" : "remembered"}`} style={{ opacity: Math.min(1, Math.abs(shift) / SWIPE_PX) }}>
          {shift < 0 ? t.forgot : t.remembered}
        </span>
      )}
      <div class="scroll">{children}</div>
    </article>
  );
}
