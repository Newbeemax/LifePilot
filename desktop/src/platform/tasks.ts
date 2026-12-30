import { taskStates, type TaskApi, type Task, type TaskInput } from "../shared/tasks";
import { isRecord, request } from "./ipc";

function isId(id: unknown): id is string {
  return (
    typeof id === "string" &&
    /^[1-9]\d{0,18}$/.test(id) &&
    BigInt(id) <= 9223372036854775807n
  );
}
function isPriority(n: unknown): n is 1 | 2 | 3 {
  return n === 1 || n === 2 || n === 3;
}
function isState(value: unknown): value is Task["state"] {
  return taskStates.some((state) => value === state);
}

function readTask(value: unknown, expectedId?: string): Task {
  if (
    !isRecord(value) ||
    !isId(value.id) ||
    !(value.parentId === null || (isId(value.parentId) && value.parentId !== value.id)) ||
    (expectedId !== undefined && expectedId !== value.id) ||
    typeof value.title !== "string" ||
    !value.title.trim() ||
    !isState(value.state) ||
    !(value.priority === null || isPriority(value.priority)) ||
    !isPriority(value.suggested) ||
    !(
      value.dueAt === null ||
      (typeof value.dueAt === "string" &&
        value.dueAt.endsWith("Z") &&
        Number.isFinite(Date.parse(value.dueAt)))
    )
  ) {
    throw new Error("UNAVAILABLE");
  }
  const { id, title, state, priority, suggested, dueAt } = value;
  return { id, title, state, priority, suggested, dueAt, parentId: value.parentId };
}
function editable({ title, priority, dueAt }: TaskInput) {
  return { title, priority, dueAt };
}
/** Desktop-only gateway. Validate every reply before exposing it to a workspace. */
class DesktopTaskApi implements TaskApi {
  async list(before?: string) {
    const page = await request("list_tasks", before === undefined ? {} : { before });
    if (
      !isRecord(page) ||
      !Array.isArray(page.items) ||
      page.items.length > 50 ||
      typeof page.hasMore !== "boolean" ||
      !(page.nextCursor === null || isId(page.nextCursor))
    )
      throw new Error("UNAVAILABLE");
    const items = page.items.map((item: unknown) => readTask(item));
    if (
      page.hasMore
        ? !page.nextCursor ||
          page.nextCursor !== items.at(-1)?.id ||
          page.nextCursor === before
        : page.nextCursor !== null
    )
      throw new Error("UNAVAILABLE");
    return { items, nextCursor: page.nextCursor, hasMore: page.hasMore };
  }
  async create(input: Parameters<TaskApi["create"]>[0]) {
    return readTask(
      await request("create_task", { ...editable(input), requestKey: input.requestKey }),
    );
  }
  async update(id: string, input: Parameters<TaskApi["update"]>[1]) {
    return readTask(
      await request("update_task", {
        id,
        ...editable(input),
        expectedState: input.expectedState,
      }),
      id,
    );
  }
  async transition(
    id: string,
    state: Task["state"],
    expectedState: Task["state"],
    note?: string,
  ) {
    return readTask(
      await request("transition_task", { id, state, expectedState, note: note ?? null }),
      id,
    );
  }
}
export const tasks: TaskApi = new DesktopTaskApi();
