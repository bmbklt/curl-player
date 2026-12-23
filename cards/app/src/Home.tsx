import type { Home } from "../../server/src/api.ts";
import { DoneIcon, SettingsIcon } from "./icons.tsx";
import { moment, t } from "./texts.ts";

interface Props {
  home: Home;
  onReview: () => void;
  onSettings: () => void;
}

export function HomeScreen({ home, onReview, onSettings }: Props) {
  const today = home.due + home.fresh;
  const title = home.total === 0 ? t.empty : today > 0 ? t.today(today) : t.done;
  const hint =
    home.total === 0 ? t.emptyHint
    : today > 0 ? null
    : home.nextDueAt ? t.doneHint(moment(home.nextDueAt))
    : t.noMore;
  const figures = [
    [home.due, t.due], [home.fresh, t.fresh], [home.reviewedToday, t.reviewed], [home.total, t.total],
  ] as const;
  return (
    <main class="home">
      <section class="hero">
        <button class="icon settings" onClick={onSettings} aria-label={t.settings}><SettingsIcon /></button>
        <h1><span>{title}</span></h1>
        {hint && <p>{hint}</p>}
        <div class="fan" aria-hidden="true">
          {today > 0
            ? home.peek.toReversed().map((word) => <div><b>{word}</b></div>)
            : <><div /><div /><div>{home.total > 0 && <DoneIcon />}</div></>}
        </div>
        {today > 0 && <button class="cta" onClick={onReview}>{t.review}</button>}
      </section>
      <dl class="figures">
        {figures.map(([value, label]) => <div><dd>{value}</dd><dt>{label}</dt></div>)}
      </dl>
    </main>
  );
}
