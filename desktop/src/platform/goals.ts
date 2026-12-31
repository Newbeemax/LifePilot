import { isRecord, request } from "./ipc";

export type Step = { title: string; evidence: string; minutes: number };
export type Hour = { day: string; start: string; end: string };
export type Draft = {
  mode: "goal" | "trial" | "actions";
  title: string;
  stage: string;
  steps: Step[];
  hours: Hour[];
};
export type Goal = {
  id: string;
  title: string;
  stageId: string;
  stage: string;
  actions: number;
};
export type View = {
  status: "catalog" | "choices" | "route" | "manual" | "reviewed" | "saved";
  token: string;
  source: string;
  intent: string;
  choices: {
    name: string;
    why: string;
    trial: string;
    minutes: number;
    evidence: string;
    next: string;
  }[];
  stages: string[];
  steps: Step[];
  slots: (Hour & { index: number })[];
  gap: number;
  confirmed: string[];
  catalog: Goal[];
  cursor: string;
};

function view(data: unknown): View {
  if (!isRecord(data)) throw new Error("UNAVAILABLE");
  if (data.status === "expired") throw new Error("EXPIRED");
  if (
    !["choices", "route", "manual", "reviewed", "catalog", "saved"].includes(
      String(data.status),
    ) ||
    !["token", "source", "intent", "cursor"].every((k) => typeof data[k] === "string") ||
    !["choices", "stages", "steps", "slots", "catalog", "confirmed"].every((k) =>
      Array.isArray(data[k]),
    ) ||
    !Number.isInteger(data.gap)
  )
    throw new Error("UNAVAILABLE");
  return data as View;
}

/** The native bridge enforces per-operation fields. A retry keeps the same session and token. */
export class GoalService {
  private readonly id = crypto.randomUUID();
  private stopped = false;
  async send(action: string, fields: object = {}): Promise<View> {
    if (this.stopped) throw new Error("CANCELLED");
    let data = await request("goal_preview", { action, id: this.id, ...fields });
    for (let i = 0; isRecord(data) && data.status === "pending"; i++) {
      if (i >= 90) throw new Error("UNAVAILABLE");
      await new Promise((resolve) => setTimeout(resolve, 450));
      if (this.stopped) throw new Error("CANCELLED");
      data = await request("goal_preview", { action: "poll", id: this.id });
    }
    if (this.stopped) throw new Error("CANCELLED");
    return view(data);
  }
  cancel() {
    if (this.stopped) return;
    this.stopped = true;
    void request("goal_preview", { action: "cancel", id: this.id }).catch(
      () => undefined,
    );
  }
}
