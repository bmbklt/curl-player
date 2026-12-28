/** What the Mini App and the server say to each other. Types only: the app imports this file too. */

export const THEMES = ["sky", "lesson", "city"] as const;
export const MODES = ["auto", "light", "dark"] as const;
export const PICTURE_STYLES = ["flat", "clay", "film"] as const;
export const MAX_NEW_PER_DAY = 100;
export const MAX_TAGS = 10;
export const MAX_TAG_LENGTH = 30;
/** Minutes after midnight, on the user's clock: 17:45. */
export const DEFAULT_REMIND_AT = 17 * 60 + 45;

export interface Settings {
  theme: (typeof THEMES)[number];
  mode: (typeof MODES)[number];
  /** How new pictures are drawn; the ones already on cards stay as they are. */
  pictures: (typeof PICTURE_STYLES)[number];
  /** Tasks from the translation to the word: remember it, or type it. */
  recall: boolean;
  typing: boolean;
  newPerDay: number;
  autoplay: boolean;
  /** Minutes after midnight for the bot's daily reminder; null: no reminders. */
  remindAt: number | null;
}

/** A card to leaf through on the home screen. */
export interface DeckCard {
  id: number;
  /** As it will be asked next: the word, or its translation. */
  text: string;
  language: string;
}

/** Words from one show or film ([source]), from one episode of it, or with a tag. */
export interface Filter {
  source?: string;
  episode?: string;
  tag?: string;
}

export interface Home {
  settings: Settings;
  /** Cards to repeat before the day ends, and new ones still allowed today. */
  due: number;
  fresh: number;
  /** New words still allowed today, before counting how many there are. */
  newLeft: number;
  reviewedToday: number;
  /** Days with reviews in a row. A day when nothing was due doesn't break it. */
  streak: number;
  total: number;
  /** Where the words for now come from; [fresh] counts every word not started yet. */
  groups: { source: string | null; episode: string | null; due: number; fresh: number }[];
  /** The same for the user's tags; a word can have several. */
  tags: { tag: string; due: number; fresh: number }[];
  deck: DeckCard[];
  /** When the next card comes up; null when nothing is scheduled. */
  nextDueAt: number | null;
}

/** FSRS grades: 1 Again, 2 Hard, 3 Good, 4 Easy. The app offers Again and Good, which counts as Hard after a hint. */
export type Grade = 1 | 2 | 3 | 4;

/** What is asked: the meaning of the word, or the word for a meaning, said to oneself or typed. */
export type Task = "recognize" | "recall" | "type";

export interface ReviewCard {
  id: number;
  task: Task;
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
  /** Name of the picture's file. */
  picture: string | null;
  /** The user's own, without "#". */
  tags: string[];
  /** Wooordhunt can have this word (it is English-Russian only). */
  wooordhunt: boolean;
}

/** What can be corrected on a card. */
export interface CardEdit extends Pick<ReviewCard, "translation" | "senses" | "sentenceTranslation" | "transcription"> {
  /** One drawn for this card, or null to remove it. Left out: stays as it is. */
  picture?: string | null;
  /** Only for words without a show; left out: it stays as it is. */
  sentence?: string;
  /** Left out: they stay as they are. */
  tags?: string[];
}

/** A new picture for a card. It is a draft until the card is saved with it. */
export interface Drawn {
  picture: string;
}

/** A line of the word list. */
export interface Word {
  id: number;
  language: string;
  term: string;
  translation: string;
  source: string | null;
  episode: string | null;
  isNew: boolean;
  dueAt: number | null;
  /** Kept, but not shown for review. */
  suspended: boolean;
}

export interface Words {
  words: Word[];
  /** How many match in all; the list comes in pages. */
  total: number;
}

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

/** Which language is learned, and through which one. */
export interface Languages {
  source: string;
  target: string;
  /** There is a dictionary that can help with a new word. */
  dictionary: boolean;
}

/** What the dictionary offers for a word added by hand. */
export interface Suggestion {
  translations: string[];
  examples: Example[];
  /** For example that it is a form of another word. */
  note: string | null;
}

/** A word typed in the Mini App. */
export interface TypedWord {
  sourceLanguage: string;
  targetLanguage: string;
  term: string;
  translation: string;
  /** May be empty. */
  sentence: string;
  sentenceTranslation: string | null;
  tags: string[];
}

export interface Added {
  /** False: the word was there already and stays as it is. */
  created: boolean;
  word: Word;
}
