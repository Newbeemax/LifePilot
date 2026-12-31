import { isRecord, request } from "./ipc";

// One preview ID per modal. Poll only pending replies and never replay a write.
type Preview = "goal_preview" | "plan_preview" | "draft";

export async function pollPreview(
  command: Preview,
  id: string,
  body: object,
  signal: AbortSignal,
): Promise<unknown> {
  signal.throwIfAborted();
  let reply = await request(command, { ...body, id });
  const deadline = Date.now() + 40000;
  while (isRecord(reply) && reply.status === "pending") {
    signal.throwIfAborted();
    if (Date.now() >= deadline) throw new Error("UNAVAILABLE");
    await new Promise((resolve) => setTimeout(resolve, 600));
    signal.throwIfAborted();
    reply = await request(command, { action: "poll", id });
  }
  signal.throwIfAborted();
  return reply;
}

export class PreviewSession {
  private readonly id = crypto.randomUUID();
  private readonly controller = new AbortController();
  constructor(private readonly command: Exclude<Preview, "draft">) {}

  send(action: string, fields: object = {}) {
    return pollPreview(
      this.command,
      this.id,
      { ...fields, action },
      this.controller.signal,
    );
  }

  cancel() {
    if (this.controller.signal.aborted) return;
    this.controller.abort(new Error("CANCELLED"));
    // Closing is final locally. A failed remote cleanup is bounded by server expiry.
    void request(this.command, { action: "cancel", id: this.id }).catch(() => undefined);
  }
}
