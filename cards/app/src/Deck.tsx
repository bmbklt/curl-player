import { useEffect, useRef, useState } from "preact/hooks";
import type { DeckCard } from "../../server/src/api.ts";
import { DoneIcon } from "./icons.tsx";
import { haptic } from "./telegram.ts";

/** A shorter move of the finger is a tap. */
const TAP_PX = 8;
/** Dragged this far, or flicked this fast, the top card goes under the pile. */
const LEAVE_PX = 70;
const FLICK_PX_PER_MS = 0.3;
/** How the cards lie in the pile: tilt in degrees, and shift to the side and down in percent. Every place in it has its own. */
const LIE = [[8, 14, 3], [-9, -17, 4], [14, 27, 5], [-4, -7, 9], [-15, -28, 6], [5, 8, 11], [11, 21, 8]] as const;
/** How far, in card widths, the moving card comes out, and the pile gives way to the other side. */
const OUT = 0.95;
const ASIDE = 0.3;

const clamp = (value: number, min: number, max: number): number => Math.max(min, Math.min(max, value));
const mix = (from: number, to: number, part: number): number => from + (to - from) * part;
const mod = (n: number, size: number): number => ((n % size) + size) % size;

interface Props {
  cards: DeckCard[];
  /** Puts a tick on top of the deck. */
  done: boolean;
  /** A tap on the top card. */
  onOpen: (card: DeckCard) => void;
}

interface Touch {
  id: number;
  x: number;
  y: number;
  moved: boolean;
  last: { x: number; time: number };
  /** Of the finger, in pixels per millisecond. */
  speed: number;
}

const REST = { top: 0, part: 0, side: -1, y: 0, turn: 1 };

/** A pile of cards. The top one goes with the finger, to either side, and then under the pile. */
export function Deck({ cards, done, onOpen }: Props) {
  const faces = [...(done ? [null] : []), ...cards];
  const layers = clamp(faces.length, 3, LIE.length);
  /**
   * [top]: which card is on top. [part]: how much of its way under the pile it has gone; halfway it is out at the [side].
   * [y] and [turn]: how the finger holds it (a card held by its lower half turns the other way).
   */
  const [pile, setPile] = useState(REST);
  const [held, setHeld] = useState(false);
  const now = useRef(pile);
  const leaving = useRef(false);
  const box = useRef<HTMLDivElement>(null);
  const finger = useRef<Touch | null>(null);
  const frame = useRef(0);

  const show = (next: typeof pile): void => {
    now.current = next;
    setPile(next);
  };
  /** Ends a movement at once: the card is under the pile, or back on top. */
  const finish = (): void => {
    cancelAnimationFrame(frame.current);
    show({ ...REST, top: now.current.top + (leaving.current ? 1 : 0) });
    leaving.current = false;
  };
  useEffect(() => {
    leaving.current = false;
    show(REST);
    return () => cancelAnimationFrame(frame.current);
  }, [cards, done]);

  const width = (): number => box.current!.querySelector("div")!.offsetWidth;

  /** A spring that takes over the [speed] of the finger: ways per second. */
  const settle = (leaves: boolean, speed: number): void => {
    cancelAnimationFrame(frame.current);
    leaving.current = leaves;
    if (matchMedia("(prefers-reduced-motion: reduce)").matches) return finish();
    const target = leaves ? 1 : 0;
    const stiffness = leaves ? 90 : 220;
    const damping = 2 * Math.sqrt(stiffness) * (leaves ? 1 : 0.8);
    let velocity = speed;
    let before = performance.now();
    const step = (time: number): void => {
      let { part, y } = now.current;
      // Short steps keep the spring steady when frames are late.
      for (let left = clamp(time - before, 0, 64) / 1000; left > 0; left -= 0.004) {
        const dt = Math.min(left, 0.004);
        velocity += (stiffness * (target - part) - damping * velocity) * dt;
        part += velocity * dt;
        y -= y * 9 * dt;
      }
      before = time;
      if (Math.abs(target - part) < 0.004 && Math.abs(velocity) < 0.05) return finish();
      show({ ...now.current, part: Math.min(part, 1), y });
      frame.current = requestAnimationFrame(step);
    };
    frame.current = requestAnimationFrame(step);
  };

  const down = (e: PointerEvent): void => {
    if (!e.isPrimary || finger.current) return;
    finish(); // swiping quickly: the card before is under the pile already
    const { top, height } = box.current!.getBoundingClientRect();
    show({ ...now.current, turn: e.clientY > top + height / 2 + 20 ? -1 : 1 });
    finger.current = { id: e.pointerId, x: e.clientX, y: e.clientY, moved: false, last: { x: e.clientX, time: e.timeStamp }, speed: 0 };
    setHeld(true);
    box.current!.setPointerCapture(e.pointerId);
  };
  const move = (e: PointerEvent): void => {
    const touch = finger.current;
    if (touch?.id !== e.pointerId) return;
    const dx = e.clientX - touch.x;
    const passed = e.timeStamp - touch.last.time;
    if (passed > 0) {
      touch.speed = touch.speed * 0.4 + ((e.clientX - touch.last.x) / passed) * 0.6;
      touch.last = { x: e.clientX, time: e.timeStamp };
    }
    if (Math.abs(dx) > TAP_PX) touch.moved = true;
    if (!touch.moved) return;
    const pull = faces.length > 1 ? 1 : 0.25; // a single card only gives a little
    const out = clamp((Math.abs(dx) * pull) / (width() * OUT), 0, 1);
    // The card stays right under the finger until it is out: the way is a sine, see [come] below.
    show({ ...now.current, part: Math.asin(out) / Math.PI, side: Math.sign(dx) || -1, y: (e.clientY - touch.y) * 0.6 * pull });
  };
  const up = (e: PointerEvent): void => {
    const touch = finger.current;
    if (touch?.id !== e.pointerId) return;
    finger.current = null;
    setHeld(false);
    if (e.type === "pointerup" && !touch.moved) {
      const { left, right } = box.current!.getBoundingClientRect();
      const face = faces.length > 0 ? faces[mod(now.current.top, faces.length)] : null;
      if (face && Math.abs(e.clientX - (left + right) / 2) <= width() / 2) {
        haptic.tap();
        onOpen(face);
      }
      return;
    }
    const dx = e.clientX - touch.x;
    // A finger that has stopped no longer pushes.
    const speed = e.timeStamp - touch.last.time > 80 ? 0 : touch.speed * Math.sign(dx);
    const leaves = e.type === "pointerup" && faces.length > 1 && (speed > FLICK_PX_PER_MS || (Math.abs(dx) > LEAVE_PX && speed >= 0));
    if (leaves) haptic.select();
    settle(leaves, clamp((speed * 1000) / (width() * OUT * Math.PI), -4, leaves ? 4 : 0));
  };

  const { top, part, side, y, turn } = pile;
  const come = Math.sin(Math.PI * part);
  return (
    <div class={held ? "fan held" : "fan"} ref={box} aria-hidden="true" onPointerDown={down} onPointerMove={move} onPointerUp={up} onPointerCancel={up}>
      {Array.from({ length: layers }, (_, i) => {
        const place = top + i;
        const face = faces.length > 0 ? faces[mod(place, faces.length)] : undefined;
        const [tilt, x, sink] = LIE[mod(place, layers)]!;
        const moving = i === 0;
        const depth = moving ? part * (layers - 1) : i - part;
        // On top a card lies straight, in the pile askew; the pile draws together while a card goes around it.
        const eased = part * part * (3 - 2 * part);
        const askew = moving ? eased : clamp(depth, 0, 1) * (1 - 0.5 * come);
        const shift = moving ? side * OUT * come : -side * ASIDE * come;
        const angle = mix(-2, tilt, askew) + (moving ? side * turn * 13 * come : 0);
        const transform =
          `translate(${x * askew + shift * 100}%, ${sink * askew}%) translateY(${moving ? y + 10 * come : 0}px) ` +
          `rotate(${angle}deg) scale(${1 - 0.012 * depth})`;
        return (
          <div
            // The card that went under the pile is the lowest one from then on.
            key={mod(place, layers)} class={moving && part <= 0.5 ? "top" : ""}
            style={{ transform, zIndex: moving && part > 0.5 ? 0 : layers - i, "--shade": Math.min(0.12, depth * 0.022) }}
          >
            {face === null ? <span style={{ opacity: moving ? 1 : clamp(2 - depth, 0, 1) }}><DoneIcon /></span> : face && (
              // Only the top two can be read: scraps of letters between the cards would look like a mistake.
              <b lang={face.language} style={{ opacity: moving ? 1 : clamp(2 - depth, 0, 1) }}>{face.text}</b>
            )}
          </div>
        );
      })}
    </div>
  );
}
