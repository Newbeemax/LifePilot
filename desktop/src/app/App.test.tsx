// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { tasks } from "../platform/tasks";
import * as bridge from "../platform/login";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { StrictMode } from "react";
import { afterEach, expect, it, vi } from "vitest";
import { App } from "./App";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it("renders one accessible product heading and the supplied version", () => {
  render(<App version="2.3.4" />);

  expect(screen.getByRole("main")).toContainElement(
    screen.getByRole("heading", { level: 1, name: "LifePilot" }),
  );
  expect(screen.getByText("DESKTOP · 2.3.4")).toBeVisible();
  expect(screen.queryByRole("img")).not.toBeInTheDocument();
});

it("mounts the shell in strict mode without a backend or a Tauri bridge", () => {
  const request = vi.fn();
  vi.stubGlobal("fetch", request);
  const { unmount } = render(
    <StrictMode>
      <App version={__APP_VERSION__} />
    </StrictMode>,
  );
  expect(screen.getByText("DESKTOP · " + __APP_VERSION__)).toBeVisible();
  unmount();
  expect(request).not.toHaveBeenCalled();
});

// Credentials must travel through the host. No browser HTTP or persisted form values.
it("opens the workspace after a successful login", async () => {
  const list = vi
    .spyOn(tasks, "list")
    .mockResolvedValue({ items: [], nextCursor: null, hasMore: false });
  const submit = vi
    .spyOn(bridge, "login")
    .mockResolvedValueOnce({ username: "tester", zone: "UTC" });
  render(<App version="1" />);
  fireEvent.change(screen.getByLabelText("Username"), { target: { value: " tester " } });
  fireEvent.change(screen.getByLabelText("Password"), { target: { value: " private " } });
  fireEvent.click(screen.getByRole("button", { name: "Sign in" }));
  expect(await screen.findByText(/tester/)).toBeVisible();
  expect(list).toHaveBeenCalled();
  expect(submit).toHaveBeenCalledWith({ username: "tester", password: " private " });
  expect(screen.queryByLabelText("Password")).not.toBeInTheDocument();
});
it("shows a generic error and permits another attempt", async () => {
  vi.spyOn(bridge, "login").mockRejectedValueOnce(new Error("UNAUTHENTICATED"));
  render(<App version="1" />);
  fireEvent.change(screen.getByLabelText("Username"), { target: { value: "tester" } });
  fireEvent.change(screen.getByLabelText("Password"), { target: { value: "incorrect" } });
  fireEvent.click(screen.getByRole("button", { name: "Sign in" }));
  expect(await screen.findByRole("alert")).toHaveTextContent(
    "Incorrect username or password",
  );
  expect(screen.getByRole("button", { name: "Sign in" })).toBeEnabled();
});

it("returns to sign-in when the workspace session has expired", async () => {
  vi.spyOn(bridge, "login").mockResolvedValue({ username: "tester", zone: "UTC" });
  vi.spyOn(tasks, "list").mockRejectedValue(new Error("UNAUTHENTICATED"));
  render(<App version="1" />);
  fireEvent.change(screen.getByLabelText("Username"), { target: { value: "tester" } });
  fireEvent.change(screen.getByLabelText("Password"), { target: { value: "private" } });
  fireEvent.click(screen.getByRole("button", { name: "Sign in" }));
  expect(
    await screen.findByText("Your session has expired. Please sign in again."),
  ).toBeVisible();
  expect(screen.getByLabelText("Password")).toHaveValue("");
});
