import type { Task } from "./tasks";

/** Preserve the newest-first position of each group. Within a batch the database
 * assigns IDs in the order the user confirmed. Keep 64-bit identifiers intact. */
export class TaskGroups {
  readonly roots: Task[] = [];
  private readonly children = new Map<string, Task[]>();
  constructor(rows: readonly Task[]) {
    const byId = new Map(rows.map((task) => [task.id, task]));
    const seen = new Set<string>();
    for (const task of rows) {
      const parent = task.parentId ? byId.get(task.parentId) : undefined;
      // An absent parent must never make a task disappear from the workspace.
      const root = parent && !parent.parentId ? parent : task;
      if (!seen.has(root.id)) {
        this.roots.push(root);
        seen.add(root.id);
      }
      if (root !== task) {
        const group = this.children.get(root.id) ?? [];
        group.push(task);
        this.children.set(root.id, group);
      }
    }
    for (const group of this.children.values())
      group.sort((a, b) => (BigInt(a.id) < BigInt(b.id) ? -1 : 1));
  }
  steps(id: string): readonly Task[] {
    return this.children.get(id) ?? [];
  }
}
