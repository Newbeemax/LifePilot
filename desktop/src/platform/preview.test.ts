import { afterEach, expect, it, vi } from "vitest";
import * as ipc from "./ipc";
import { PreviewSession } from "./preview";

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

it("cancels once and stops a pending poll when the modal closes", async () => {
  vi.useFakeTimers();
  const request = vi.spyOn(ipc, "request").mockResolvedValue({ status: "pending" });
  const session = new PreviewSession("goal_preview");
  const active = expect(session.send("start")).rejects.toThrow("CANCELLED");
  await vi.advanceTimersByTimeAsync(1);
  session.cancel();
  session.cancel();
  await vi.advanceTimersByTimeAsync(700);
  await active;
  expect(request.mock.calls.map(([, body]) => body)).toEqual([
    { action: "start", id: expect.any(String) },
    { action: "cancel", id: expect.any(String) },
  ]);
});

it("only polls the existing preview and stops on timeout", async () => {
  vi.useFakeTimers();
  const request = vi.spyOn(ipc, "request").mockResolvedValue({ status: "pending" });
  const session = new PreviewSession("plan_preview");
  const active = expect(session.send("generate", { text: "private" })).rejects.toThrow(
    "UNAVAILABLE",
  );
  await vi.advanceTimersByTimeAsync(42000);
  await active;
  const first = request.mock.calls[0]?.[1] as { id: string };
  expect(request.mock.calls.length).toBeGreaterThan(1);
  for (const call of request.mock.calls.slice(1)) {
    expect(call).toEqual(["plan_preview", { action: "poll", id: first.id }]);
  }
});
