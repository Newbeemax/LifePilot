import type { PlanApi, Day, Item } from "../shared/plans";
import { request, isRecord } from "./ipc";

const clock = (value: unknown) =>
  value === null ||
  (typeof value === "string" && /^([01]\d|2[0-3]):[0-5]\d$/.test(value));
function entry(value: unknown): value is Item {
  return (
    isRecord(value) &&
    typeof value.taskId === "string" &&
    /^[1-9]\d{0,18}$/.test(value.taskId) &&
    clock(value.start) &&
    clock(value.end) &&
    typeof value.estimated === "boolean"
  );
}
/** Reject unrelated dates or incomplete snapshots before replacing the editable draft. */
class DesktopPlans implements PlanApi {
  private read(reply: unknown, dates: string[]): Day[] {
    if (
      !isRecord(reply) ||
      !Array.isArray(reply.days) ||
      reply.days.length !== dates.length
    )
      throw new Error("UNAVAILABLE");
    return reply.days.map((row: unknown, index) => {
      if (
        !isRecord(row) ||
        typeof row.day !== "string" ||
        row.day !== dates[index] ||
        typeof row.revision !== "number" ||
        !Number.isSafeInteger(row.revision) ||
        row.revision < 0 ||
        !Array.isArray(row.items) ||
        row.items.length > 100 ||
        !row.items.every(entry)
      )
        throw new Error("UNAVAILABLE");
      return { day: row.day, revision: row.revision, items: row.items };
    });
  }
  async load(day: string) {
    const [result] = this.read(await request("load_plan", { day }), [day]);
    if (!result) throw new Error("UNAVAILABLE");
    return result;
  }
  async confirm(days: Day[]) {
    return this.read(
      await request("confirm_plan", { days }),
      days.map((day) => day.day),
    );
  }
}
export const plans: PlanApi = new DesktopPlans();
