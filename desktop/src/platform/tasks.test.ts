import { beforeEach, expect, it, vi } from "vitest";
import { tasks } from "./tasks";
import type { Task } from "../shared/tasks";

const invoke = vi.hoisted(() => vi.fn());
vi.mock("@tauri-apps/api/core", () => ({ isTauri: () => true, invoke }));
const task: Task = {
  id: "9223372036854775807",
  title: "准备讲稿",
  parentId: null,
  state: "pending",
  priority: null,
  suggested: 2,
  dueAt: null,
};
const input = { title: task.title, priority: null, dueAt: null };
beforeEach(() => {
  invoke.mockReset();
});

function success(data: unknown) {
  invoke.mockImplementationOnce(async (_command, { requestId }) => ({
    version: 1,
    requestId,
    ok: true,
    data,
  }));
}

it("keeps task ids as strings and strips unrelated data", async () => {
  success({
    items: [{ ...task, privateField: "must stay native" }],
    nextCursor: task.id,
    hasMore: true,
  });
  expect(await tasks.list()).toEqual({
    items: [task],
    nextCursor: task.id,
    hasMore: true,
  });
  success({ items: [], nextCursor: null, hasMore: false });
  await tasks.list(task.id);
  expect(invoke).toHaveBeenLastCalledWith(
    "list_tasks",
    expect.objectContaining({ args: { before: task.id } }),
  );
});

it("uses separate transport and create keys and projects only editable fields", async () => {
  const requestKey = crypto.randomUUID();
  const extended = { ...input, requestKey, subject: "other", state: "completed" };
  success(task);
  success(task);
  await tasks.create(extended);
  await tasks.create(extended);
  const [first, second] = invoke.mock.calls;
  expect(first?.[1].args).toEqual({ ...input, requestKey });
  expect(first?.[1].requestId).not.toEqual(second?.[1].requestId);
  expect(second?.[1].args.requestKey).toBe(requestKey);
});

it("sends the expected state with edits and confirmation actions", async () => {
  success(task);
  await tasks.update(task.id, { ...input, expectedState: "pending" });
  expect(invoke).toHaveBeenLastCalledWith(
    "update_task",
    expect.objectContaining({
      args: { ...input, id: task.id, expectedState: "pending" },
    }),
  );
  success({ ...task, state: "completed" });
  await tasks.transition(task.id, "completed", "pending", "已交付");
  expect(invoke).toHaveBeenLastCalledWith(
    "transition_task",
    expect.objectContaining({
      args: { id: task.id, state: "completed", expectedState: "pending", note: "已交付" },
    }),
  );
});

it("does not expose raw transport errors and rejects unrelated responses", async () => {
  invoke.mockRejectedValueOnce(new Error("private detail"));
  await expect(tasks.list()).rejects.toThrow("UNAVAILABLE");
  invoke.mockResolvedValueOnce({
    ok: true,
    version: 1,
    requestId: "unrelated",
    data: task,
  });
  await expect(tasks.transition(task.id, "active", "pending")).rejects.toThrow(
    "UNAVAILABLE",
  );
  invoke.mockImplementationOnce(async (_cmd, { requestId }) => ({
    ok: false,
    version: 1,
    requestId,
    error: { code: "UNAUTHENTICATED" },
  }));
  await expect(tasks.list()).rejects.toThrow("UNAUTHENTICATED");
});

it("rejects unsafe IDs, invalid fields and nonadvancing pages", async () => {
  for (const item of [
    { ...task, id: 123 },
    { ...task, id: "9223372036854775808" },
    { ...task, dueAt: "tomorrow" },
    { ...task, parentId: task.id },
    { ...task, parentId: 1 },
    { ...task, state: "removed" },
    { ...task, priority: 9 },
  ]) {
    success({ items: [item], nextCursor: null, hasMore: false });
    await expect(tasks.list()).rejects.toThrow("UNAVAILABLE");
  }
  success({ items: [task], nextCursor: task.id, hasMore: true });
  await expect(tasks.list(task.id)).rejects.toThrow("UNAVAILABLE");
});
