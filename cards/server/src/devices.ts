import { createHash, randomBytes, randomInt } from "node:crypto";
import type { DatabaseSync } from "node:sqlite";

export interface Device {
  id: number;
  userId: number;
  name: string;
  createdAt: number;
  lastSeenAt: number;
}

const hash = (secret: string): string => createHash("sha256").update(secret).digest("hex");

/** Paired players. Only the hash of a device token is stored. */
export class Devices {
  private readonly db: DatabaseSync;

  constructor(db: DatabaseSync) {
    this.db = db;
  }

  /** Registers a device and returns its token, which can't be read again later. */
  add(userId: number, name: string, now = Date.now()): string {
    const token = randomBytes(32).toString("base64url");
    this.db
      .prepare("INSERT INTO device (user_id, name, token_hash, created_at, last_seen_at) VALUES (?, ?, ?, ?, ?)")
      .run(userId, name, hash(token), now, now);
    return token;
  }

  byToken(token: string, now = Date.now()): Device | null {
    const row = this.db
      .prepare("UPDATE device SET last_seen_at = ? WHERE token_hash = ? RETURNING *")
      .get(now, hash(token));
    return row ? toDevice(row) : null;
  }

  list(userId: number): Device[] {
    return this.db.prepare("SELECT * FROM device WHERE user_id = ? ORDER BY created_at").all(userId).map(toDevice);
  }

  remove(userId: number, id: number): boolean {
    return this.db.prepare("DELETE FROM device WHERE id = ? AND user_id = ?").run(id, userId).changes > 0;
  }
}

const toDevice = (row: Record<string, unknown>): Device => ({
  id: row.id as number,
  userId: row.user_id as number,
  name: row.name as string,
  createdAt: row.created_at as number,
  lastSeenAt: row.last_seen_at as number,
});

interface Pairing {
  code: string;
  deviceName: string;
  expiresAt: number;
  userId: number | null;
}

export type PairingStatus = { status: "waiting" } | { status: "expired" } | { status: "linked"; token: string };

/**
 * Connects a player without typing on a TV: the player shows a short code, an allowed user sends
 * it to the bot, and the player (which holds the pairing's secret) collects its token.
 * Kept in memory: a restart only means asking for a new code.
 */
export class Pairings {
  static readonly TTL_MS = 10 * 60_000;
  private static readonly MAX_OPEN = 50;
  /** Keyed by the hash of the secret. */
  private readonly open = new Map<string, Pairing>();
  private readonly devices: Devices;

  constructor(devices: Devices) {
    this.devices = devices;
  }

  /** Null when too many pairings are open. */
  start(deviceName: string, now = Date.now()): { code: string; secret: string } | null {
    this.dropExpired(now);
    if (this.open.size >= Pairings.MAX_OPEN) return null;
    const taken = new Set([...this.open.values()].map((p) => p.code));
    let code: string;
    do code = String(randomInt(0, 1_000_000)).padStart(6, "0");
    while (taken.has(code));
    const secret = randomBytes(32).toString("base64url");
    this.open.set(hash(secret), { code, deviceName, expiresAt: now + Pairings.TTL_MS, userId: null });
    return { code, secret };
  }

  /** An allowed user sent [code]; returns the device name, or null for an unknown code. */
  confirm(code: string, userId: number, now = Date.now()): string | null {
    this.dropExpired(now);
    for (const pairing of this.open.values()) {
      if (pairing.code === code && pairing.userId === null) {
        pairing.userId = userId;
        return pairing.deviceName;
      }
    }
    return null;
  }

  /** Hands out the token once. */
  collect(secret: string, now = Date.now()): PairingStatus {
    this.dropExpired(now);
    const key = hash(secret);
    const pairing = this.open.get(key);
    if (!pairing) return { status: "expired" };
    if (pairing.userId === null) return { status: "waiting" };
    this.open.delete(key);
    return { status: "linked", token: this.devices.add(pairing.userId, pairing.deviceName, now) };
  }

  private dropExpired(now: number): void {
    for (const [key, pairing] of this.open) if (pairing.expiresAt <= now) this.open.delete(key);
  }
}
