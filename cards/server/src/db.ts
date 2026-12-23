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
];

export function openDatabase(path: string): DatabaseSync {
  const db = new DatabaseSync(path);
  db.exec("PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;");
  const { user_version: version } = db.prepare("PRAGMA user_version").get() as { user_version: number };
  if (version > MIGRATIONS.length) throw new Error(`database is newer (v${version}) than this server`);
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
