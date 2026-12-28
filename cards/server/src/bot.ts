import { Bot, type Context, GrammyError, InlineKeyboard } from "grammy";
import type { Cards } from "./cards.ts";
import type { Devices, Pairings } from "./devices.ts";
import type { Reviews } from "./reviews.ts";
import { type SendReminder, sources } from "./reminders.ts";
import { escapeHtml, texts } from "./texts.ts";

export interface BotDeps {
  devices: Devices;
  pairings: Pairings;
  cards: Cards;
  reviews: Reviews;
  allowedUserIds: Set<number>;
  /** The Mini App's address; null when the server has no public one. */
  appUrl: string | null;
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

  const openButton = (label: string) =>
    deps.appUrl ? { reply_markup: new InlineKeyboard().webApp(label, deps.appUrl) } : {};

  bot.command("start", async (ctx) => {
    const code = START_LINK.exec(ctx.match)?.[1];
    if (code) return link(ctx, code);
    const t = texts(ctx.from?.language_code);
    await ctx.reply(t.welcome(deps.devices.list(ctx.from!.id).length), { ...html, ...openButton(t.open) });
  });

  bot.command("stats", (ctx) => {
    const t = texts(ctx.from?.language_code);
    const { total, due, fresh, streak, reviewedToday } = deps.reviews.home(ctx.from!.id);
    return ctx.reply(t.stats({ total, today: due + fresh, reviewedToday, streak }), { ...html, ...openButton(t.open) });
  });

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

const MAX_SOURCES = 3;

/** The daily reminder, with a button that opens the Mini App. Throws when Telegram can't be reached. */
export const reminderSender = (bot: Bot, appUrl: string | null): SendReminder => async (userId, language, home) => {
  const t = texts(language);
  const from = sources(home);
  const text = t.reminder(home.due + home.fresh, from.slice(0, MAX_SOURCES).join(", ") + (from.length > MAX_SOURCES ? "…" : ""), home.streak);
  try {
    await bot.api.sendMessage(userId, text, appUrl ? { reply_markup: new InlineKeyboard().webApp(t.open, appUrl) } : {});
    return true;
  } catch (e) {
    console.warn("reminder not sent:", describe(e));
    // 400, 403: the user never started the bot, or blocked it.
    if (e instanceof GrammyError && (e.error_code === 400 || e.error_code === 403)) return false;
    throw e;
  }
};

/** Never logs request details: Telegram's API URLs contain the bot token. */
export const describe = (error: unknown): string =>
  error instanceof GrammyError
    ? `${error.method}: ${error.error_code} ${error.description}`
    : error instanceof Error
      ? error.name
      : "unknown error";

/** Keeps the bot connected; network trouble is retried, a refused token isn't. */
export async function runBot(bot: Bot, { appUrl, allowedUserIds }: Pick<BotDeps, "appUrl" | "allowedUserIds">): Promise<void> {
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
      // Only for allowed users: strangers don't get a button that wouldn't work.
      for (const id of appUrl ? allowedUserIds : []) {
        await bot.api
          .setChatMenuButton({ chat_id: id, menu_button: { type: "web_app", text: "Curl Cards", web_app: { url: appUrl! } } })
          .catch((e: unknown) => console.warn("menu button not set:", describe(e)));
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
