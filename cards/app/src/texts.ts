import { language } from "./telegram.ts";

const plural = (n: number, one: string, few: string, many: string): string =>
  ({ one, few } as Record<string, string>)[new Intl.PluralRules("ru").select(n)] ?? many;

const ru = {
  today: (n: number) => `${n} ${plural(n, "слово", "слова", "слов")} на\u00a0сегодня`,
  done: "На сегодня всё",
  doneHint: (when: string) => `Следующее повторение ${when}`,
  empty: "Пока нет слов",
  emptyHint: "Сохраните слово в Curl Player, и оно появится здесь.",
  noMore: "Новые слова на сегодня закончились. Их число меняется в настройках.",
  review: "Повторять",
  due: "повторить",
  fresh: "новых",
  reviewed: "ответов сегодня",
  total: "всего слов",
  settings: "Настройки",
  close: "Закрыть",
  undo: "Отменить ответ",
  show: "Показать ответ",
  again: "Снова",
  remembered: "Помню",
  edit: {
    open: "Исправить карточку", translation: "Перевод", commas: "через запятую", sentence: "Перевод фразы",
    transcription: "Как читается", save: "Сохранить", cancel: "Отмена",
    failed: "Не сохранилось. Проверьте интернет и попробуйте ещё раз.",
  },
  newWord: "новое",
  finished: "Готово!",
  finishedHint: (n: number) => `${n} ${plural(n, "ответ", "ответа", "ответов")} за этот подход`,
  home: "На главную",
  theme: "Оформление",
  themes: { sky: "Небо", lesson: "Урок", city: "Город" },
  mode: "Тема",
  modes: { auto: "Как в Telegram", light: "Светлая", dark: "Тёмная" },
  newPerDay: "Новых слов в день",
  less: "Меньше",
  more: "Больше",
  autoplay: "Сразу произносить слово",
  offline: "Нет связи с сервером",
  offlineHint: "Последний ответ мог не сохраниться. Проверьте интернет и попробуйте ещё раз.",
  retry: "Ещё раз",
  locked: "Откройте приложение из чата с ботом",
  lockedHint: "Вход действует сутки. Закройте это окно и откройте карточки заново.",
  loading: "Загрузка…",
  wooordhunt: {
    missing: "На Wooordhunt нет этого слова",
    unavailable: "Wooordhunt сейчас не отвечает",
    phrases: "Словосочетания", examples: "Примеры", phrasalVerbs: "Фразовые глаголы",
    more: (n: number) => `Ещё ${n}`, open: "Открыть на wooordhunt.ru", us: "амер.", uk: "брит.",
    rank: (n: number) => `${n.toLocaleString("ru")}-е по частоте`,
  },
  units: { min: "мин", hour: "ч", day: "дн", month: "мес", year: "г" },
};

const en: typeof ru = {
  today: (n) => `${n} ${n === 1 ? "word" : "words"} for today`,
  done: "All done for today",
  doneHint: (when) => `Next review ${when}`,
  empty: "No words yet",
  emptyHint: "Save a word in Curl Player and it will show up here.",
  noMore: "No more new words today. You can change how many in the settings.",
  review: "Review",
  due: "to review",
  fresh: "new",
  reviewed: "answers today",
  total: "words in all",
  settings: "Settings",
  close: "Close",
  undo: "Undo answer",
  show: "Show answer",
  again: "Again",
  remembered: "Got it",
  edit: {
    open: "Correct the card", translation: "Translation", commas: "separated by commas", sentence: "Translation of the line",
    transcription: "How it sounds", save: "Save", cancel: "Cancel",
    failed: "Not saved. Check your connection and try again.",
  },
  newWord: "new",
  finished: "Done!",
  finishedHint: (n) => `${n} ${n === 1 ? "answer" : "answers"} this time`,
  home: "Home",
  theme: "Style",
  themes: { sky: "Sky", lesson: "Lesson", city: "City" },
  mode: "Colours",
  modes: { auto: "Same as Telegram", light: "Light", dark: "Dark" },
  newPerDay: "New words per day",
  less: "Fewer",
  more: "More",
  autoplay: "Say the word right away",
  offline: "Can't reach the server",
  offlineHint: "The last answer may not be saved. Check your connection and try again.",
  retry: "Try again",
  locked: "Open the app from the chat with the bot",
  lockedHint: "A login lasts one day. Close this window and open the cards again.",
  loading: "Loading…",
  wooordhunt: {
    missing: "Wooordhunt doesn't have this word",
    unavailable: "Wooordhunt isn't answering right now",
    phrases: "Phrases", examples: "Examples", phrasalVerbs: "Phrasal verbs",
    more: (n) => `${n} more`, open: "Open on wooordhunt.ru", us: "US", uk: "UK",
    rank: (n) => `no. ${n.toLocaleString("en")} by frequency`,
  },
  units: { min: "min", hour: "h", day: "d", month: "mo", year: "y" },
};

export const isRussian = language.startsWith("ru");
export const t = isRussian ? ru : en;

/** "10 мин", "3 дн": how long until a card comes back. */
export function interval(ms: number): string {
  const minutes = Math.max(1, Math.round(ms / 60_000));
  const days = ms / 86_400_000;
  if (minutes < 60) return `${minutes} ${t.units.min}`;
  if (days < 1) return `${Math.round(minutes / 60)} ${t.units.hour}`;
  if (days < 30.5) return `${Math.round(days)} ${t.units.day}`;
  if (days < 365) return `${Math.round(days / 30.4)} ${t.units.month}`;
  return `${(days / 365).toFixed(1).replace(".0", "").replace(".", isRussian ? "," : ".")} ${t.units.year}`;
}

/** "сегодня в 18:40", "завтра", "28 декабря". */
export function moment(at: number): string {
  const locale = isRussian ? "ru" : "en";
  const midnight = (time: number): number => new Date(time).setHours(0, 0, 0, 0);
  const days = Math.round((midnight(at) - midnight(Date.now())) / 86_400_000);
  if (days <= 0) {
    const time = new Date(at).toLocaleTimeString(locale, { hour: "2-digit", minute: "2-digit" });
    return isRussian ? `сегодня в ${time}` : `today at ${time}`;
  }
  if (days === 1) return new Intl.RelativeTimeFormat(locale, { numeric: "auto" }).format(1, "day");
  const date = new Date(at).toLocaleDateString(locale, { day: "numeric", month: "long" });
  return isRussian ? date : `on ${date}`;
}

export function position(ms: number): string {
  const seconds = Math.floor(ms / 1000);
  const two = (n: number): string => String(n).padStart(2, "0");
  const hours = Math.floor(seconds / 3600);
  return `${hours ? `${hours}:${two(Math.floor(seconds / 60) % 60)}` : Math.floor(seconds / 60)}:${two(seconds % 60)}`;
}
