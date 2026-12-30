// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { it, expect, vi, afterEach } from "vitest";
import * as ipc from "../platform/ipc";
import { AiPlan } from "./AiPlan";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});
const token = "6fa3af00-5625-42a7-9f64-a28b40401b61";
const version = "237a1cb1-6c96-4769-9412-836a980c6d19";
const row = {
  id: "p1",
  title: "Draft",
  day: "2026-12-03",
  status: "SCHEDULED",
  reason: "",
  start: "09:00",
  end: "10:00",
  due: "",
  minutes: 60,
  source: "USER",
  mode: "auto",
  optional: false,
  conflict: "",
  order: 1,
  evidence: "Draft for one hour",
};
const ready = {
  token,
  status: "ready",
  goal: "",
  remaining: 420,
  shortfall: 0,
  canSave: true,
  unassigned: false,
  suggestions: [],
  rows: [row],
};
const click = (name: string) => fireEvent.click(screen.getByRole("button", { name }));
function open() {
  Object.defineProperty(HTMLDialogElement.prototype, "showModal", {
    configurable: true,
    value: function (this: HTMLDialogElement) {
      this.setAttribute("open", "");
    },
  });
  Object.defineProperty(HTMLDialogElement.prototype, "close", {
    configurable: true,
    value: function (this: HTMLDialogElement) {
      this.removeAttribute("open");
    },
  });
  const done = vi.fn();
  render(
    <AiPlan
      day="2026-12-03"
      zone="Australia/Melbourne"
      revision={7}
      disabled={false}
      done={done}
      expired={vi.fn()}
    />,
  );
  click("AI plan preview");
  fireEvent.change(screen.getByRole("textbox"), {
    target: { value: "Draft for one hour" },
  });
  return done;
}

it("requires replanning edits and confirms only the newly reviewed version", async () => {
  const call = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce(ready)
    .mockResolvedValueOnce({
      ...ready,
      token: version,
      rows: [{ ...row, title: "Report" }],
    })
    .mockResolvedValue({ status: "saved" });
  const done = open();
  fireEvent.click(screen.getByRole("checkbox"));
  click("Generate preview");
  const input = await screen.findByLabelText("Task title p1");
  expect(call).toHaveBeenCalledWith(
    "plan_preview",
    expect.objectContaining({
      day: "2026-12-03",
      revision: 7,
      hours: [{ start: "09:00", end: "17:00" }],
    }),
  );
  fireEvent.change(input, { target: { value: "Report" } });
  expect(screen.queryByText("Confirm & save")).toBeNull();
  click("Replan");
  await screen.findByText("Confirm & save");
  expect(call.mock.calls[1]?.[1]).toMatchObject({
    action: "replan",
    token,
    edits: [{ title: "Report" }],
  });
  click("Confirm & save");
  await waitFor(() => expect(done).toHaveBeenCalledWith(true));
  expect(call.mock.calls[2]?.[1]).toEqual({
    id: expect.any(String),
    action: "confirm",
    token: version,
  });
});

it("keeps the note after model failure and cancels a manual offer without saving", async () => {
  const call = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce({ status: "unavailable" })
    .mockResolvedValueOnce({ status: "cancelled" })
    .mockResolvedValueOnce({ ...ready, unassigned: true })
    .mockResolvedValue({ status: "cancelled" });
  const done = open();
  click("Generate preview");
  await screen.findByRole("alert");
  expect(screen.getByRole("textbox")).toHaveValue("Draft for one hour");
  click("Use lines");
  expect(await screen.findByText("Confirm & save")).toBeDisabled();
  fireEvent.click(screen.getByLabelText(/Some text was unmatched/));
  expect(screen.getByText("Confirm & save")).toBeEnabled();
  click("Cancel");
  expect(call.mock.calls.map((c) => (c[1] as { action: string }).action)).toEqual([
    "generate",
    "cancel",
    "manual",
    "cancel",
  ]);
  expect(done).not.toHaveBeenCalled();
});

it("locks stale offers and refreshes without resubmitting", async () => {
  const call = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce(ready)
    .mockRejectedValueOnce(new Error("CONFLICT"))
    .mockResolvedValue({ status: "cancelled" });
  const done = open();
  click("Use lines");
  await screen.findByText("Confirm & save");
  click("Confirm & save");
  await screen.findByText("Close and refresh");
  click("Close and refresh");
  expect(done).toHaveBeenCalledWith(false);
  expect(call).toHaveBeenCalledTimes(3);
});

it("a lost response can be retried only with the same token", async () => {
  const call = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce(ready)
    .mockRejectedValueOnce(new Error("UNAVAILABLE"))
    .mockResolvedValue({ status: "saved" });
  const done = open();
  click("Generate preview");
  await screen.findByText("Confirm & save");
  click("Confirm & save");
  await screen.findByText("Retry confirmation");
  expect(screen.getByLabelText("Task title p1")).toBeDisabled();
  click("Retry confirmation");
  await waitFor(() => expect(done).toHaveBeenCalledWith(true));
  expect(call.mock.calls[1]).toEqual(call.mock.calls[2]);
});

it("closing a pending request ignores late results", async () => {
  let finish: (data: unknown) => void = () => {};
  const pending = new Promise<unknown>((resolve) => {
    finish = resolve;
  });
  const call = vi
    .spyOn(ipc, "request")
    .mockReturnValueOnce(pending)
    .mockResolvedValue({ status: "cancelled" });
  const done = open();
  click("Generate preview");
  click("Cancel");
  finish(ready);
  await waitFor(() => expect(call).toHaveBeenCalledTimes(2));
  expect(call.mock.calls[1]?.[1]).toMatchObject({ action: "cancel" });
  expect(done).not.toHaveBeenCalled();
  click("AI plan preview");
  expect(screen.queryByText("Confirm & save")).toBeNull();
});

it("a blocked time remains unsavable until a reviewed adjustment", async () => {
  const call = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce({
      ...ready,
      rows: [{ ...row, status: "REVIEW", reason: "MISSING_DURATION" }],
      canSave: false,
    })
    .mockResolvedValue(ready);
  open();
  click("Generate preview");
  expect(await screen.findByText("Confirm & save")).toBeDisabled();
  fireEvent.change(screen.getByLabelText("Schedule mode p1"), {
    target: { value: "manual" },
  });
  fireEvent.change(screen.getByLabelText("Minutes"), { target: { value: "25" } });
  click("Replan");
  expect(await screen.findByText("Confirm & save")).toBeEnabled();
  expect(call.mock.calls[1]?.[1]).toMatchObject({
    action: "replan",
    edits: [{ mode: "manual", minutes: 25 }],
  });
});
