import { isRecord, request } from "./ipc";
import { validName } from "./activity";

export type FocusCommand =
  | { action: "get" | "off" | "correct" | "dismiss"; id: string }
  | { action: "poll" }
  | { action: "link" | "unlink" | "watch"; id: string; app: string };
export interface FocusCard {
  id: string;
  title: string;
}
export interface FocusView {
  apps: string[];
  trigger: string | null;
  linkedMs: number;
  ready: boolean;
  card: FocusCard | null;
}

/** The native host and the Java service own timing and attribution. */
export async function focus(command: FocusCommand): Promise<FocusView> {
  const data = await request("focus", command);
  if (
    !isRecord(data) ||
    !Array.isArray(data.apps) ||
    !data.apps.every((x) => typeof x === "string" && validName(x)) ||
    !(
      data.trigger === null ||
      (typeof data.trigger === "string" && validName(data.trigger))
    ) ||
    typeof data.linkedMs !== "number" ||
    !Number.isSafeInteger(data.linkedMs) ||
    data.linkedMs < 0 ||
    typeof data.ready !== "boolean"
  )
    throw new Error("UNAVAILABLE");
  const card = data.card;
  if (
    card !== null &&
    (!isRecord(card) || typeof card.id !== "string" || typeof card.title !== "string")
  )
    throw new Error("UNAVAILABLE");
  return {
    apps: data.apps,
    trigger: data.trigger,
    linkedMs: data.linkedMs,
    ready: data.ready,
    card: card === null ? null : { id: card.id as string, title: card.title as string },
  };
}
