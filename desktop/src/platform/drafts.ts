import { pollPreview } from "./preview";
import { request, isRecord } from "./ipc";

export type Mode = "extract" | "split";
export type Entry = { requestKey: string; title: string; dueAt: string | null };

// Poll with short authenticated calls so inference never blocks reminders or session rotation.
export class DraftService {
  async generate(text: string, mode: Mode, signal: AbortSignal): Promise<string[]> {
    const reply = await pollPreview(
      "draft",
      crypto.randomUUID(),
      { action: "generate", text, mode },
      signal,
    );
    if (isRecord(reply) && reply.status === "busy") throw new Error("BUSY");
    if (
      !isRecord(reply) ||
      reply.status !== "ready" ||
      !Array.isArray(reply.titles) ||
      reply.titles.length < (mode === "split" ? 2 : 1) ||
      reply.titles.length > 8 ||
      !reply.titles.every(
        (s: unknown) => typeof s === "string" && s.trim() && s.length <= 255,
      )
    )
      throw new Error("UNAVAILABLE");
    return reply.titles;
  }
  async confirm(mode: Mode, items: Entry[]) {
    const reply = await request("draft", { action: "confirm", mode, items });
    if (!isRecord(reply) || reply.status !== "saved") throw new Error("UNAVAILABLE");
  }
}
