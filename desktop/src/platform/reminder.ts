import type { components } from "../shared/contracts/java";
import { request, isRecord } from "./ipc";

export type Card = Required<components["schemas"]["ReminderCard"]>;
export type Snapshot = { muted: boolean; suggestions: boolean; card: Card | null };
export type Feedback = "dismiss" | "later" | "smaller" | "edit" | "reject";
export type Setting = "mute" | "unmute" | "enable" | "disable";

export async function reminder(
  action: Setting | Feedback | "poll",
  id?: string,
): Promise<Snapshot> {
  const reply = await request("reminder", id ? { action, id } : { action });
  if (
    !isRecord(reply) ||
    typeof reply.muted !== "boolean" ||
    typeof reply.suggestions !== "boolean"
  )
    throw new Error("UNAVAILABLE");
  const card = reply.card;
  if (card === null)
    return { muted: reply.muted, suggestions: reply.suggestions, card: null };
  if (
    !isRecord(card) ||
    typeof card.title !== "string" ||
    typeof card.taskId !== "string" ||
    typeof card.id !== "string" ||
    typeof card.day !== "string" ||
    typeof card.suggested !== "boolean"
  )
    throw new Error("UNAVAILABLE");
  return {
    muted: reply.muted,
    suggestions: reply.suggestions,
    card: {
      id: card.id,
      title: card.title,
      taskId: card.taskId,
      day: card.day,
      suggested: card.suggested,
    },
  };
}
