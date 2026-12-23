import { useEffect, useRef, useState } from "preact/hooks";
import type { Grade, ReviewCard } from "../../server/src/api.ts";
import { play, preload, stop } from "./audio.ts";
import { Answer, Front } from "./CardFace.tsx";
import { EditCard } from "./EditCard.tsx";
import { AgainIcon, CloseIcon, DoneIcon, EditIcon, UndoIcon } from "./icons.tsx";
import { server, ServerError } from "./server.ts";
import { haptic } from "./telegram.ts";
import { interval, t } from "./texts.ts";
import { WooordhuntView } from "./Wooordhunt.tsx";

interface Props {
  autoplay: boolean;
  onClose: () => void;
  onError: (error: unknown) => void;
}

const SWIPE_PX = 90;
const AGAIN = 1;
const REMEMBERED = 3;

export function ReviewScreen({ autoplay, onClose, onError }: Props) {
  const [queue, setQueue] = useState<ReviewCard[] | null>(null);
  const [answered, setAnswered] = useState<number[]>([]);
  const [revealed, setRevealed] = useState(false);
  const [wooordhunt, setWooordhunt] = useState(false);
  const [editing, setEditing] = useState(false);
  /** Answers are sent one after another in the background, so the next card appears at once. */
  const sending = useRef<Promise<void>>(Promise.resolve());
  const open = useRef(true);
  const card = queue?.[0];

  const load = (): void => {
    void sending.current
      .then(() => server.queue())
      .then((cards) => { if (open.current) setQueue(cards); })
      .catch((e: unknown) => { if (open.current) onError(e); });
  };

  /** Runs after the answers before it. An outdated card means another device was faster: start from the server's list. */
  const send = (work: () => Promise<void>): void => {
    sending.current = sending.current.then(work).catch((e: unknown) => {
      if (!open.current) return;
      if (e instanceof ServerError && e.status === 409) return server.queue().then(setQueue).catch(onError);
      onError(e);
    });
  };

  useEffect(() => {
    load();
    return () => {
      open.current = false;
      stop();
    };
  }, []);

  useEffect(() => {
    if (!card) return;
    const first = card.audio[0]?.url;
    if (first && autoplay) void play(first);
    const next = queue?.[1]?.audio[0]?.url;
    if (next) preload(next).catch(() => {});
  }, [card?.id, card?.reps]);

  const answer = (grade: Grade): void => {
    if (!card || !revealed) return;
    haptic.tap();
    stop();
    setRevealed(false);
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
        const cards = await server.queue();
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
        <button class="icon" onClick={onClose} aria-label={t.close}><CloseIcon /></button>
        <progress max={answered.length + left || 1} value={answered.length} />
        <button class="icon" onClick={undo} disabled={answered.length === 0} aria-label={t.undo}><UndoIcon /></button>
      </nav>
      {queue === null && <p class="waiting">{t.loading}</p>}
      {queue?.length === 0 && (
        <section class="finished">
          <h1><span>{t.finished}</span></h1>
          <p>{t.finishedHint(answered.length)}</p>
          <button class="cta" onClick={onClose}>{t.home}</button>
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
          <SwipeCard key={`${card.id}-${card.reps}`} enabled={revealed} onSwipe={answer} onTap={() => setRevealed(true)}>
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
            <Front card={card} />
            {revealed && (wooordhunt && card.wooordhunt ? <WooordhuntView cardId={card.id} /> : <Answer card={card} />)}
          </SwipeCard>
          <footer>
            {revealed ? (
              <div class="grades">
                <button class="grade again" onClick={() => answer(AGAIN)}>
                  <b><AgainIcon />{t.again}</b>{interval(card.intervals[AGAIN - 1]!)}
                </button>
                <button class="grade remembered" onClick={() => answer(REMEMBERED)}>
                  <b><DoneIcon />{t.remembered}</b>{interval(card.intervals[REMEMBERED - 1]!)}
                </button>
              </div>
            ) : (
              <button class="cta" onClick={() => { haptic.tap(); setRevealed(true); }}>{t.show}</button>
            )}
          </footer>
        </>
      )}
    </main>
  );
}

interface SwipeProps {
  enabled: boolean;
  onSwipe: (grade: Grade) => void;
  onTap: () => void;
  children: preact.ComponentChildren;
}

/** Once the answer is shown: left is Again, right is Remembered, like the buttons. Before that a tap shows the answer. */
function SwipeCard({ enabled, onSwipe, onTap, children }: SwipeProps) {
  const [shift, setShift] = useState(0);
  const from = useRef<{ x: number; id: number } | null>(null);
  const end = (e: PointerEvent): void => {
    if (from.current?.id !== e.pointerId) return;
    from.current = null;
    if (e.type === "pointerup" && Math.abs(shift) >= SWIPE_PX) onSwipe(shift < 0 ? AGAIN : REMEMBERED);
    setShift(0);
  };
  return (
    <article
      class={`card ${enabled ? "open" : ""}`}
      style={shift ? { transform: `translateX(${shift}px) rotate(${shift / 40}deg)`, transition: "none" } : undefined}
      onClick={() => { if (!enabled) { haptic.tap(); onTap(); } }}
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
          {shift < 0 ? t.again : t.remembered}
        </span>
      )}
      <div class="scroll">{children}</div>
    </article>
  );
}
