import { MAX_NEW_PER_DAY, MODES, type Settings, THEMES } from "../../server/src/api.ts";
import { CloseIcon } from "./icons.tsx";
import { haptic } from "./telegram.ts";
import { t } from "./texts.ts";

interface Props {
  settings: Settings;
  onChange: (changes: Partial<Settings>) => void;
  onClose: () => void;
}

export function SettingsScreen({ settings, onChange, onClose }: Props) {
  const change = (changes: Partial<Settings>): void => {
    haptic.select();
    onChange(changes);
  };
  const { newPerDay } = settings;
  return (
    <main class="settings-screen">
      <header>
        <h1><span>{t.settings}</span></h1>
        <button class="icon" onClick={onClose} aria-label={t.close}><CloseIcon /></button>
      </header>
      <div class="sheet">
        <h3>{t.theme}</h3>
        <div class="themes">
          {THEMES.map((theme) => (
            <button aria-pressed={settings.theme === theme} onClick={() => change({ theme })}>
              <span class="preview" data-theme={theme} aria-hidden="true"><b>word</b><i /></span>
              {t.themes[theme]}
            </button>
          ))}
        </div>
        <h3>{t.mode}</h3>
        <div class="segments">
          {MODES.map((mode) => (
            <button aria-pressed={settings.mode === mode} onClick={() => change({ mode })}>{t.modes[mode]}</button>
          ))}
        </div>
        <div class="row">
          <span>{t.newPerDay}</span>
          <span class="stepper">
            <button aria-label={t.less} disabled={newPerDay === 0} onClick={() => change({ newPerDay: Math.max(0, newPerDay - 5) })}>−</button>
            <output>{newPerDay}</output>
            <button aria-label={t.more} disabled={newPerDay === MAX_NEW_PER_DAY} onClick={() => change({ newPerDay: Math.min(MAX_NEW_PER_DAY, newPerDay + 5) })}>+</button>
          </span>
        </div>
        <label class="row">
          <span>{t.autoplay}</span>
          <input type="checkbox" role="switch" checked={settings.autoplay} onChange={(e) => change({ autoplay: e.currentTarget.checked })} />
        </label>
      </div>
    </main>
  );
}
