import { expect, it } from "vitest";
import type { Task } from "../../shared/tasks";
import { PlanDraft, shiftDay } from "./PlanDraft";
import { Scheduler } from "./Scheduler";

const date = "2026-12-31";
const empty = new PlanDraft({ day: date, items: [], revision: 1 });
function task(id: string, priority: Task["priority"]): Task {
  return { id, priority, title: id, suggested: 2, dueAt: null, state: "pending" };
}
const catalog = new Map([
  ["1", task("1", 1)],
  ["2", task("2", 3)],
  ["3", task("3", null)],
]);
const schedule = new Scheduler(catalog);

it("keeps fixed intervals, schedules higher priorities first and never changes the original", () => {
  const draft = empty
    .add("1")
    .add("2")
    .add("3")
    .update(2, { start: "09:30", end: "10:00" });
  const result = schedule.preview(draft, "09:00", "10:30");
  expect(
    result.draft.slots.map((item) => [item.taskId, item.start, item.estimated]),
  ).toEqual([
    ["2", "09:00", true],
    ["3", "09:30", false],
    ["1", "10:00", true],
  ]);
  expect(draft.slots[0]?.start).toBeNull();
  expect(empty.dirty).toBe(false);
});
it("reports a 30-minute shortfall without splitting a 120-minute task", () => {
  const draft = empty.add("1").update(0, { duration: 120 });
  const result = schedule.preview(draft, "09:00", "10:30");
  expect(result).toMatchObject({ shortfall: 30, waiting: 1 });
  expect(result.draft.slots[0]?.end).toBeNull();
  expect(schedule.preview(draft, "09:00", "11:00").draft.slots[0]?.end).toBe("11:00");
});
it("rejects partial and overlapping windows while allowing adjacent entries", () => {
  const day = empty
    .add("1")
    .add("1")
    .update(0, { start: "08:30", end: "09:00" })
    .update(1, { start: "08:45" });
  expect(day.issue).toBe("time");
  expect(day.update(1, { end: "10:00" }).issue).toBe("overlap");
  expect(day.update(1, { start: "09:00", end: "09:30" }).issue).toBeNull();
});
it("moves one occurrence across a year boundary with both baseline revisions", () => {
  const plan = empty.add("1").add("2").reorder(0, 1).defer(0);
  const next = shiftDay(date, 1);
  expect(next).toBe("2027-01-01");
  const batch = plan.batch({ day: next, items: [], revision: 4 });
  expect(batch.map((day) => [day.revision, day.items[0]?.taskId])).toEqual([
    [1, "1"],
    [4, "2"],
  ]);
  expect(batch[1]?.items[0]).not.toHaveProperty("duration");
  expect(() => plan.batch(null)).toThrow("CAPACITY");
});
it("does not schedule closed tasks and respects a fragmented window", () => {
  const partial = new Scheduler(
    new Map([...catalog, ["4", { ...task("4", 3), state: "completed" }]]),
  );
  const draft = empty
    .add("4")
    .add("1")
    .update(1, { duration: 50 })
    .add("2")
    .update(2, { start: "09:30", end: "10:00" });
  const result = partial.preview(draft, "09:00", "10:30");
  expect(result).toMatchObject({ shortfall: 0, waiting: 1 });
  expect(result.draft.slots.find((item) => item.taskId === "4")?.start).toBeNull();
});

it("reflows suggested work around a newly fixed meeting", () => {
  const preview = schedule.preview(empty.add("1"), "09:00", "11:00").draft;
  const meeting = preview.add("2").update(1, { start: "09:00", end: "10:00" });
  expect(meeting.issue).toBe("overlap");
  const result = schedule.preview(meeting, "09:00", "11:00").draft;
  expect(result.issue).toBeNull();
  expect(result.slots.map((row) => [row.taskId, row.start])).toEqual([
    ["2", "09:00"],
    ["1", "10:00"],
  ]);
});
it("restores the original position when a move is withdrawn", () => {
  const plan = empty.add("1").add("2");
  expect(plan.defer(0).undoMove(0).snapshot()).toEqual(plan.snapshot());
});
