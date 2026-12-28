import { existsSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";

/** One entry per schema version, applied in order. Never edit a released entry: add the next one. */
const MIGRATIONS = [
  `
  CREATE TABLE device (
    id INTEGER PRIMARY KEY,
    user_id INTEGER NOT NULL,
    name TEXT NOT NULL,
    token_hash TEXT NOT NULL UNIQUE,
    created_at INTEGER NOT NULL,
    last_seen_at INTEGER NOT NULL
  ) STRICT;

  CREATE TABLE card (
    id INTEGER PRIMARY KEY,
    user_id INTEGER NOT NULL,
    source_lang TEXT NOT NULL,
    target_lang TEXT NOT NULL,
    term TEXT NOT NULL,
    term_key TEXT NOT NULL,
    selection TEXT NOT NULL,
    translation TEXT NOT NULL,
    senses TEXT NOT NULL,
    forms TEXT NOT NULL,
    pronunciation TEXT,
    transcription TEXT,
    sentence TEXT NOT NULL,
    sentence_translation TEXT,
    media_title TEXT,
    media_show TEXT,
    media_episode TEXT,
    media_pos_ms INTEGER,
    saved_at INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    UNIQUE (user_id, source_lang, target_lang, term_key)
  ) STRICT;

  CREATE TABLE card_audio (
    card_id INTEGER NOT NULL REFERENCES card(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    label TEXT,
    sha256 TEXT NOT NULL,
    PRIMARY KEY (card_id, position)
  ) STRICT;
  `,
  // Reviews. The card's schedule is ts-fsrs's Card; state 0 is a card never reviewed.
  `
  ALTER TABLE card ADD COLUMN state INTEGER NOT NULL DEFAULT 0;
  ALTER TABLE card ADD COLUMN due_at INTEGER;
  ALTER TABLE card ADD COLUMN stability REAL NOT NULL DEFAULT 0;
  ALTER TABLE card ADD COLUMN difficulty REAL NOT NULL DEFAULT 0;
  ALTER TABLE card ADD COLUMN scheduled_days INTEGER NOT NULL DEFAULT 0;
  ALTER TABLE card ADD COLUMN learning_step INTEGER NOT NULL DEFAULT 0;
  ALTER TABLE card ADD COLUMN reps INTEGER NOT NULL DEFAULT 0;
  ALTER TABLE card ADD COLUMN lapses INTEGER NOT NULL DEFAULT 0;
  ALTER TABLE card ADD COLUMN reviewed_at INTEGER;
  CREATE INDEX card_due ON card (user_id, state, due_at);

  CREATE TABLE review (
    id INTEGER PRIMARY KEY,
    card_id INTEGER NOT NULL REFERENCES card(id) ON DELETE CASCADE,
    user_id INTEGER NOT NULL,
    grade INTEGER NOT NULL,
    reviewed_at INTEGER NOT NULL,
    was_new INTEGER NOT NULL,
    before TEXT NOT NULL
  ) STRICT;
  CREATE INDEX review_time ON review (user_id, reviewed_at);
  CREATE INDEX review_card ON review (card_id);

  CREATE TABLE user_settings (
    user_id INTEGER PRIMARY KEY,
    settings TEXT NOT NULL,
    time_zone TEXT NOT NULL DEFAULT 'UTC'
  ) STRICT;

  CREATE TABLE wooordhunt (
    term_key TEXT PRIMARY KEY,
    entry TEXT,
    fetched_at INTEGER NOT NULL
  ) STRICT;
  `,
  // Word list and reminders. Answers now outlive their card, so deleting a word doesn't shorten the streak.
  `
  ALTER TABLE card ADD COLUMN suspended INTEGER NOT NULL DEFAULT 0;
  ALTER TABLE user_settings ADD COLUMN language TEXT NOT NULL DEFAULT 'en';
  ALTER TABLE user_settings ADD COLUMN reminded_on TEXT;

  CREATE TABLE review_kept (
    id INTEGER PRIMARY KEY,
    card_id INTEGER REFERENCES card(id) ON DELETE SET NULL,
    user_id INTEGER NOT NULL,
    grade INTEGER NOT NULL,
    reviewed_at INTEGER NOT NULL,
    was_new INTEGER NOT NULL,
    before TEXT NOT NULL
  ) STRICT;
  INSERT INTO review_kept SELECT id, card_id, user_id, grade, reviewed_at, was_new, before FROM review;
  DROP TABLE review;
  ALTER TABLE review_kept RENAME TO review;
  CREATE INDEX review_time ON review (user_id, reviewed_at);
  CREATE INDEX review_card ON review (card_id);
  `,
  // Pictures: every one drawn for a card is a draft until the card is saved with it.
  `
  ALTER TABLE card ADD COLUMN picture TEXT;
  CREATE TABLE drawing (
    card_id INTEGER NOT NULL REFERENCES card(id) ON DELETE CASCADE,
    sha256 TEXT NOT NULL,
    scene TEXT NOT NULL,
    drawn_at INTEGER NOT NULL,
    PRIMARY KEY (card_id, sha256)
  ) STRICT;
  `,
  // Tags the user gives their cards; tag_key is the tag in small letters.
  `
  CREATE TABLE card_tag (
    card_id INTEGER NOT NULL REFERENCES card(id) ON DELETE CASCADE,
    tag_key TEXT NOT NULL,
    tag TEXT NOT NULL,
    PRIMARY KEY (card_id, tag_key)
  ) STRICT;
  `,
];

export function openDatabase(path: string): DatabaseSync {
  const db = new DatabaseSync(path);
  db.exec("PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;");
  // SQLite's own lower() only knows Latin letters.
  db.function("fold", { deterministic: true }, (text) => String(text ?? "").toLowerCase());
  const { user_version: version } = db.prepare("PRAGMA user_version").get() as { user_version: number };
  if (version > MIGRATIONS.length) throw new Error(`database is newer (v${version}) than this server`);
  // A copy of the data as it was, in case an upgrade has to be taken back.
  const copy = `${path}.v${version}`;
  if (version > 0 && version < MIGRATIONS.length && !existsSync(copy)) db.prepare("VACUUM INTO ?").run(copy);
  for (let v = version; v < MIGRATIONS.length; v++) {
    transaction(db, () => db.exec(`${MIGRATIONS[v]}; PRAGMA user_version = ${v + 1};`));
  }
  return db;
}

export function transaction<T>(db: DatabaseSync, work: () => T): T {
  db.exec("BEGIN IMMEDIATE");
  try {
    const result = work();
    db.exec("COMMIT");
    return result;
  } catch (e) {
    db.exec("ROLLBACK");
    throw e;
  }
}
