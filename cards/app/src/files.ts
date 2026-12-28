import { server } from "./server.ts";

const files = new Map<string, Promise<string>>();

/** Recordings and pictures need the login header, so they are fetched and shown or played from memory. */
export function preload(url: string): Promise<string> {
  let file = files.get(url);
  if (!file) {
    file = server.file(url).then((blob) => URL.createObjectURL(blob));
    file.catch(() => files.delete(url));
    files.set(url, file);
  }
  return file;
}
