/** What the Mini App and the server say to each other. Types only: the app imports this file too. */

export const THEMES = ["sky", "lesson", "city"] as const;
export const MODES = ["auto", "light", "dark"] as const;
export const MAX_NEW_PER_DAY = 100;

export interface Settings {
  theme: (typeof THEMES)[number];
  mode: (typeof MODES)[number];
  newPerDay: number;
  autoplay: boolean;
}

export interface Home {
  settings: Settings;
  /** Cards to repeat before the day ends, and new ones still allowed today. */
  due: number;
  fresh: number;
  reviewedToday: number;
  total: number;
  /** A few of the words that come next. */
  peek: string[];
  /** When the next card comes up; null when nothing is scheduled. */
  nextDueAt: number | null;
}

/** FSRS grades: 1 Again, 2 Hard, 3 Good, 4 Easy. The app offers Again and Good only. */
export type Grade = 1 | 2 | 3 | 4;

export interface ReviewCard {
  id: number;
  /** Sent back with the grade, so a repeated or outdated answer isn't counted twice. */
  reps: number;
  isNew: boolean;
  /** Language code of the term and the sentence. */
  language: string;
  term: string;
  translation: string;
  senses: { partOfSpeech: string; terms: string[] }[];
  forms: string[];
  pronunciation: string | null;
  transcription: string | null;
  sentence: string;
  /** The words as they stand in the sentence. */
  selection: string;
  sentenceTranslation: string | null;
  mediaTitle: string | null;
  mediaShow: string | null;
  mediaEpisode: string | null;
  mediaPositionMs: number | null;
  audio: { label: string | null; url: string }[];
  /** Wooordhunt can have this word (it is English-Russian only). */
  wooordhunt: boolean;
  /** Milliseconds until the next review for grades 1 to 4. */
  intervals: [number, number, number, number];
}

/** What can be corrected on a card. */
export type CardEdit = Pick<ReviewCard, "translation" | "senses" | "sentenceTranslation" | "transcription">;

export interface Queue {
  cards: ReviewCard[];
}

export interface Graded {
  /** The same card, when it comes back within this session. */
  again: ReviewCard | null;
}

export interface Example {
  text: string;
  translation: string;
}

export interface WooordhuntEntry {
  title: string;
  url: string;
  /** Place in Wooordhunt's list of common words. */
  rank: number | null;
  us: string | null;
  uk: string | null;
  forms: string | null;
  summary: string | null;
  parts: { partOfSpeech: string; meanings: { text: string; examples: Example[] }[] }[];
  phrases: Example[];
  examples: Example[];
  phrasalVerbs: Example[];
}
