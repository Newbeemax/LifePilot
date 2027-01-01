// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, render, screen, fireEvent, waitFor } from "@testing-library/react";
import { it, vi, expect, afterEach } from "vitest";
import * as ipc from "../platform/ipc";
import * as bridge from "../platform/reminder";
import { Reminders } from "./Reminders";
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});
function show(suggested = false, dirty = false) {
  const idle = { muted: false, suggestions: true, card: null };
  const call = vi
    .spyOn(bridge, "reminder")
    .mockResolvedValue(idle)
    .mockResolvedValueOnce({
      ...idle,
      card: {
        id: "7",
        taskId: "10",
        title: "Review notes",
        day: "2026-12-01",
        suggested,
      },
    });
  const onStart = vi.fn(),
    onEdit = vi.fn();
  render(
    <Reminders
      revision={0}
      onStart={onStart}
      onEdit={onEdit}
      onSessionExpired={vi.fn()}
      dirty={dirty}
    />,
  );
  return { call, onStart, onEdit };
}
it("snoozes only the displayed reminder and preserves a draft", async () => {
  const { call, onStart, onEdit } = show(false, true);
  expect(await screen.findByText("Reschedule")).toBeDisabled();
  expect(screen.queryByText("Not helpful")).toBeNull();
  fireEvent.click(screen.getByText("In 10 min"));
  expect(await screen.findByText(/check back in 10/)).toBeVisible();
  expect(call).toHaveBeenCalledWith("later", "7");
  expect(onStart).not.toHaveBeenCalled();
  expect(onEdit).not.toHaveBeenCalled();
});
it("opens the saved day without confirming a plan", async () => {
  const { onEdit } = show();
  fireEvent.click(await screen.findByText("Reschedule"));
  await waitFor(() => expect(onEdit).toHaveBeenCalledWith("2026-12-01"));
});
it("starts a smaller step without recording an outcome", async () => {
  const { onStart } = show(true);
  fireEvent.click(await screen.findByText("Try 5 min"));
  await waitFor(() => expect(onStart).toHaveBeenCalledWith("10"));
});
it("only offers explicit negative feedback for estimated times", async () => {
  const { call } = show(true);
  fireEvent.click(await screen.findByText("Not helpful"));
  await waitFor(() => expect(call).toHaveBeenCalledWith("reject", "7"));
});

it("uses one native clock and only requests display from the companion setting", async () => {
  vi.spyOn(ipc, "inDesktop").mockReturnValue(true);
  const invoke = vi.spyOn(ipc, "request").mockResolvedValue({ shown: true });
  const { call } = show();
  await screen.findByText("In 10 min");
  window.dispatchEvent(new Event("lp-reminder-poll"));
  await waitFor(() => expect(call).toHaveBeenCalledTimes(2));
  fireEvent.click(screen.getByRole("button", { name: "Reminder settings" }));
  fireEvent.click(screen.getByText("Show desktop companion"));
  expect(invoke).toHaveBeenCalledWith("show_companion", {});
  expect(await screen.findByText(/Drag the swallow/)).toBeVisible();
  cleanup();
  window.dispatchEvent(new Event("lp-reminder-poll"));
  expect(call).toHaveBeenCalledTimes(2);
});

it("exposes companion settings to the keyboard and supports Escape without sending feedback", async () => {
  vi.spyOn(ipc, "inDesktop").mockReturnValue(true);
  const { call } = show();
  await screen.findByText("In 10 min");
  const bell = screen.getByRole("button", { name: "Reminder settings" });
  bell.focus();
  fireEvent.click(bell);
  const companion = screen.getByRole("button", { name: "Show desktop companion" });
  companion.focus();
  expect(companion).toHaveFocus();
  fireEvent.keyDown(companion, { key: "Escape" });
  expect(bell).toHaveAttribute("aria-expanded", "false");
  expect(screen.queryByText("Show desktop companion")).toBeNull();
  expect(call.mock.calls).toEqual([["poll"]]);
});
