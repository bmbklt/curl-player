import "./fonts.css";
import "./styles.css";
import "./themes.css";
import { render } from "preact";
import { useEffect, useRef, useState } from "preact/hooks";
import type { Filter, Home, Settings } from "../../server/src/api.ts";
import { counts, HomeScreen } from "./Home.tsx";
import { refreshLook, restoreLook, setLook } from "./look.ts";
import { ReviewScreen } from "./Review.tsx";
import { server, ServerError } from "./server.ts";
import { SettingsScreen } from "./SettingsScreen.tsx";
import { haptic, initData, onBack, start } from "./telegram.ts";
import { isRussian, t } from "./texts.ts";
import { WordsScreen } from "./WordsScreen.tsx";

type Screen = "home" | "review" | "words" | "add" | "settings";

function App() {
  const [home, setHome] = useState<Home | null>(null);
  const [screen, setScreen] = useState<Screen>("home");
  const [filter, setFilter] = useState<Filter | null>(null);
  const [first, setFirst] = useState<number | null>(null);
  const [problem, setProblem] = useState<"offline" | "locked" | null>(initData ? null : "locked");
  const saving = useRef<Promise<void>>(Promise.resolve());

  const fail = (error: unknown): void => {
    haptic.error();
    setProblem(error instanceof ServerError && error.status === 401 ? "locked" : "offline");
  };
  const load = (): void => {
    setProblem(null);
    server.home().then((loaded) => {
      setHome(loaded);
      // Nothing left from the chosen show: back to all words.
      setFilter((chosen) => {
        const { due, fresh } = counts(loaded, chosen);
        return due + fresh > 0 ? chosen : null;
      });
      setLook(loaded.settings);
    }, fail);
  };
  const goHome = (after: Promise<void> = Promise.resolve()): void => {
    setScreen("home");
    void after.then(load);
  };
  const change = (changes: Partial<Settings>): void => {
    const settings = { ...home!.settings, ...changes };
    setHome({ ...home!, settings });
    setLook(settings);
    saving.current = saving.current.then(() => server.settings(changes)).then(() => {}, fail);
  };
  /** The counts depend on the settings, so they are read again after the last change is saved. */
  const closeSettings = (): void => goHome(saving.current);

  const resetToday = (): void => goHome(saving.current.then(() => server.resetToday()).then(haptic.success, fail));

  useEffect(() => { if (initData) load(); }, []);
  useEffect(() => {
    if (screen === "settings") return onBack(closeSettings); // the other screens do this themselves
  }, [screen]);

  if (problem) {
    return (
      <main class="problem">
        <h1><span>{t[problem]}</span></h1>
        <p>{problem === "locked" ? t.lockedHint : t.offlineHint}</p>
        {problem === "offline" && <button class="cta" onClick={() => goHome()}>{t.retry}</button>}
      </main>
    );
  }
  if (!home) return <main class="problem"><p>{t.loading}</p></main>;
  if (screen === "review") return <ReviewScreen autoplay={home.settings.autoplay} filter={filter} first={first} onClose={goHome} onError={fail} />;
  if (screen === "settings") return <SettingsScreen settings={home.settings} reviewedToday={home.reviewedToday} onChange={change} onReset={resetToday} onClose={closeSettings} />;
  if (screen === "words" || screen === "add") return <WordsScreen startAdding={screen === "add"} onClose={() => goHome()} onError={fail} />;
  return (
    <HomeScreen
      home={home} filter={filter} onFilter={setFilter}
      onReview={(card) => { setFirst(card); setScreen("review"); }} onWords={() => setScreen("words")} onAdd={() => setScreen("add")} onSettings={() => setScreen("settings")} onReset={resetToday} onError={fail}
    />
  );
}

document.documentElement.lang = isRussian ? "ru" : "en";
restoreLook();
start(refreshLook);
render(<App />, document.getElementById("app")!);
