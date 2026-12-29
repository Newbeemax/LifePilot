// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, render, screen, fireEvent, waitFor } from "@testing-library/react";
import { it, vi, expect, afterEach } from "vitest";
import * as ipc from "../platform/ipc";
import { TaskDrafts } from "./TaskDrafts";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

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
  const saved = vi.fn();
  render(<TaskDrafts saved={saved} expired={vi.fn()} disabled={false} />);
  fireEvent.click(screen.getByText("AI task drafts"));
  fireEvent.change(screen.getByLabelText("Task description"), {
    target: { value: "Prepare a demo" },
  });
  return saved;
}
it("keeps the breakdown editable, then confirms only the reviewed rows", async () => {
  const request = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce({ status: "pending", titles: [] })
    .mockResolvedValueOnce({ status: "ready", titles: ["Demo", "Plan", "Rehearse"] })
    .mockResolvedValue({ status: "saved", titles: [] });
  const saved = open();
  fireEvent.click(screen.getByText("Break down a goal"));
  fireEvent.click(screen.getByText("Generate preview"));
  const title = await screen.findByLabelText("Step 1", {}, { timeout: 3000 });
  expect(request).toHaveBeenCalledTimes(2);
  expect(saved).not.toHaveBeenCalled();
  fireEvent.change(title, { target: { value: "Draft slides" } });
  fireEvent.click(screen.getByLabelText("Remove Step 2"));
  fireEvent.click(screen.getByText("Confirm creation (2)"));
  await waitFor(() => expect(saved).toHaveBeenCalledTimes(1));
  expect(request).toHaveBeenLastCalledWith("draft", {
    action: "confirm",
    mode: "split",
    items: ["Demo", "Draft slides"].map((title) => ({
      title,
      dueAt: null,
      requestKey: expect.any(String),
    })),
  });
});
it("keeps the note after an outage and never saves a cancelled draft", async () => {
  const request = vi
    .spyOn(ipc, "request")
    .mockResolvedValue({ status: "unavailable", titles: [] });
  const saved = open();
  fireEvent.click(screen.getByText("Generate preview"));
  await screen.findByRole("alert");
  fireEvent.click(screen.getByText("Draft manually"));
  expect(screen.getByLabelText("Task 1")).toHaveValue("Prepare a demo");
  fireEvent.click(screen.getByText("Cancel"));
  expect(request).toHaveBeenCalledTimes(1);
  expect(saved).not.toHaveBeenCalled();
});
