import { useEffect, useState } from "preact/hooks";
import type { Filter, Home } from "../../server/src/api.ts";
import { Deck } from "./Deck.tsx";
import { AddIcon, SettingsIcon, WordsIcon } from "./icons.tsx";
import { ResetToday } from "./ResetToday.tsx";
import { server } from "./server.ts";
import { haptic } from "./telegram.ts";
import { moment, t } from "./texts.ts";

interface Props {
  home: Home;
  filter: Filter | null;
  onFilter: (filter: Filter | null) => void;
  /** Begins with the given card, or with the one whose turn it is. */
  onReview: (first: number | null) => void;
  onWords: () => void;
  onAdd: () => void;
  onSettings: () => void;
  onReset: () => void;
  onError: (error: unknown) => void;
}

/** What there is to review now from [filter], or from everywhere. */
export function counts(home: Home, filter: Filter | null): { due: number; fresh: number } {
  if (!filter) return home;
  if (filter.tag) {
    const { due, fresh } = home.tags.find(({ tag }) => tag === filter.tag) ?? { due: 0, fresh: 0 };
    return { due, fresh: Math.min(home.newLeft, fresh) };
  }
  const groups = home.groups.filter((g) => g.source === filter.source && (!filter.episode || g.episode === filter.episode));
  const sum = (key: "due" | "fresh"): number => groups.reduce((n, group) => n + group[key], 0);
  return { due: sum("due"), fresh: Math.min(home.newLeft, sum("fresh")) };
}

export function HomeScreen({ home, filter, onFilter, onReview, onWords, onAdd, onSettings, onReset, onError }: Props) {
  const [deck, setDeck] = useState(home.deck);
  useEffect(() => {
    if (!filter) return setDeck(home.deck);
    let current = true;
    server.deck(filter).then((cards) => { if (current) setDeck(cards); }, (e) => { if (current) onError(e); });
    return () => { current = false; };
  }, [home, filter]);
  const { due, fresh } = counts(home, filter);
  const today = due + fresh;
  const title = home.total === 0 ? t.empty : today > 0 ? t.today(today) : t.done;
  const hint =
    home.total === 0 ? t.emptyHint
    : today > 0 ? null
    : home.nextDueAt ? t.doneHint(moment(home.nextDueAt))
    : t.noMore;
  const figures = [[due, t.due], [fresh, t.fresh], [home.streak, t.streak(home.streak)], [home.total, t.total]] as const;
  return (
    <main class="home">
      <section class="hero">
        <div class="menu">
          <button class="icon" onClick={onWords} aria-label={t.words.title}><WordsIcon /></button>
          <button class="icon" onClick={onSettings} aria-label={t.settings}><SettingsIcon /></button>
        </div>
        <h1><span>{title}</span></h1>
        {hint && <p>{hint}</p>}
        <Filters home={home} filter={filter} onFilter={onFilter} />
        <Deck cards={deck} done={today === 0 && home.total > 0} onOpen={({ id }) => onReview(id)} />
        {today > 0 && (
          <div class="start">
            <button class="cta" onClick={() => onReview(null)}>{t.review}</button>
            <button class="add" onClick={onAdd} aria-label={t.add.open}><AddIcon />{t.add.short}</button>
          </div>
        )}
        {today === 0 && <button class="cta add-word" onClick={onAdd}><AddIcon />{t.add.open}</button>}
        {today === 0 && home.reviewedToday > 0 && <ResetToday answers={home.reviewedToday} onReset={onReset} />}
      </section>
      <dl class="figures">
        {figures.map(([value, label]) => <div><dd>{value}</dd><dt>{label}</dt></div>)}
      </dl>
    </main>
  );
}

/** Shows, the episodes of the chosen one, and tags. Hidden while there is nothing to choose between. */
function Filters({ home, filter, onFilter }: Pick<Props, "home" | "filter" | "onFilter">) {
  const groups = home.groups.filter((group) => group.source && (group.due > 0 || home.newLeft > 0));
  const shows = [...new Set(groups.map((group) => group.source!))];
  const show = filter?.source ?? (shows.length === 1 ? shows[0] : undefined);
  const episodes = groups.filter((group) => group.source === show && group.episode).map((group) => group.episode!);
  const tags = home.tags.filter((tag) => tag.due > 0 || home.newLeft > 0);
  const chip = (label: string, value: Filter | null, on: boolean) => {
    const { due, fresh } = counts(home, value);
    return (
      <button class="chip" aria-pressed={on} onClick={() => { haptic.select(); onFilter(on ? null : value); }}>
        {label} <small>{due + fresh}</small>
      </button>
    );
  };
  return (
    <div class="filters">
      {shows.length > 1 && (
        <div>{chip(t.all, null, !filter)}{shows.map((source) => chip(source, { source }, filter?.source === source))}</div>
      )}
      {show && episodes.length > 1 && (
        <div>{episodes.map((episode) => chip(episode, { source: show, episode }, filter?.episode === episode))}</div>
      )}
      {tags.length > 0 && <div>{tags.map(({ tag }) => chip(`#${tag}`, { tag }, filter?.tag === tag))}</div>}
    </div>
  );
}
