// Bundles the Mini App into dist/: hashed files plus an index.html that names them.
import { readFileSync, rmSync, writeFileSync } from "node:fs";
import { basename } from "node:path";
import { build } from "esbuild";

rmSync("dist", { recursive: true, force: true });
const { metafile } = await build({
  entryPoints: { app: "src/main.tsx" },
  outdir: "dist",
  entryNames: "[name]-[hash]",
  assetNames: "[name]-[hash]",
  bundle: true,
  minify: true,
  format: "esm",
  target: ["es2022", "safari16", "chrome100"],
  jsx: "automatic",
  jsxImportSource: "preact",
  loader: { ".woff2": "file" },
  metafile: true,
});
const file = (extension) => basename(Object.keys(metafile.outputs).find((name) => name.endsWith(extension)));
const page = readFileSync("src/index.html", "utf8").replace("%JS%", file(".js")).replace("%CSS%", file(".css"));
writeFileSync("dist/index.html", page);
