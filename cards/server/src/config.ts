/** Settings from the environment (~/curl-cards/.env on the server). */
export interface Config {
  /** From @BotFather. Null: the API runs without the bot (nothing can be paired). */
  botToken: string | null;
  allowedUserIds: Set<number>;
  dataDir: string;
  port: number;
}

/** Hand-edited values: tolerate spaces and quotes around them. */
const clean = (value: string | undefined): string => (value ?? "").trim().replace(/^(["'])(.*)\1$/, "$2").trim();

export function readConfig(env: Record<string, string | undefined>): Config {
  const ids = clean(env.ALLOWED_USER_IDS).split(/[\s,;]+/).filter(Boolean);
  const bad = ids.filter((id) => !/^\d+$/.test(id));
  if (bad.length > 0) throw new Error(`ALLOWED_USER_IDS must be numbers separated by commas (${bad.length} are not)`);
  return {
    botToken: clean(env.BOT_TOKEN) || null,
    allowedUserIds: new Set(ids.map(Number)),
    dataDir: clean(env.DATA_DIR) || "./data",
    port: Number(clean(env.PORT) || "8080"),
  };
}
