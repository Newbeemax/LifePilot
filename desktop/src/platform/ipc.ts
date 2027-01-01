import { invoke, isTauri } from "@tauri-apps/api/core";

export function inDesktop() {
  return isTauri();
}

type Command =
  | "login"
  | "list_tasks"
  | "create_task"
  | "update_task"
  | "transition_task"
  | "load_plan"
  | "confirm_plan"
  | "focus"
  | "draft"
  | "plan_preview"
  | "goal_preview"
  | "show_companion"
  | "activity"
  | "reminder"
  | "transfer"
  | "language";

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

// Each call gets a fresh transport ID. A create retry keeps its separate requestKey.
export async function request(command: Command, args: object): Promise<unknown> {
  if (!isTauri()) throw new Error("DESKTOP_REQUIRED");
  const requestId = crypto.randomUUID();
  const reply = await invoke<unknown>(command, { version: 1, requestId, args }).catch(
    () => {
      throw new Error("UNAVAILABLE");
    },
  );
  if (!isRecord(reply) || reply.version !== 1 || reply.requestId !== requestId)
    throw new Error("UNAVAILABLE");
  if (reply.ok === true) return reply.data;
  if (
    reply.ok === false &&
    isRecord(reply.error) &&
    typeof reply.error.code === "string" &&
    /^[A-Z][A-Z0-9_]{0,63}$/.test(reply.error.code)
  ) {
    throw new Error(reply.error.code);
  }
  throw new Error("UNAVAILABLE");
}
