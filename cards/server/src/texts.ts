/** "1 слово, 2 слова, 5 слов" */
const plural = (n: number, one: string, few: string, many: string): string =>
  `${n} ${({ one, few } as Record<string, string>)[new Intl.PluralRules("ru").select(n)] ?? many}`;

interface Stats {
  total: number;
  today: number;
  reviewedToday: number;
  streak: number;
}

/** Bot texts. Russian for Russian Telegram, English for everyone else. */
const ru = {
  welcome: (devices: number) =>
    devices > 0
      ? "Привет! Сюда попадают слова, которые вы сохраняете в Curl Player."
      : "Привет! Сюда попадают слова, которые вы сохраняете в Curl Player.\n\n" +
        "Чтобы подключить плеер: Настройки → Изучение языка → Telegram → Подключить. " +
        "Появится код из 6 цифр, отправьте его мне.",
  notAllowed: (id: number) => `Это личный бот. Ваш Telegram ID: <code>${id}</code>`,
  linked: (device: string) => `Подключено: <b>${device}</b>. Новые слова будут сохраняться сюда.`,
  badCode: "Не нашёл такой код. Он действует 10 минут, попробуйте получить новый в плеере.",
  codeHelp: "Отправьте 6 цифр, которые показывает плеер.",
  noDevices: "Нет подключённых плееров.",
  devices: "Подключённые плееры. Нажмите, чтобы отключить:",
  removed: "Отключено",
  stats: ({ total, today, reviewedToday, streak }: Stats) =>
    `Слов сохранено: <b>${total}</b>\nНа сегодня: <b>${today}</b>\nОтветов сегодня: <b>${reviewedToday}</b>\nДней подряд: <b>${streak}</b>`,
  reminder: (words: number, from: string, streak: number) =>
    `${plural(words, "слово", "слова", "слов")} на сегодня${from && ` · ${from}`}` +
    (streak > 1 ? `\nВы занимаетесь ${plural(streak, "день", "дня", "дней")} подряд.` : ""),
  open: "Открыть карточки",
  commands: { devices: "Подключённые плееры", stats: "Слова и дни подряд" },
};

const en: typeof ru = {
  welcome: (devices) =>
    devices > 0
      ? "Hi! Words you save in Curl Player land here."
      : "Hi! Words you save in Curl Player land here.\n\n" +
        "To connect a player: Settings → Language learning → Telegram → Connect. " +
        "It shows a 6-digit code: send it to me.",
  notAllowed: (id) => `This is a private bot. Your Telegram ID: <code>${id}</code>`,
  linked: (device) => `Connected: <b>${device}</b>. New words will be saved here.`,
  badCode: "I don't know that code. Codes last 10 minutes: get a new one in the player.",
  codeHelp: "Send me the 6 digits the player shows.",
  noDevices: "No players connected.",
  devices: "Connected players. Tap one to disconnect it:",
  removed: "Disconnected",
  stats: ({ total, today, reviewedToday, streak }) =>
    `Words saved: <b>${total}</b>\nFor today: <b>${today}</b>\nAnswers today: <b>${reviewedToday}</b>\nDays in a row: <b>${streak}</b>`,
  reminder: (words, from, streak) =>
    `${words} ${words === 1 ? "word" : "words"} for today${from && ` · ${from}`}` +
    (streak > 1 ? `\n${streak} days in a row so far.` : ""),
  open: "Open cards",
  commands: { devices: "Connected players", stats: "Words and days in a row" },
};

export type Texts = typeof ru;
export const texts = (language: string | undefined): Texts => (language?.startsWith("ru") ? ru : en);

/** For Telegram's HTML messages. */
export const escapeHtml = (text: string): string =>
  text.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;");
