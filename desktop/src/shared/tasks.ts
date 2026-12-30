import type { components } from "./contracts/java";

type Schemas = components["schemas"];
export const taskStates = [
  "pending",
  "active",
  "paused",
  "partial",
  "completed",
  "cancelled",
] as const;
export type TaskInput = {
  title: string;
  priority: 1 | 2 | 3 | null;
  dueAt: string | null;
};
export type Task = TaskInput &
  Pick<Schemas["TaskResponse"], "id"> & {
    readonly parentId?: string | null;
    state: (typeof taskStates)[number];
    suggested: 1 | 2 | 3;
  };
export type TaskPage = Omit<Schemas["TaskPageResponse"], "items"> & { items: Task[] };
/** Workspace operations. The desktop host supplies the session, never the caller. */
export type TaskApi = {
  list(before?: string): Promise<TaskPage>;
  create(input: TaskInput & { requestKey: string }): Promise<Task>;
  update(id: string, input: TaskInput & { expectedState: Task["state"] }): Promise<Task>;
  transition(
    id: string,
    state: Task["state"],
    expectedState: Task["state"],
    note?: string,
  ): Promise<Task>;
};
