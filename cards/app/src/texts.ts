import { language } from "./telegram.ts";

const plural = (n: number, one: string, few: string, many: string): string =>
  ({ one, few } as Record<string, string>)[new Intl.PluralRules("ru").select(n)] ?? many;

const ru = {
  today: (n: number) => `${n} ${plural(n, "слово", "слова", "слов")} на\u00a0сегодня`,
  done: "На сегодня всё",
  doneHint: (when: string) => `Следующее повторение ${when}`,
  empty: "Пока нет слов",
  emptyHint: "Сохраните слово в Curl Player или добавьте его сами.",
  noMore: "Новые слова на сегодня закончились. Их число меняется в настройках.",
  review: "Повторять",
  due: "повторить",
  fresh: "новых",
  streak: (n: number) => `${plural(n, "день", "дня", "дней")} подряд`,
  total: "всего слов",
  settings: "Настройки",
  reset: {
    open: "Начать сегодня заново", confirm: "Сбросить",
    question: (n: number) =>
      `Сбросить ${n} ${plural(n, "сегодняшний ответ", "сегодняшних ответа", "сегодняшних ответов")}? Слова вернутся в повторение, прогресс за прошлые дни останется. Отменить сброс нельзя.`,
  },
  close: "Закрыть",
  undo: "Отменить ответ",
  show: "Показать ответ",
  forgot: "Не помню",
  remembered: "Помню",
  edit: {
    open: "Исправить карточку", translation: "Перевод", commas: "через запятую", sentence: "Перевод фразы",
    transcription: "Как читается", save: "Сохранить", cancel: "Отмена",
    failed: "Не сохранилось. Проверьте интернет и попробуйте ещё раз.",
  },
  picture: {
    title: "Картинка к ответу", draw: "Нарисовать", another: "Другая", remove: "Убрать", drawing: "Рисую…",
    idea: "Своя идея", optional: "можно не заполнять", example: "Например: учитель ставит галочку",
    failed: "Не получилось нарисовать. Попробуйте ещё раз.",
    limit: "На сегодня бесплатные картинки закончились. Завтра можно продолжить.",
  },
  listen: (label: string | null) => ["Послушать", label].filter(Boolean).join(" "),
  practice: {
    recall: "Вспомните слово", type: "Напишите слово", hint: "Подсказка", check: "Проверить",
    right: "Верно!", close: "Почти верно", wrong: "Неверно", youWrote: "Вы написали:",
  },
  tags: { title: "Тэги", add: "Новый тэг", remove: (tag: string) => `Убрать тэг ${tag}` },
  newWord: "новое",
  finished: "Готово!",
  finishedHint: (n: number) => `${n} ${plural(n, "ответ", "ответа", "ответов")} за этот подход`,
  home: "На главную",
  theme: "Оформление",
  themes: { sky: "Небо", lesson: "Урок", city: "Город" },
  mode: "Тема",
  modes: { auto: "Как в Telegram", light: "Светлая", dark: "Тёмная" },
  pictures: "Стиль новых картинок",
  pictureStyles: { flat: "Рисунок", clay: "3D", film: "Кино" },
  newPerDay: "Новых слов в день",
  less: "Меньше",
  more: "Больше",
  recallTask: "Вспоминать слово по переводу",
  typingTask: "Писать слово по переводу",
  autoplay: "Сразу произносить слово",
  all: "Все",
  reminder: "Напоминать в Telegram",
  reminderAt: "Время напоминания",
  hours: "Часы",
  minutes: "Минуты",
  words: {
    title: "Слова", search: "Слово или перевод", nothing: "Ничего не нашлось", back: "К списку", now: "пора повторить",
    paused: "на паузе", pause: "На паузу", resume: "Снять с паузы", relearn: "Учить снова", delete: "Удалить", deleteQuestion: "Удалить это слово насовсем?",
  },
  add: {
    open: "Добавить слово", short: "Слово", this: (term: string) => `Добавить «${term}»`, title: "Новое слово", word: "Слово или выражение", sentence: "Фраза с этим словом",
    optional: "можно не заполнять", searching: "Ищу в словаре…", notFound: "В словаре не нашлось. Напишите перевод сами.",
    example: "Пример из словаря", another: "Другой пример", save: "Добавить", saving: "Добавляю…", exists: "Это слово уже есть.", show: "Открыть",
  },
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
};

const en: typeof ru = {
  today: (n) => `${n} ${n === 1 ? "word" : "words"} for today`,
  done: "All done for today",
  doneHint: (when) => `Next review ${when}`,
  empty: "No words yet",
  emptyHint: "Save a word in Curl Player or add one yourself.",
  noMore: "No more new words today. You can change how many in the settings.",
  review: "Review",
  due: "to review",
  fresh: "new",
  streak: (n) => `${n === 1 ? "day" : "days"} in a row`,
  total: "words in all",
  settings: "Settings",
  reset: {
    open: "Start today over", confirm: "Reset",
    question: (n) => `Reset ${n === 1 ? "today's answer" : `today's ${n} answers`}? The words come back for review, and progress from earlier days stays. You can't undo this.`,
  },
  close: "Close",
  undo: "Undo answer",
  show: "Show answer",
  forgot: "Forgot",
  remembered: "Got it",
  edit: {
    open: "Correct the card", translation: "Translation", commas: "separated by commas", sentence: "Translation of the line",
    transcription: "How it sounds", save: "Save", cancel: "Cancel",
    failed: "Not saved. Check your connection and try again.",
  },
  picture: {
    title: "Picture for the answer", draw: "Draw", another: "Another one", remove: "Remove", drawing: "Drawing…",
    idea: "Your own idea", optional: "optional", example: "For example: a teacher ticks an answer",
    failed: "The drawing didn't work. Try again.",
    limit: "No more free pictures today. You can go on tomorrow.",
  },
  listen: (label) => ["Listen", label].filter(Boolean).join(" "),
  practice: {
    recall: "Remember the word", type: "Type the word", hint: "Hint", check: "Check",
    right: "Correct!", close: "Almost", wrong: "Not quite", youWrote: "You typed:",
  },
  tags: { title: "Tags", add: "New tag", remove: (tag) => `Remove tag ${tag}` },
  newWord: "new",
  finished: "Done!",
  finishedHint: (n) => `${n} ${n === 1 ? "answer" : "answers"} this time`,
  home: "Home",
  theme: "Style",
  themes: { sky: "Sky", lesson: "Lesson", city: "City" },
  mode: "Colours",
  modes: { auto: "Same as Telegram", light: "Light", dark: "Dark" },
  pictures: "Style of new pictures",
  pictureStyles: { flat: "Drawing", clay: "3D", film: "Film" },
  newPerDay: "New words per day",
  less: "Fewer",
  more: "More",
  recallTask: "Remember words from their translation",
  typingTask: "Type words from their translation",
  autoplay: "Say the word right away",
  all: "All",
  reminder: "Remind me in Telegram",
  reminderAt: "Reminder time",
  hours: "Hours",
  minutes: "Minutes",
  words: {
    title: "Words", search: "Word or translation", nothing: "Nothing found", back: "Back to the list", now: "to review now",
    paused: "paused", pause: "Pause", resume: "Resume", relearn: "Learn again", delete: "Delete", deleteQuestion: "Delete this word for good?",
  },
  add: {
    open: "Add a word", short: "Word", this: (term) => `Add “${term}”`, title: "New word", word: "Word or phrase", sentence: "A line with this word",
    optional: "optional", searching: "Looking it up…", notFound: "Not in the dictionary. Type the translation yourself.",
    example: "Example from the dictionary", another: "Another example", save: "Add", saving: "Adding…", exists: "You already have this word.", show: "Open",
  },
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
};

export const isRussian = language.startsWith("ru");
export const t = isRussian ? ru : en;

/** "английский". */
export const languageName = (code: string): string =>
  new Intl.DisplayNames(isRussian ? "ru" : "en", { type: "language" }).of(code) ?? code;

/** "сегодня в 18:40", "завтра", "28 декабря". */
export function moment(at: number): string {
  const locale = isRussian ? "ru" : "en";
  const midnight = (time: number): number => new Date(time).setHours(0, 0, 0, 0);
  const days = Math.round((midnight(at) - midnight(Date.now())) / 86_400_000);
  if (days <= 0) {
    const time = new Date(at).toLocaleTimeString(locale, { hour: "2-digit", minute: "2-digit", hourCycle: "h23" });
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
