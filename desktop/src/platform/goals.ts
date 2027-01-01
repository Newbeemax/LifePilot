import { isRecord } from "./ipc";
import { PreviewSession } from "./preview";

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
  status: "gptError" | "catalog" | "choices" | "route" | "manual" | "reviewed" | "saved";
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
    !["gptError", "choices", "route", "manual", "reviewed", "catalog", "saved"].includes(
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
  private readonly session = new PreviewSession("goal_preview");
  async send(action: string, fields: object = {}): Promise<View> {
    return view(await this.session.send(action, fields));
  }
  cancel() {
    this.session.cancel();
  }
}
