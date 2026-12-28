// FCM can deliver one message twice (a retry after a lost acknowledgement). The SDK remembers the
// ids of the messages it drew, so a second delivery isn't drawn as a second notification.

import { readItems, removeItems } from "./storage.js";

/** Retries of one message come within hours. */
export const SEEN_KEEP_MS = 3 * 24 * 60 * 60 * 1000;
export const MAX_SEEN = 200;
const SEEN_PREFIX = "optikpi_push.seen.";

const LAUNCH_TAPS_KEY = "optikpi_push.launchTaps";
export const MAX_LAUNCH_TAPS = 20;

/**
 * True the first time `tapKey` launches the app; records it. When Android kills the app in the
 * background and recreates its activity, the activity's old launch intent comes back, and with it
 * a tap that was already opened. No expiry: a task can wait in the recent apps for days.
 */
export async function isFirstLaunchTap(storage, tapKey) {
  let taps = [];
  try {
    const saved = JSON.parse(await storage.getItem(LAUNCH_TAPS_KEY));
    if (Array.isArray(saved)) taps = saved;
  } catch {
    // Unreadable: start over, rather than lose the tap.
  }
  if (taps.includes(tapKey)) return false;
  try {
    await storage.setItem(LAUNCH_TAPS_KEY, JSON.stringify([...taps, tapKey].slice(-MAX_LAUNCH_TAPS)));
  } catch {
    // Not recorded: at worst the tap opens again after a restart.
  }
  return true;
}

/** True the first time `messageId` is seen (or when there is none); records it. */
export async function isFirstDelivery(storage, messageId, now = Date.now()) {
  if (!messageId) return true;
  const key = `${SEEN_PREFIX}${messageId}`;
  const seenAt = Number(await storage.getItem(key));
  if (seenAt > 0 && now - seenAt <= SEEN_KEEP_MS) return false;

  const others = (await storage.getAllKeys()).filter((other) => other.startsWith(SEEN_PREFIX) && other !== key);
  const kept = [];
  const stale = [];
  for (const [other, value] of await readItems(storage, others)) {
    const time = Number(value);
    if (time > 0 && now - time <= SEEN_KEEP_MS) kept.push([other, time]);
    else stale.push(other);
  }
  kept.sort((a, b) => a[1] - b[1]);
  for (let i = 0; i < kept.length - (MAX_SEEN - 1); i++) stale.push(kept[i][0]);
  await removeItems(storage, stale);
  await storage.setItem(key, String(now));
  return true;
}
