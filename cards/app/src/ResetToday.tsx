import { useState } from "preact/hooks";
import { AgainIcon } from "./icons.tsx";
import { haptic } from "./telegram.ts";
import { t } from "./texts.ts";

/** Takes back today's answers, after asking: it can't be undone. */
export function ResetToday({ answers, onReset }: { answers: number; onReset: () => void }) {
  const [asking, setAsking] = useState(false);
  const ask = (open: boolean) => () => { haptic.select(); setAsking(open); };
  if (!asking) return <button class="chip reset" onClick={ask(true)}><AgainIcon />{t.reset.open}</button>;
  return (
    <div class="reset" role="group" aria-label={t.reset.open}>
      <p>{t.reset.question(answers)}</p>
      <div class="grades">
        <button class="chip" onClick={ask(false)}>{t.edit.cancel}</button>
        <button class="grade again" onClick={onReset}><b>{t.reset.confirm}</b></button>
      </div>
    </div>
  );
}
