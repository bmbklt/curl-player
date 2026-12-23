/** The parts of Telegram's Mini App script this app uses. Methods newer than the user's Telegram are skipped. */
interface WebApp {
  initData: string;
  initDataUnsafe: { user?: { language_code?: string } };
  colorScheme: "light" | "dark";
  isVersionAtLeast(version: string): boolean;
  ready(): void;
  expand(): void;
  disableVerticalSwipes(): void;
  setHeaderColor(color: string): void;
  setBackgroundColor(color: string): void;
  openLink(url: string): void;
  onEvent(event: "themeChanged", handler: () => void): void;
  BackButton: { show(): void; hide(): void; onClick(handler: () => void): void; offClick(handler: () => void): void };
  HapticFeedback: {
    impactOccurred(style: "light" | "medium"): void;
    notificationOccurred(type: "success" | "error"): void;
    selectionChanged(): void;
  };
}

const app = (globalThis as { Telegram?: { WebApp?: WebApp } }).Telegram?.WebApp;
const since = (version: string): WebApp | null => (app?.isVersionAtLeast(version) ? app : null);

export const initData = app?.initData ?? "";
export const language = app?.initDataUnsafe.user?.language_code ?? navigator.language;
export const telegramIsDark = (): boolean =>
  app?.initData ? app.colorScheme === "dark" : matchMedia("(prefers-color-scheme: dark)").matches;

export function start(onThemeChanged: () => void): void {
  app?.ready();
  app?.expand();
  since("7.7")?.disableVerticalSwipes(); // swiping cards must not close the app
  app?.onEvent("themeChanged", onThemeChanged);
}

export function setColors(color: string): void {
  since("6.9")?.setHeaderColor(color);
  since("6.1")?.setBackgroundColor(color);
}

/** Telegram's own back button; returns a function that takes it away. */
export function onBack(handler: () => void): () => void {
  const button = since("6.1")?.BackButton;
  button?.onClick(handler);
  button?.show();
  return () => {
    button?.offClick(handler);
    button?.hide();
  };
}

export const haptic = {
  tap: () => since("6.1")?.HapticFeedback.impactOccurred("light"),
  select: () => since("6.1")?.HapticFeedback.selectionChanged(),
  success: () => since("6.1")?.HapticFeedback.notificationOccurred("success"),
  error: () => since("6.1")?.HapticFeedback.notificationOccurred("error"),
};

export function openLink(url: string): void {
  if (app?.initData) app.openLink(url);
  else window.open(url, "_blank", "noopener");
}
