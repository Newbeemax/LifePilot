// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { StrictMode } from "react";
import { afterEach, expect, it, vi } from "vitest";
import { App } from "./App";

afterEach(() => {
  cleanup();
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
