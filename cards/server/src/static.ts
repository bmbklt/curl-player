import { createHash } from "node:crypto";
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { extname, join } from "node:path";
import { Hono } from "hono";

const TYPES: Record<string, string> = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".woff2": "font/woff2",
};

/** Telegram's script is the only outside code; Telegram Web shows the app in a frame. */
const CSP = [
  "default-src 'none'", "script-src 'self' https://telegram.org", "style-src 'self' 'unsafe-inline'", "font-src 'self'",
  "img-src 'self' data: blob:", "media-src blob:", "connect-src 'self'", "base-uri 'none'", "form-action 'none'",
  "frame-ancestors https://web.telegram.org https://*.telegram.org",
].join("; ");

/** The built Mini App, read once into memory, so a request can never reach other files. */
export function serveApp(dir: string): Hono {
  const app = new Hono();
  if (!existsSync(join(dir, "index.html"))) {
    console.warn("the Mini App isn't built: serving the API only");
    return app.get("/", (c) => c.text("Curl Cards"));
  }
  for (const name of readdirSync(dir)) {
    const type = TYPES[extname(name)];
    if (!type) continue;
    const bytes = new Uint8Array(readFileSync(join(dir, name)));
    const page = name === "index.html";
    const etag = `"${createHash("sha256").update(bytes).digest("hex").slice(0, 16)}"`;
    app.get(page ? "/" : `/${name}`, (c) => {
      c.header("etag", etag);
      // Every other file has its content's hash in its name.
      c.header("cache-control", page ? "no-cache" : "public, max-age=31536000, immutable");
      c.header("x-content-type-options", "nosniff");
      if (page) {
        c.header("content-security-policy", CSP);
        c.header("referrer-policy", "no-referrer");
      }
      return c.req.header("if-none-match") === etag ? c.body(null, 304) : c.body(bytes, 200, { "content-type": type });
    });
  }
  return app;
}
