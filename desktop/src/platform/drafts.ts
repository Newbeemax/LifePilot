import { request, isRecord } from "./ipc";

export type Mode = "extract" | "split";
export type Entry = { requestKey: string; title: string; dueAt: string | null };

// Poll with short authenticated calls so inference never blocks reminders or session rotation.
export class DraftService {
  async generate(text: string, mode: Mode, signal: AbortSignal): Promise<string[]> {
    const id = crypto.randomUUID();
    let reply = await request("draft", { action: "generate", text, mode, id });
    const deadline = Date.now() + 38000;
    while (isRecord(reply) && reply.status === "pending" && Date.now() < deadline) {
      await new Promise((resolve) => setTimeout(resolve, 650));
      signal.throwIfAborted();
      reply = await request("draft", { action: "poll", id });
    }
    signal.throwIfAborted();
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
