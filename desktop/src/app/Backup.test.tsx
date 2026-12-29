// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, render, screen, fireEvent } from "@testing-library/react";
import { it, vi, expect, afterEach } from "vitest";
import * as ipc from "../platform/ipc";
import { Backup } from "./Backup";
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});
function open() {
  render(<Backup onSessionExpired={vi.fn()} />);
  const dialog = screen.getByRole("dialog", { hidden: true });
  Object.defineProperty(dialog, "showModal", {
    value: () => dialog.setAttribute("open", ""),
  });
  fireEvent.click(screen.getByRole("button", { name: "Backup" }));
}
it("uses only the native file dialog and keeps the workspace open on cancellation", async () => {
  const call = vi
    .spyOn(ipc, "request")
    .mockResolvedValueOnce({ status: "cancelled" })
    .mockResolvedValueOnce({ status: "saved" });
  open();
  fireEvent.click(screen.getByText("Preview restore"));
  expect(call).toHaveBeenCalledWith("transfer", { mode: "restore", locale: "en-AU" });
  await screen.findByRole("button", { name: "Export backup" });
  await vi.waitFor(() => expect(screen.getByText("Export backup")).toBeEnabled());
  fireEvent.click(screen.getByText("Export backup"));
  expect(await screen.findByText(/saved and verified/)).toBeVisible();
});
it("requires re-entry after a confirmed restore", async () => {
  vi.spyOn(ipc, "request").mockResolvedValue({ status: "restored" });
  open();
  fireEvent.click(screen.getByText("Preview restore"));
  expect(await screen.findByRole("button", { name: "Sign in again" })).toBeVisible();
  expect(screen.queryByRole("button", { name: "Close" })).toBeNull();
});
