import "./fonts.css";
import "./styles.css";
import "./themes.css";
import { render } from "preact";
import { useEffect, useRef, useState } from "preact/hooks";
import type { Home, Settings } from "../../server/src/api.ts";
import { HomeScreen } from "./Home.tsx";
import { refreshLook, restoreLook, setLook } from "./look.ts";
import { ReviewScreen } from "./Review.tsx";
import { server, ServerError } from "./server.ts";
import { SettingsScreen } from "./SettingsScreen.tsx";
import { haptic, initData, onBack, start } from "./telegram.ts";
import { isRussian, t } from "./texts.ts";

type Screen = "home" | "review" | "settings";

function App() {
  const [home, setHome] = useState<Home | null>(null);
  const [screen, setScreen] = useState<Screen>("home");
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
      setLook(loaded.settings);
    }, fail);
  };
  const goHome = (): void => {
    setScreen("home");
    load();
  };
  const change = (changes: Partial<Settings>): void => {
    const settings = { ...home!.settings, ...changes };
    setHome({ ...home!, settings });
    setLook(settings);
    saving.current = saving.current.then(() => server.settings(changes)).then(() => {}, fail);
  };
  /** The counts depend on the settings, so they are read again after the last change is saved. */
  const closeSettings = (): void => {
    setScreen("home");
    void saving.current.then(load);
  };

  useEffect(() => { if (initData) load(); }, []);
  useEffect(() => {
    if (screen !== "home") return onBack(screen === "settings" ? closeSettings : goHome);
  }, [screen]);

  if (problem) {
    return (
      <main class="problem">
        <h1><span>{t[problem]}</span></h1>
        <p>{problem === "locked" ? t.lockedHint : t.offlineHint}</p>
        {problem === "offline" && <button class="cta" onClick={goHome}>{t.retry}</button>}
      </main>
    );
  }
  if (!home) return <main class="problem"><p>{t.loading}</p></main>;
  if (screen === "review") return <ReviewScreen autoplay={home.settings.autoplay} onClose={goHome} onError={fail} />;
  if (screen === "settings") return <SettingsScreen settings={home.settings} onChange={change} onClose={closeSettings} />;
  return <HomeScreen home={home} onReview={() => setScreen("review")} onSettings={() => setScreen("settings")} />;
}

document.documentElement.lang = isRussian ? "ru" : "en";
restoreLook();
start(refreshLook);
render(<App />, document.getElementById("app")!);
