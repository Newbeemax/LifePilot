import type { Task, TaskApi } from "../../shared/tasks";
import { TaskList, labels } from "./TaskList";
import { Icon } from "./TaskIcon";
import { TaskForm } from "./TaskForm";
import { OutcomeForm } from "./OutcomeForm";
export type Editor = { task: Task; mode: "edit" | "outcome" };
const priorityNames = { 1: "低", 2: "中", 3: "高" };
function formatDue(iso: string) {
  const date = new Date(iso);
  return date.toLocaleString("zh-CN", {
    ...(date.getFullYear() !== new Date().getFullYear() ? { year: "numeric" } : {}),
    month: "short",
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
  });
}

/** One row owns its available actions. Each write carries the state that the user actually saw. */
export function TaskRow({
  task,
  api,
  editor,
  busy,
  change,
  setEditor,
  closeEditor,
}: {
  task: Task;
  api: TaskApi;
  editor: Editor | null;
  busy: boolean;
  change: (action: () => Promise<Task>) => Promise<boolean>;
  setEditor: (editor: Editor) => void;
  closeEditor: () => void;
}) {
  const updating = editor?.task.id === task.id;
  const closed = TaskList.closed(task);
  const next = TaskList.nextAction(task);
  const level = task.priority ?? task.suggested;
  return (
    <li data-state={task.state}>
      {updating && editor.mode === "edit" ? (
        <TaskForm
          busy={busy}
          task={task}
          cancel={closeEditor}
          save={(input) =>
            change(() => api.update(task.id, { ...input, expectedState: task.state }))
          }
        />
      ) : (
        <div className="lp-row">
          {closed ? (
            <span className="lp-done">
              {task.state === "completed" && <Icon name="check" />}
            </span>
          ) : (
            <button
              type="button"
              className="lp-tick"
              title="记录结果"
              aria-label={"记录结果 " + task.title}
              onClick={() => setEditor({ task, mode: "outcome" })}
              disabled={busy || !!editor}
            >
              <Icon name="check" />
            </button>
          )}
          <div className="lp-description">
            <h2>{task.title}</h2>
            <div className="lp-meta">
              <span className="lp-state">{labels[task.state]}</span>
              {!closed && (
                <span data-priority={level}>
                  {task.priority === null ? "建议" : ""}
                  {priorityNames[level]}优先级
                </span>
              )}
              {task.dueAt && (
                <time dateTime={task.dueAt}>
                  <Icon name="clock" />
                  {formatDue(task.dueAt)} 截止
                </time>
              )}
            </div>
          </div>
          {!closed && (
            <button
              type="button"
              className="lp-control"
              title="编辑"
              aria-label={"编辑 " + task.title}
              disabled={busy || !!editor}
              onClick={() => setEditor({ task, mode: "edit" })}
            >
              <Icon name="edit" />
            </button>
          )}
          <button
            type="button"
            className="lp-advance"
            disabled={busy || !!editor}
            onClick={() => void change(() => api.transition(task.id, next, task.state))}
          >
            <Icon name={closed ? "back" : next === "paused" ? "pause" : "start"} />
            {closed
              ? "重开"
              : next === "paused"
                ? "暂停"
                : task.state === "pending"
                  ? "开始"
                  : "继续"}
          </button>
        </div>
      )}
      {updating && editor.mode === "outcome" && (
        <OutcomeForm
          task={task}
          busy={busy}
          cancel={closeEditor}
          confirm={(state, note) =>
            void change(() => api.transition(task.id, state, task.state, note))
          }
        />
      )}
    </li>
  );
}
