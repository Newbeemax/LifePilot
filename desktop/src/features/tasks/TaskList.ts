import type { Task, TaskPage } from "../../shared/tasks";
type State = Task["state"];
export const labels = {
  pending: "待办",
  active: "进行中",
  paused: "已暂停",
  partial: "部分完成",
  completed: "已完成",
  cancelled: "已取消",
} satisfies Record<State, string>;
export const filters = {
  open: "未结束",
  active: "进行中",
  closed: "已结束",
  all: "全部",
};
export type Filter = keyof typeof filters;

/** Immutable view of loaded pages. Filter changes never discard a page or change its cursor. */
export class TaskList {
  readonly items: readonly Task[];
  readonly cursor: string | null;

  constructor(page: TaskPage = { items: [], hasMore: false, nextCursor: null }) {
    this.items = page.items;
    this.cursor = page.hasMore ? page.nextCursor : null;
  }

  static closed(task: Task) {
    return task.state === "completed" || task.state === "cancelled";
  }

  static nextAction(task: Task) {
    if (TaskList.closed(task)) return "pending";
    return task.state === "active" ? "paused" : "active";
  }

  select(filter: Filter) {
    return this.items.filter(
      (task) =>
        filter === "all" ||
        (filter === "active"
          ? task.state === "active"
          : TaskList.closed(task) === (filter === "closed")),
    );
  }

  save(task: Task, insert = false) {
    const items = insert
      ? [task, ...this.items.filter((item) => item.id !== task.id)]
      : this.items.map((item) => (item.id === task.id ? task : item));
    return new TaskList({
      items,
      hasMore: this.cursor !== null,
      nextCursor: this.cursor,
    });
  }

  append(page: TaskPage) {
    const seen = new Set(this.items.map((task) => task.id));
    return new TaskList({
      ...page,
      items: [...this.items, ...page.items.filter((item) => !seen.has(item.id))],
    });
  }
}
