// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, render, screen, fireEvent, waitFor } from "@testing-library/react";
import { it, vi, expect, afterEach } from "vitest";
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
