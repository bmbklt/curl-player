import { preload } from "./files.ts";

// One player for everything: iOS lets it play by itself once the user has started it with a tap.
const player = new Audio();
let wanted: string | null = null;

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
