import { Bot, type Context, GrammyError, InlineKeyboard } from "grammy";
import type { Cards } from "./cards.ts";
import type { Devices, Pairings } from "./devices.ts";
import { escapeHtml, texts } from "./texts.ts";

export interface BotDeps {
  devices: Devices;
  pairings: Pairings;
  cards: Cards;
  allowedUserIds: Set<number>;
}

/** Link tapped in the player: t.me/<bot>?start=link_123456 */
const START_LINK = /^link_(\d{6})$/;
const CODE = /^\s*(?:\/link(?:@\w+)?\s+)?(\d{3})[\s-]?(\d{3})\s*$/;

export function createBot(token: string, deps: BotDeps): Bot {
  const bot = new Bot(token);
  const html = { parse_mode: "HTML" } as const;

  // Private chats with allowed users only.
  bot.use(async (ctx, next) => {
    if (!ctx.from || ctx.chat?.type !== "private") return;
    if (deps.allowedUserIds.has(ctx.from.id)) return next();
    if (ctx.message?.text?.startsWith("/start")) {
      await ctx.reply(texts(ctx.from.language_code).notAllowed(ctx.from.id), html);
    }
  });

  const link = async (ctx: Context, code: string): Promise<void> => {
    const t = texts(ctx.from?.language_code);
    const device = deps.pairings.confirm(code, ctx.from!.id);
    await ctx.reply(device ? t.linked(escapeHtml(device)) : t.badCode, html);
  };

  bot.command("start", async (ctx) => {
    const code = START_LINK.exec(ctx.match)?.[1];
    if (code) return link(ctx, code);
    await ctx.reply(texts(ctx.from?.language_code).welcome(deps.devices.list(ctx.from!.id).length), html);
  });

  bot.command("stats", (ctx) => ctx.reply(texts(ctx.from?.language_code).stats(deps.cards.count(ctx.from!.id)), html));

  const deviceKeyboard = (userId: number): InlineKeyboard => {
    const keyboard = new InlineKeyboard();
    for (const device of deps.devices.list(userId)) keyboard.text(`✕ ${device.name}`, `unlink:${device.id}`).row();
    return keyboard;
  };

  bot.command("devices", async (ctx) => {
    const t = texts(ctx.from?.language_code);
    const any = deps.devices.list(ctx.from!.id).length > 0;
    await ctx.reply(any ? t.devices : t.noDevices, any ? { reply_markup: deviceKeyboard(ctx.from!.id) } : {});
  });

  bot.callbackQuery(/^unlink:(\d+)$/, async (ctx) => {
    const t = texts(ctx.from.language_code);
    deps.devices.remove(ctx.from.id, Number(ctx.match[1]));
    await ctx.answerCallbackQuery(t.removed);
    const any = deps.devices.list(ctx.from.id).length > 0;
    await ctx.editMessageText(any ? t.devices : t.noDevices, any ? { reply_markup: deviceKeyboard(ctx.from.id) } : {});
  });

  bot.on("message:text", async (ctx) => {
    const code = CODE.exec(ctx.message.text);
    if (code) return link(ctx, `${code[1]}${code[2]}`);
    await ctx.reply(texts(ctx.from.language_code).codeHelp);
  });

  bot.catch(({ error }) => console.error("bot update failed:", describe(error)));
  return bot;
}

/** Never logs request details: Telegram's API URLs contain the bot token. */
export const describe = (error: unknown): string =>
  error instanceof GrammyError
    ? `${error.method}: ${error.error_code} ${error.description}`
    : error instanceof Error
      ? error.name
      : "unknown error";

/** Keeps the bot connected; network trouble is retried, a refused token isn't. */
export async function runBot(bot: Bot): Promise<void> {
  for (let delay = 5_000; ; delay = Math.min(delay * 2, 300_000)) {
    try {
      await bot.init();
      for (const language of ["ru", undefined] as const) {
        const { commands } = texts(language);
        await bot.api.setMyCommands(
          Object.entries(commands).map(([command, description]) => ({ command, description })),
          language ? { language_code: language } : {},
        );
      }
      await bot.start({
        allowed_updates: ["message", "callback_query"],
        onStart: (me) => console.log(`bot connected as @${me.username}`),
      });
      return; // stopped on purpose
    } catch (e) {
      console.error("bot connection failed:", describe(e));
      if (e instanceof GrammyError && (e.error_code === 401 || e.error_code === 404)) {
        console.error("Telegram refused BOT_TOKEN: check it in .env, then run `docker compose up -d`");
        return;
      }
      await new Promise((resolve) => setTimeout(resolve, delay));
    }
  }
}
