// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import type { TaskApi, Task } from "../../shared/tasks";
import type { Day, PlanApi } from "../../shared/plans";
import { PlanWorkspace } from "./PlanWorkspace";
import { PlanDraft } from "./PlanDraft";
afterEach(cleanup);
const root: Task = {
  id: "1",
  title: "Demo",
  state: "pending",
  priority: null,
  suggested: 2,
  dueAt: null,
};
const steps: Task[] = ["Write", "Review", "Polish", "Print", "Present"].map(
  (title, i) => ({
    ...root,
    id: String(i + 2),
    parentId: "1",
    title,
    state: i === 3 ? "completed" : "pending",
  }),
);
const fixed = { taskId: "2", start: "10:00", end: "11:00", estimated: false };
const day: Day = { day: "2027-01-28", revision: 4, items: [fixed] };
it("previews only selected steps in order without changing a fixed slot or saving early", async () => {
  const api: PlanApi = {
    load: vi.fn().mockResolvedValue(day),
    confirm: vi.fn().mockImplementation(async (days: Day[]) => days),
  };
  const tasks: TaskApi = {
    list: vi.fn().mockResolvedValue({
      items: [...steps].reverse().concat(root),
      nextCursor: null,
      hasMore: false,
    }),
    create: vi.fn(),
    transition: vi.fn(),
    update: vi.fn(),
  };
  render(
    <PlanWorkspace
      api={api}
      initialDay={day.day}
      initialGoal="1"
      active
      tasks={tasks}
      zone="UTC"
      onSessionExpired={vi.fn()}
      onDraft={vi.fn()}
    />,
  );
  await screen.findByRole("checkbox", { name: "Review" });
  expect(screen.getAllByRole("checkbox")).toHaveLength(3);
  fireEvent.click(screen.getByRole("checkbox", { name: "Polish" }));
  fireEvent.click(screen.getByText("Add selected steps (2)"));
  expect(api.confirm).not.toHaveBeenCalled();
  expect(screen.getAllByRole("checkbox")).toHaveLength(1);
  expect(screen.getByRole("checkbox", { name: "Polish" })).not.toBeChecked();
  fireEvent.click(screen.getByText("Confirm plan"));
  await waitFor(() =>
    expect(api.confirm).toHaveBeenCalledWith([
      {
        ...day,
        items: [
          fixed,
          ...["3", "6"].map((taskId) => ({
            taskId,
            start: null,
            end: null,
            estimated: false,
          })),
        ],
      },
    ]),
  );
});
it("never restores deferred steps, duplicates a slot or partially fills an over-capacity draft", () => {
  const draft = new PlanDraft(day).defer(0);
  const next = draft.addSteps(steps);
  expect(next.slots.map((s) => s.taskId)).toEqual(["3", "4", "6"]);
  expect(next.addSteps(steps).slots).toEqual(next.slots);
  expect(next.moved[0]?.taskId).toBe("2");
  const full = new PlanDraft({
    ...day,
    items: Array.from({ length: 99 }, () => ({ ...fixed, start: null, end: null })),
  });
  expect(() => full.addSteps(steps)).toThrow("CAPACITY");
  expect(full.slots.length).toBe(99);
});
