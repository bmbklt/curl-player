/** Settings from the environment (~/curl-cards/.env on the server). */
export interface Config {
  /** From @BotFather. Null: the API runs without the bot (nothing can be paired). */
  botToken: string | null;
  allowedUserIds: Set<number>;
  /** Public address of the Mini App. Null: the bot shows no button for it. */
  appUrl: string | null;
  /** Cloudflare Workers AI, which draws the pictures. Null: no drawing. */
  cloudflare: { id: string; token: string } | null;
  dataDir: string;
  /** The built Mini App. */
  appDir: string;
  port: number;
}

/** Hand-edited values: tolerate spaces and quotes around them. */
const clean = (value: string | undefined): string => (value ?? "").trim().replace(/^(["'])(.*)\1$/, "$2").trim();

export function readConfig(env: Record<string, string | undefined>): Config {
  const ids = clean(env.ALLOWED_USER_IDS).split(/[\s,;]+/).filter(Boolean);
  const bad = ids.filter((id) => !/^\d+$/.test(id));
  if (bad.length > 0) throw new Error(`ALLOWED_USER_IDS must be numbers separated by commas (${bad.length} are not)`);
  const host = clean(env.CARDS_HOST);
  const cloudflare = { id: clean(env.CLOUDFLARE_ACCOUNT_ID), token: clean(env.CLOUDFLARE_API_TOKEN) };
  return {
    botToken: clean(env.BOT_TOKEN) || null,
    allowedUserIds: new Set(ids.map(Number)),
    appUrl: host ? `https://${host}/` : null,
    cloudflare: cloudflare.id && cloudflare.token ? cloudflare : null,
    dataDir: clean(env.DATA_DIR) || "./data",
    appDir: clean(env.APP_DIR) || "../app/dist",
    port: Number(clean(env.PORT) || "8080"),
  };
}
