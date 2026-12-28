import type { ReviewCard } from "../../server/src/api.ts";

const escaped = (words: string): string =>
  words.trim().split(/\s+/).map((word) => word.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join("\\s+");
const whole = (words: string, flags: string): RegExp => new RegExp(`(?<![\\p{L}\\p{N}])${escaped(words)}(?![\\p{L}\\p{N}])`, flags);

/** Where [words] stand in [text], as whole words if possible. */
export function findWords(text: string, words: string): { start: number; end: number } | null {
  if (!words.trim()) return null;
  const match = whole(words, "iu").exec(text) ?? new RegExp(escaped(words), "iu").exec(text);
  return match && { start: match.index, end: match.index + match[0].length };
}

const GAP = "_____";

/** The word with only the first letters of each part: "g__ u_". */
const letters = (term: string, shown: (length: number) => number): string =>
  term.split(/(\s+)/).map((part) => {
    const all = [...part];
    const count = shown(all.length);
    return all.map((letter, i) => (i < count || !/[\p{L}\p{N}]/u.test(letter) ? letter : "_")).join("");
  }).join("");

const half = (words: string): string => letters(words, (length) => Math.ceil(length / 2));
const hidden = (words: string): string => (half(words) === words ? GAP : half(words));

/** From a nudge to almost the answer, each instead of the one before: the first letter, half of the word, and that half in its line. */
export function hints({ term, sentence, selection }: Pick<ReviewCard, "term" | "sentence" | "selection">): string[] {
  const at = findWords(sentence, selection);
  let line = at ? sentence.slice(0, at.start) + hidden(sentence.slice(at.start, at.end)) + sentence.slice(at.end) : sentence;
  for (const words of [selection, term]) if (words.trim()) line = line.replace(whole(words, "giu"), hidden);
  const first = letters(term, () => 1);
  const part = half(term);
  const alone = at !== null && sentence.replace(whole(selection, "iu"), "").replace(/[^\p{L}\p{N}]+/gu, "") === "";
  return [first, ...(part !== first && part !== term ? [part] : []), ...(line !== sentence && !alone ? [line] : [])];
}

export type Verdict = "right" | "close" | "wrong";

/** Capitals, punctuation and the kind of apostrophe or hyphen don't matter. */
const plain = (text: string): string =>
  text.normalize("NFC").toLowerCase().replace(/[’‘`´]/g, "'").replace(/[^\p{L}\p{M}\p{N}']+/gu, " ").trim();

/** How many letters are missing, extra, wrong or swapped with their neighbour. */
function typos(a: string, b: string): number {
  const rows = Array.from({ length: a.length + 1 }, (_, i) => Array.from({ length: b.length + 1 }, (_, j) => (i === 0 ? j : j === 0 ? i : 0)));
  for (let i = 1; i <= a.length; i++) {
    for (let j = 1; j <= b.length; j++) {
      const swapped = i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1] ? rows[i - 2]![j - 2]! + 1 : Infinity;
      rows[i]![j] = Math.min(rows[i - 1]![j]! + 1, rows[i]![j - 1]! + 1, rows[i - 1]![j - 1]! + (a[i - 1] === b[j - 1] ? 0 : 1), swapped);
    }
  }
  return rows[a.length]![b.length]!;
}

/** [close]: a slip of the finger, or another form of the word. */
export function check(card: Pick<ReviewCard, "term" | "selection" | "forms">, typed: string): Verdict {
  const term = plain(card.term);
  const answer = plain(typed);
  // "to give up", "a dog", "le chien": a short word in front is fine.
  const answers = [answer, answer.replace(/^\p{L}{1,3} /u, "")];
  if (answers.includes(term)) return "right";
  if ([card.selection, ...card.forms].some((form) => answers.includes(plain(form)))) return "close";
  const allowed = term.length >= 9 ? 2 : term.length >= 4 ? 1 : 0;
  return answers.some((a) => typos(a, term) <= allowed) ? "close" : "wrong";
}
