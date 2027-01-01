import { isRecord } from "./ipc";
import { PreviewSession } from "./preview";

export type Hours = { start: string; end: string };
export type Edit = {
  id: string;
  title: string;
  mode: "auto" | "manual" | "skip";
  minutes: number;
  start: string;
  due: string;
};
export type Row = Edit & {
  day: string;
  evidence: string;
  status: string;
  reason: string;
  end: string;
  source: string;
  optional: boolean;
  conflict: string;
  order: number;
};
export type Review = {
  token: string;
  goal: string;
  rows: Row[];
  remaining: number;
  shortfall: number;
  canSave: boolean;
  unassigned: boolean;
  suggestions: { id: string; minutes: number; waiting: string }[];
};

function review(data: unknown): Review {
  if (isRecord(data) && (data.status === "busy" || data.status === "expired"))
    throw new Error(data.status.toUpperCase());
  if (
    !isRecord(data) ||
    data.status !== "ready" ||
    typeof data.token !== "string" ||
    data.token.length !== 36 ||
    typeof data.canSave !== "boolean" ||
    typeof data.unassigned !== "boolean" ||
    typeof data.goal !== "string" ||
    !Number.isInteger(data.remaining) ||
    !Number.isInteger(data.shortfall) ||
    !Array.isArray(data.suggestions) ||
    !data.suggestions.every(
      (s) =>
        isRecord(s) &&
        typeof s.id === "string" &&
        typeof s.waiting === "string" &&
        Number.isInteger(s.minutes),
    ) ||
    !Array.isArray(data.rows) ||
    data.rows.length < 1 ||
    data.rows.length > 8 ||
    !data.rows.every(
      (r) =>
        isRecord(r) &&
        [
          "id",
          "mode",
          "day",
          "title",
          "evidence",
          "status",
          "reason",
          "start",
          "end",
          "due",
          "source",
          "conflict",
        ].every((k) => typeof r[k] === "string") &&
        Number.isInteger(r.minutes) &&
        Number.isInteger(r.order) &&
        typeof r.optional === "boolean",
    )
  )
    throw new Error("UNAVAILABLE");
  return data as Review;
}

/** Each modal owns one job. Retries carry the existing offer token, never a second set of rows. */
export class PlanPreviewService {
  private readonly session = new PreviewSession("plan_preview");
  async generate(
    day: string,
    revision: number,
    text: string,
    hours: Hours[],
    manual: boolean,
  ) {
    const reply = await this.session.send(manual ? "manual" : "generate", {
      day,
      revision,
      text,
      hours,
    });
    return review(reply);
  }
  async replan(token: string, hours: Hours[], goal: string, edits: Edit[]) {
    return review(await this.session.send("replan", { token, hours, goal, edits }));
  }
  async confirm(token: string) {
    const reply = await this.session.send("confirm", { token });
    if (isRecord(reply) && reply.status === "expired") throw new Error("EXPIRED");
    if (!isRecord(reply) || reply.status !== "saved") throw new Error("UNAVAILABLE");
  }
  cancel() {
    this.session.cancel();
  }
}
