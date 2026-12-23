import { server } from "./server.ts";

// One player for everything: iOS lets it play by itself once the user has started it with a tap.
const player = new Audio();
const files = new Map<string, Promise<string>>();
let wanted: string | null = null;

/** Recordings need the login header, so they are fetched and played from memory. */
export function preload(url: string): Promise<string> {
  let file = files.get(url);
  if (!file) {
    file = server.file(url).then((blob) => URL.createObjectURL(blob));
    file.catch(() => files.delete(url));
    files.set(url, file);
  }
  return file;
}

export async function play(url: string): Promise<void> {
  wanted = url;
  try {
    const source = await preload(url);
    if (wanted !== url) return; // another card is on screen by now
    player.src = source;
    await player.play();
  } catch {
    // No connection, or the phone doesn't allow sound before the first tap: the button still works.
  }
}

export function stop(): void {
  wanted = null;
  player.pause();
}
