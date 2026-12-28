import type { TaskInput, TaskApi } from "../../shared/tasks";

/** Keep an idempotency key only for an unchanged draft with an uncertain response. */
export class TaskDraft {
  private pending?: { input: string; key: string };

  async submit(api: TaskApi, input: TaskInput) {
    const serialized = JSON.stringify(input);
    if (this.pending?.input !== serialized)
      this.pending = { input: serialized, key: crypto.randomUUID() };
    const added = await api.create({ ...input, requestKey: this.pending.key });
    delete this.pending;
    return added;
  }
}
