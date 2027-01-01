import type { Day, Item } from "../../shared/plans";
import type { Task } from "../../shared/tasks";

export const closed = (task?: Task) =>
  !task || task.state === "completed" || task.state === "cancelled";
export function dayInZone(zone: string, now = new Date()) {
  return new Intl.DateTimeFormat("sv-SE", {
    timeZone: zone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(now);
}
export function shiftDay(day: string, count: number) {
  const date = new Date(day + "T00:00:00Z");
  date.setUTCDate(date.getUTCDate() + count);
  return date.toISOString().slice(0, 10);
}
export function minutes(time: string) {
  return Number(time.slice(0, 2)) * 60 + Number(time.slice(3));
}
export function clock(value: number) {
  return [Math.floor(value / 60), value % 60]
    .map((part) => String(part).padStart(2, "0"))
    .join(":");
}
type Slot = Item & { duration: number; previousIndex?: number };
function slot(item: Item): Slot {
  return {
    ...item,
    duration: item.start && item.end ? minutes(item.end) - minutes(item.start) : 30,
  };
}
function plain({ taskId, start, end, estimated }: Item): Item {
  return { taskId, start, end, estimated };
}
export type Issue = "time" | "overlap" | "capacity";

/** A day and its pending moves. Every edit returns a new preview and leaves the saved revision untouched. */
export class PlanDraft {
  readonly saved: Day;
  readonly slots: readonly Slot[];
  readonly moved: readonly Slot[];
  constructor(
    saved: Day,
    slots: readonly Slot[] = saved.items.map(slot),
    moved: readonly Slot[] = [],
  ) {
    this.saved = saved;
    this.slots = slots;
    this.moved = moved;
  }
  get dirty() {
    return (
      this.moved.length > 0 ||
      this.slots.length !== this.saved.items.length ||
      this.slots.some((item, i) => {
        const old = this.saved.items[i];
        return (
          !old ||
          old.taskId !== item.taskId ||
          old.start !== item.start ||
          old.end !== item.end ||
          old.estimated !== item.estimated
        );
      })
    );
  }
  get issue(): Issue | null {
    if (this.slots.length > 100) return "capacity";
    const times: Slot[] = [];
    for (const item of this.slots) {
      if (!item.start && !item.end) continue;
      if (!item.start || !item.end || item.start >= item.end) return "time";
      if (
        times.some(
          (other) =>
            other.start &&
            other.end &&
            other.start < (item.end ?? "") &&
            other.end > (item.start ?? ""),
        )
      )
        return "overlap";
      times.push(item);
    }
    return null;
  }
  private with(rows: readonly Slot[]) {
    return new PlanDraft(this.saved, rows, this.moved);
  }
  /** A batch only appends unscheduled open steps. Never bring back a deferred row. */
  availableSteps(steps: readonly Task[]) {
    const occupied = new Set([...this.slots, ...this.moved].map((item) => item.taskId));
    return steps.filter(
      (task) => task.parentId && !closed(task) && !occupied.has(task.id),
    );
  }
  addSteps(steps: readonly Task[]) {
    const ids = new Set(this.availableSteps(steps).map((task) => task.id));
    if (this.slots.length + ids.size > 100) throw new Error("CAPACITY");
    return this.with([
      ...this.slots,
      ...Array.from(ids, (taskId) =>
        slot({ taskId, start: null, end: null, estimated: false }),
      ),
    ]);
  }
  add(taskId: string) {
    return this.with([
      ...this.slots,
      slot({ taskId, start: null, end: null, estimated: false }),
    ]);
  }
  update(index: number, patch: Partial<Omit<Slot, "taskId">>) {
    return this.with(
      this.slots.map((row, i) => (i === index ? { ...row, ...patch } : row)),
    );
  }
  remove(index: number) {
    return this.with(this.slots.filter((_, i) => i !== index));
  }
  reorder(index: number, direction: number) {
    const to = index + direction;
    const rows = [...this.slots];
    const row = rows[index];
    if (!row || !rows[to]) return this;
    rows.splice(index, 1);
    rows.splice(to, 0, row);
    return this.with(rows);
  }
  defer(index: number) {
    const row = this.slots[index];
    if (!row) return this;
    return new PlanDraft(this.saved, this.remove(index).slots, [
      ...this.moved,
      { ...row, previousIndex: index },
    ]);
  }
  undoMove(index: number) {
    const row = this.moved[index];
    return row
      ? new PlanDraft(
          this.saved,
          [
            ...this.slots.slice(0, row.previousIndex),
            row,
            ...this.slots.slice(row.previousIndex ?? this.slots.length),
          ],
          this.moved.filter((_, i) => i !== index),
        )
      : this;
  }
  snapshot(): Day {
    return { ...this.saved, items: this.slots.map(plain) };
  }
  batch(next: Day | null): Day[] {
    const days = [this.snapshot()];
    if (this.moved.length) {
      if (
        !next ||
        next.day === this.saved.day ||
        next.items.length + this.moved.length > 100
      )
        throw new Error("CAPACITY");
      days.push({
        ...next,
        items: [
          ...next.items,
          ...this.moved.map(({ taskId }) => ({
            taskId,
            start: null,
            end: null,
            estimated: false,
          })),
        ],
      });
    }
    return days;
  }
}
