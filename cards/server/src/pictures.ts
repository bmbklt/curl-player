import type { Settings } from "./api.ts";
import type { NewCard } from "./cards.ts";

const API = "https://api.cloudflare.com/client/v4/accounts";
/** Decides what to draw, so that the picture shows the meaning and not just the word. */
const WRITER = "@cf/meta/llama-3.3-70b-instruct-fp8-fast";
const PAINTER = "@cf/black-forest-labs/flux-2-klein-4b";
const WIDTH = 896;
const HEIGHT = 672;
const TIMEOUT_MS = 40_000;
const MAX_SCENE = 600;

const STYLES: Record<Settings["pictures"], string> = {
  flat: "Modern flat vector illustration, bold simple shapes, limited palette of four vivid colours, subtle grain, contemporary editorial style, expressive faces with simple eyes and mouth.",
  clay: "Soft 3D render, rounded clay-like shapes, matte pastel materials, gentle studio light, friendly faces with eyes and mouth, plain single-colour background.",
  film: "Cinematic photograph, natural light, shallow depth of field, modern film still, 35mm, realistic.",
};

const BRIEF = `You design the picture for a vocabulary flashcard. A learner who sees it must think of the meaning you are given.

Rules:
- Draw the given meaning only. Many words have several meanings: ignore the others, even when they are easier to draw.
- One simple, concrete scene that works at a small size: one or two people or things, a clear action, gesture or emotion, a plain background.
- For an abstract word invent an everyday situation in which the meaning is obvious at a glance. For a word that links two ideas, show both ideas and their contrast or connection in the one scene.
- The sentence shows how the word is used. Use its situation only if that helps to see the meaning.
- No text, letters, numbers, signs, speech bubbles, logos or flags. No real people, no named characters.
- Never show anyone being hit, kicked, hurt or killed, people or animals, and nothing sexual. For a harsh word show a mild, everyday version of it, through faces and gestures.
- Say what is visible, not what it stands for. Don't mention an art style.

Answer with the description of the scene only: one or two sentences in English.

Examples:
Word: right. Meaning: correct. -> A smiling teacher gives a big thumbs up to a proud pupil who has just fitted the last piece into a puzzle.
Word: although. Meaning: in spite of the fact that. -> A cheerful man in swimming trunks sunbathes on a deck chair in the middle of falling snow.
Word: cruel. Meaning: unkind. -> A smirking boy holds a toy high out of reach of a small crying girl.
Word: bank. Meaning: the side of a river. -> A boy sits on the grassy edge of a river with his feet in the water.`;

export type DrawingRequest = Pick<NewCard, "term" | "translation" | "senses" | "sentence" | "targetLanguage"> & {
  style: Settings["pictures"];
  /** What the user wants to see, in any language. */
  idea: string | null;
  /** Scenes already drawn for this card: the next one should differ. */
  earlier: string[];
};

export interface Drawing {
  jpeg: Uint8Array;
  scene: string;
}

/** [limit]: today's free allowance is used up. */
export class DrawingFailed extends Error {
  readonly limit: boolean;
  constructor(message: string, limit = false) {
    super(message);
    this.limit = limit;
  }
}

export const isJpeg = (bytes: Uint8Array): boolean => bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff;

/** Draws pictures with Cloudflare Workers AI. It gets the word, its meaning and the sentence, and nothing about the user. */
export class Artist {
  private readonly url: string;
  private readonly token: string;
  private readonly send: typeof fetch;

  constructor(account: { id: string; token: string }, send: typeof fetch = fetch) {
    this.url = `${API}/${account.id}/ai/run`;
    this.token = account.token;
    this.send = send;
  }

  async draw(request: DrawingRequest): Promise<Drawing> {
    const scene = await this.imagine(request);
    const form = new FormData();
    form.set("prompt", `${scene} ${STYLES[request.style]} No text, no letters.`);
    form.set("width", String(WIDTH));
    form.set("height", String(HEIGHT));
    const { image } = await this.run(PAINTER, form);
    const jpeg = new Uint8Array(Buffer.from(typeof image === "string" ? image : "", "base64"));
    if (!isJpeg(jpeg)) throw new DrawingFailed("the answer is not a picture");
    return { jpeg, scene };
  }

  private async imagine({ term, translation, senses, sentence, targetLanguage, idea, earlier }: DrawingRequest): Promise<string> {
    const language = new Intl.DisplayNames("en", { type: "language" }).of(targetLanguage);
    const related = senses.flatMap(({ terms }) => terms.slice(0, 3)).slice(0, 6).join(", ");
    const lines = [
      `Word: ${term}`,
      `Meaning (in ${language}): ${translation}`,
      related && `Dictionary, for reference (in ${language}): ${related}`,
      ...(sentence ? [`Sentence: ${sentence}`] : []),
      idea && `The learner asks for this picture, so describe exactly this: ${idea}`,
      !idea && earlier.length > 0 && `Already drawn and not liked, so show a clearly different situation:\n${earlier.map((s) => `- ${s}`).join("\n")}`,
    ];
    const { response } = await this.run(WRITER, JSON.stringify({
      messages: [{ role: "system", content: BRIEF }, { role: "user", content: lines.filter(Boolean).join("\n") }],
      max_tokens: 160,
      temperature: 0.7,
    }));
    const scene = typeof response === "string" ? response.replace(/\s+/g, " ").trim().slice(0, MAX_SCENE) : "";
    if (!scene) throw new DrawingFailed("no scene");
    return scene;
  }

  private async run(model: string, body: string | FormData): Promise<Record<string, unknown>> {
    let response: Response;
    let text: string;
    try {
      response = await this.send(`${this.url}/${model}`, {
        method: "POST",
        headers: { authorization: `Bearer ${this.token}`, ...(typeof body === "string" ? { "content-type": "application/json" } : {}) },
        body,
        signal: AbortSignal.timeout(TIMEOUT_MS),
      });
      text = await response.text();
    } catch {
      throw new DrawingFailed("no answer");
    }
    if (!response.ok) {
      // 4006: "you have used up your daily free allocation".
      const limit = /"code":\s*4006\b|daily free allocation/.test(text);
      throw new DrawingFailed(`${model}: HTTP ${response.status} ${text.slice(0, 200)}`, limit);
    }
    try {
      return (JSON.parse(text) as { result: Record<string, unknown> }).result ?? {};
    } catch {
      throw new DrawingFailed("unreadable answer");
    }
  }
}
