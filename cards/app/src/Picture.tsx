import { useEffect, useState } from "preact/hooks";
import type { ReviewCard } from "../../server/src/api.ts";
import { preload } from "./files.ts";
import { DrawIcon } from "./icons.tsx";
import { server, ServerError } from "./server.ts";
import { haptic } from "./telegram.ts";
import { t } from "./texts.ts";

export const pictureUrl = (picture: string): string => `/api/app/pictures/${picture}`;

/** Keeps its place while the file is on its way, so the text below doesn't jump. */
export function Picture({ picture }: { picture: string }) {
  const [source, setSource] = useState<string | null>(null);
  useEffect(() => {
    let current = true;
    setSource(null);
    preload(pictureUrl(picture)).then((url) => { if (current) setSource(url); }, () => {});
    return () => { current = false; };
  }, [picture]);
  return <div class="picture">{source && <img src={source} alt="" />}</div>;
}

interface Props {
  card: ReviewCard;
  /** As typed: the picture follows a correction that isn't saved yet. */
  translation: string;
  picture: string | null;
  onChange: (picture: string | null) => void;
  onBusy: (busy: boolean) => void;
}

/** Draws a picture for the card. It only becomes part of the card when the whole form is saved. */
export function PictureField({ card, translation, picture, onChange, onBusy }: Props) {
  const [idea, setIdea] = useState("");
  const [state, setState] = useState<"ready" | "drawing" | "failed" | "limit">("ready");
  const drawing = state === "drawing";

  const draw = (): void => {
    haptic.tap();
    setState("drawing");
    onBusy(true);
    server.draw(card.id, translation, idea)
      .then(async (drawn) => {
        await preload(pictureUrl(drawn.picture)).catch(() => {});
        haptic.success();
        onChange(drawn.picture);
        setState("ready");
      })
      .catch((e: unknown) => {
        haptic.error();
        setState(e instanceof ServerError && e.status === 503 ? "limit" : "failed");
      })
      .finally(() => onBusy(false));
  };

  return (
    <section class="drawing" aria-busy={drawing}>
      <h3>{t.picture.title}</h3>
      {picture && <Picture picture={picture} />}
      <label>
        <span>{t.picture.idea}<small> {t.picture.optional}</small></span>
        <textarea rows={idea.length > 34 ? 2 : 1} maxLength={300} placeholder={t.picture.example} value={idea} onInput={(e) => setIdea(e.currentTarget.value)} />
      </label>
      <div class="chips">
        <button type="button" class="chip" disabled={drawing} onClick={draw}>
          <DrawIcon />{drawing ? t.picture.drawing : picture ? t.picture.another : t.picture.draw}
        </button>
        {picture && !drawing && (
          <button type="button" class="chip" onClick={() => { haptic.select(); onChange(null); }}>{t.picture.remove}</button>
        )}
      </div>
      {(state === "failed" || state === "limit") && <p class="failed" role="alert">{t.picture[state]}</p>}
    </section>
  );
}
