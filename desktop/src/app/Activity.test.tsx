// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, render, screen, fireEvent } from "@testing-library/react";
import { it, vi, expect, afterEach } from "vitest";
import * as ipc from "../platform/ipc";
import { Activity } from "./Activity";
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

function open() {
  render(<Activity onSessionExpired={vi.fn()} />);
  const d = screen.getByRole("dialog", { hidden: true });
  Object.defineProperty(d, "showModal", { value: () => d.setAttribute("open", "") });
  fireEvent.click(screen.getByRole("button", { name: "Local activity" }));
}
const base = { running: false, idle: false, day: "2026-12-23", totals: [], excluded: [] };
it("requires both grants and a separate deletion confirmation", async () => {
  const call = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce(base)
    .mockResolvedValueOnce({
      ...base,
      running: true,
      totals: [{ app: "notes.exe", ms: 60000 }],
    })
    .mockResolvedValue(base);
  open();
  const start = await screen.findByText("Start recording");
  expect(start).toBeDisabled();
  fireEvent.click(screen.getByLabelText(/Allow foreground/));
  expect(start).toBeDisabled();
  fireEvent.click(screen.getByLabelText(/Allow recording/));
  fireEvent.click(start);
  expect(call).toHaveBeenCalledWith("activity", {
    action: "start",
    foreground: true,
    active: true,
    idle: false,
  });
  expect(await screen.findByText("notes.exe")).toBeVisible();
  fireEvent.click(screen.getByText("Clear all activity"));
  expect(call).toHaveBeenCalledTimes(2);
  fireEvent.click(screen.getByText("Confirm deletion"));
  expect(await screen.findByText("Recording off")).toBeVisible();
  expect(call).toHaveBeenLastCalledWith("activity", { action: "clear" });
});
it("blocks paths and accepts executable names before recording", async () => {
  const call = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce(base)
    .mockResolvedValue({ ...base, excluded: ["secret.exe"] });
  open();
  const input = await screen.findByLabelText("Executable name");
  fireEvent.change(input, { target: { value: "private/secret.exe" } });
  expect(screen.getByText("Exclude")).toBeDisabled();
  fireEvent.change(input, { target: { value: "secret.exe" } });
  fireEvent.click(screen.getByText("Exclude"));
  expect(await screen.findByText("secret.exe")).toBeVisible();
  expect(call).toHaveBeenLastCalledWith("activity", {
    action: "exclude",
    app: "secret.exe",
  });
});
