// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, render, screen, fireEvent, waitFor } from "@testing-library/react";
import { it, vi, expect, afterEach } from "vitest";
import * as ipc from "../platform/ipc";
import { TaskApps, FocusPrompt } from "./TaskApps";
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});
const base = { apps: [], trigger: null, ready: false, linkedMs: 0, card: null };
it("links a tool before enabling optional check-ins and never starts sampling", async () => {
  const linked = { ...base, apps: ["editor.exe"] };
  const request = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce(base)
    .mockResolvedValueOnce(linked)
    .mockResolvedValueOnce({ ...linked, trigger: "game.exe" })
    .mockResolvedValue(linked);
  Object.defineProperty(HTMLDialogElement.prototype, "showModal", {
    configurable: true,
    value: function (this: HTMLDialogElement) {
      this.setAttribute("open", "");
    },
  });
  render(
    <TaskApps
      task={{
        id: "2",
        title: "Draft",
        state: "pending",
        suggested: 2,
        priority: null,
        dueAt: null,
      }}
      close={vi.fn()}
      expired={vi.fn()}
    />,
  );
  const input = await screen.findByLabelText("Task app name");
  expect(screen.queryByLabelText("Check-in app name")).toBeNull();
  fireEvent.change(input, { target: { value: "C:/editor.exe" } });
  expect(screen.getByText("Link")).toBeDisabled();
  fireEvent.change(input, { target: { value: "Editor.exe" } });
  fireEvent.click(screen.getByText("Link"));
  expect(request).toHaveBeenCalledWith("focus", {
    action: "link",
    id: "2",
    app: "editor.exe",
  });
  const watch = await screen.findByLabelText("Check-in app name");
  fireEvent.change(watch, { target: { value: "editor.exe" } });
  expect(screen.getByText("Enable check-in")).toBeDisabled();
  fireEvent.change(watch, { target: { value: "game.exe" } });
  fireEvent.click(screen.getByText("Enable check-in"));
  fireEvent.click(await screen.findByText("Turn off"));
  await screen.findByText("Enable check-in");
  expect(request.mock.calls.map((c) => c[0])).toEqual([
    "focus",
    "focus",
    "focus",
    "focus",
  ]);
});
it("corrects a prompt without posting an outcome", async () => {
  vi.spyOn(ipc, "inDesktop").mockReturnValue(true);
  const request = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce({ ...base, card: { id: "9", title: "Report" } })
    .mockResolvedValue(base);
  render(<FocusPrompt revision={0} expired={vi.fn()} />);
  fireEvent.click(await screen.findByText("This is part of the task"));
  await waitFor(() => expect(screen.queryByText("Report")).toBeNull());
  expect(request).toHaveBeenCalledWith("focus", { action: "correct", id: "9" });
  expect(request.mock.calls.every((c) => c[0] === "focus")).toBe(true);
});
