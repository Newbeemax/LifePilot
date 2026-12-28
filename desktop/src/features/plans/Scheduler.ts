import { PlanDraft, closed, minutes, clock } from "./PlanDraft";
import type { Task } from "../../shared/tasks";

/** Allocate whole flexible tasks in one user-supplied window. Manual slots and closed tasks stay fixed. */
export class Scheduler {
  private readonly tasks: ReadonlyMap<string, Task>;
  constructor(tasks: ReadonlyMap<string, Task>) {
    this.tasks = tasks;
  }
  preview(draft: PlanDraft, start: string, end: string) {
    const from = minutes(start),
      until = minutes(end);
    if (!start || !end || from >= until || (draft.issue && draft.issue !== "overlap"))
      throw new Error("INVALID_INPUT");
    const rows = draft.slots.map((item) => ({ ...item }));
    const flexible = rows.filter(
      (row) => (row.estimated || !row.start) && !closed(this.tasks.get(row.taskId)),
    );
    if (
      flexible.some(
        (row) =>
          !Number.isInteger(row.duration) || row.duration <= 0 || row.duration > 1439,
      )
    )
      throw new Error("DURATION");
    const fixed = rows.filter((row) => !flexible.includes(row) && row.start && row.end);
    // A newly fixed meeting can displace earlier suggestions, never another fixed meeting.
    if (
      new PlanDraft(
        draft.saved,
        rows.filter((row) => !row.estimated || closed(this.tasks.get(row.taskId))),
      ).issue
    )
      throw new Error("INVALID_INPUT");
    const reserved = fixed
      .map((row) => [minutes(row.start ?? ""), minutes(row.end ?? "")] as const)
      .sort((a, b) => a[0] - b[0]);
    const free: { start: number; end: number }[] = [];
    let cursor = from;
    for (const [a, b] of reserved) {
      if (a > cursor) free.push({ start: cursor, end: Math.min(a, until) });
      cursor = Math.max(cursor, b);
      if (cursor >= until) break;
    }
    if (cursor < until) free.push({ start: cursor, end: until });
    const available = free.reduce((sum, slot) => sum + slot.end - slot.start, 0);
    const requested = flexible.reduce((sum, row) => sum + row.duration, 0);
    const due = (task?: Task) =>
      task?.dueAt ? Date.parse(task.dueAt) : Number.MAX_SAFE_INTEGER;
    const priority = (task?: Task) => task?.priority ?? task?.suggested ?? 2;
    flexible.sort((a, b) => {
      const left = this.tasks.get(a.taskId),
        right = this.tasks.get(b.taskId);
      return due(left) - due(right) || priority(right) - priority(left);
    });
    let waiting = 0;
    for (const row of flexible) {
      const slot = free.find((gap) => gap.end - gap.start >= row.duration);
      if (!slot) {
        waiting++;
        row.start = null;
        row.end = null;
        row.estimated = false;
        continue;
      }
      row.start = clock(slot.start);
      slot.start += row.duration;
      row.end = clock(slot.start);
      row.estimated = true;
    }
    rows.sort((a, b) => (a.start ?? "99:99").localeCompare(b.start ?? "99:99"));
    return {
      draft: new PlanDraft(draft.saved, rows, draft.moved),
      shortfall: Math.max(0, requested - available),
      waiting,
    };
  }
}
