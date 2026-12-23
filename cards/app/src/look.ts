import { MODES, type Settings, THEMES } from "../../server/src/api.ts";
import { setColors, telegramIsDark } from "./telegram.ts";

type Look = Pick<Settings, "theme" | "mode">;
const KEY = "look";
let current: Look = { theme: "sky", mode: "auto" };

function paint(): void {
  const root = document.documentElement;
  root.dataset.theme = current.theme;
  root.toggleAttribute("data-dark", current.mode === "auto" ? telegramIsDark() : current.mode === "dark");
  setColors(getComputedStyle(root).getPropertyValue("--field").trim());
}

/** Shows the last used look at once; the server's copy follows with the first answer. */
export function restoreLook(): void {
  try {
    const [theme, mode] = (localStorage.getItem(KEY) ?? "").split(" ");
    current = {
      theme: THEMES.find((name) => name === theme) ?? current.theme,
      mode: MODES.find((name) => name === mode) ?? current.mode,
    };
  } catch {
    // Storage is off: start with the default.
  }
  paint();
}

export function setLook(look: Look): void {
  current = look;
  paint();
  try {
    localStorage.setItem(KEY, `${look.theme} ${look.mode}`);
  } catch {
    // Only means a short flash of the default look next time.
  }
}

export const refreshLook = paint;
