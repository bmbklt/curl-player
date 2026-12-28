import { existsSync, mkdirSync, readdirSync, renameSync, rmSync } from "node:fs";
import { join } from "node:path";
import type { DatabaseSync } from "node:sqlite";

const KEEP = 7;
const NAME = /^cards-\d{4}-\d{2}-\d{2}\.db$/;

/** Makes today's copy of the database unless there is one, and keeps the last seven. */
export function backUp(db: DatabaseSync, dir: string, now = Date.now()): void {
  const path = join(dir, `cards-${new Date(now).toISOString().slice(0, 10)}.db`);
  if (existsSync(path)) return;
  mkdirSync(dir, { recursive: true });
  // Written under another name first: a copy cut short is never taken for a good one.
  rmSync(`${path}.tmp`, { force: true });
  db.prepare("VACUUM INTO ?").run(`${path}.tmp`);
  renameSync(`${path}.tmp`, path);
  const old = readdirSync(dir).filter((name) => NAME.test(name)).sort().slice(0, -KEEP);
  for (const name of old) rmSync(join(dir, name));
}
