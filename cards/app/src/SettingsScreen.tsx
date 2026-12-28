import { DEFAULT_REMIND_AT, MAX_NEW_PER_DAY, MODES, PICTURE_STYLES, type Settings, THEMES } from "../../server/src/api.ts";
import { CloseIcon } from "./icons.tsx";
import { ResetToday } from "./ResetToday.tsx";
import { haptic } from "./telegram.ts";
import { t } from "./texts.ts";

const HOURS = Array.from({ length: 24 }, (_, hour) => hour);
const EVERY_FIVE = Array.from({ length: 12 }, (_, i) => i * 5);
const twoDigits = (n: number): string => String(n).padStart(2, "0");

/** 24-hour time as two lists: the browser's own time field follows the phone's language and may show AM/PM. */
function Clock({ value, onChange }: { value: number; onChange: (minutes: number) => void }) {
  const hour = Math.floor(value / 60);
  const minute = value % 60;
  const minutes = EVERY_FIVE.includes(minute) ? EVERY_FIVE : [...EVERY_FIVE, minute].sort((a, b) => a - b);
  return (
    <span class="clock" role="group" aria-label={t.reminderAt}>
      <select aria-label={t.hours} value={hour} onChange={(e) => onChange(Number(e.currentTarget.value) * 60 + minute)}>
        {HOURS.map((h) => <option value={h} selected={h === hour}>{twoDigits(h)}</option>)}
      </select>
      <b aria-hidden="true">:</b>
      <select aria-label={t.minutes} value={minute} onChange={(e) => onChange(hour * 60 + Number(e.currentTarget.value))}>
        {minutes.map((m) => <option value={m} selected={m === minute}>{twoDigits(m)}</option>)}
      </select>
    </span>
  );
}

interface Props {
  settings: Settings;
  reviewedToday: number;
  onChange: (changes: Partial<Settings>) => void;
  onReset: () => void;
  onClose: () => void;
}

export function SettingsScreen({ settings, reviewedToday, onChange, onReset, onClose }: Props) {
  const change = (changes: Partial<Settings>): void => {
    haptic.select();
    onChange(changes);
  };
  const { newPerDay, remindAt } = settings;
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
        <h3>{t.pictures}</h3>
        <div class="segments even">
          {PICTURE_STYLES.map((style) => (
            <button aria-pressed={settings.pictures === style} onClick={() => change({ pictures: style })}>{t.pictureStyles[style]}</button>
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
        {(["recall", "typing"] as const).map((task) => (
          <label class="row">
            <span>{t[`${task}Task`]}</span>
            <input type="checkbox" role="switch" checked={settings[task]} onChange={(e) => change({ [task]: e.currentTarget.checked })} />
          </label>
        ))}
        <label class="row">
          <span>{t.autoplay}</span>
          <input type="checkbox" role="switch" checked={settings.autoplay} onChange={(e) => change({ autoplay: e.currentTarget.checked })} />
        </label>
        <label class="row">
          <span>{t.reminder}</span>
          <input type="checkbox" role="switch" checked={remindAt !== null} onChange={(e) => change({ remindAt: e.currentTarget.checked ? DEFAULT_REMIND_AT : null })} />
        </label>
        {remindAt !== null && (
          <div class="row">
            <span>{t.reminderAt}</span>
            <Clock value={remindAt} onChange={(minutes) => change({ remindAt: minutes })} />
          </div>
        )}
        {reviewedToday > 0 && <div class="row"><ResetToday answers={reviewedToday} onReset={onReset} /></div>}
      </div>
    </main>
  );
}
