// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { it, expect, vi, afterEach } from "vitest";
import * as ipc from "../../platform/ipc";
import { ArrangeSteps } from "./ArrangeSteps";
import { dayInZone, shiftDay } from "../../features/plans/PlanDraft";
import type { Hour } from "../../platform/goals";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

it("previews existing steps with repeats and sends only a confirmation token", async () => {
  for (const method of ["showModal", "close"])
    Object.defineProperty(HTMLDialogElement.prototype, method, {
      configurable: true,
      value: function (this: HTMLDialogElement) {
        this.toggleAttribute("open", method === "showModal");
      },
    });
  const calls: Record<string, unknown>[] = [];
  const token = crypto.randomUUID();
  const first = shiftDay(dayInZone("UTC"), 1);
  const done = vi.fn();
  vi.spyOn(ipc, "request").mockImplementation(async (command, data) => {
    expect(command).toBe("goal_preview");
    const body = data as Record<string, unknown>;
    calls.push(body);
    const hours = (body.arrangement as { hours: Hour[] } | undefined)?.hours ?? [];
    const saved = body.action === "schedule";
    return {
      status: saved ? "saved" : "reviewed",
      token,
      source: "",
      intent: "",
      choices: [],
      stages: [],
      steps: hours.map((_, index) => ({
        title: "Exercise " + index,
        minutes: 20,
        evidence: "",
      })),
      slots: hours.map((h, index) => ({ ...h, index, end: "19:20" })),
      gap: 0,
      confirmed: saved ? [first] : [],
      catalog: [],
      cursor: "",
    };
  });
  render(
    <ArrangeSteps
      zone="UTC"
      day={first}
      close={vi.fn()}
      expired={vi.fn()}
      done={done}
      steps={[
        {
          id: "4",
          parentId: "2",
          title: "练习20分钟",
          priority: null,
          dueAt: null,
          suggested: 2,
          state: "pending",
        },
      ]}
    />,
  );
  fireEvent.change(screen.getByLabelText("Days"), { target: { value: "7" } });
  fireEvent.click(screen.getByRole("button", { name: /Preview daily times/ }));
  expect(await screen.findByText("Exercise 6")).toBeVisible();
  expect(calls).toHaveLength(1);
  expect(calls[0]?.arrangement).toEqual({
    picks: [{ id: "4", minutes: 20, repeat: 7 }],
    hours: expect.arrayContaining([
      { day: shiftDay(first, 6), start: "19:00", end: "22:00" },
    ]),
  });
  expect(done).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Confirm schedule" }));
  await waitFor(() => expect(done).toHaveBeenCalledWith(first));
  expect(calls[1]).toEqual({
    action: "schedule",
    token,
    id: expect.any(String),
  });
});
