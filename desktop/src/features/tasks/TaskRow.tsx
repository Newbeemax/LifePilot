import { useLanguage } from "../../shared/language";
import type { Task, TaskApi } from "../../shared/tasks";
import { TaskList, labels } from "./TaskList";
import { Icon } from "./TaskIcon";
import { TaskForm } from "./TaskForm";
import { OutcomeForm } from "./OutcomeForm";
export type Editor = { task: Task; mode: "edit" | "outcome" };
const priorityNames = { 1: "低", 2: "中", 3: "高" };
function formatDue(iso: string, locale: string) {
  const date = new Date(iso);
  return date.toLocaleString(locale, {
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
  onApps,
  editor,
  busy,
  change,
  setEditor,
  onPlan,
  closeEditor,
}: {
  task: Task;
  api: TaskApi;
  onApps?: ((task: Task) => void) | undefined;
  editor: Editor | null;
  busy: boolean;
  change: (action: () => Promise<Task>) => Promise<boolean>;
  setEditor: (editor: Editor) => void;
  onPlan?: (() => void) | undefined;
  closeEditor: () => void;
}) {
  const { t, en, locale } = useLanguage();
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
              title={t("记录结果")}
              aria-label={t("记录结果") + " " + task.title}
              onClick={() => setEditor({ task, mode: "outcome" })}
              disabled={busy || !!editor}
            >
              <Icon name="check" />
            </button>
          )}
          <div className="lp-description">
            <h2>{task.title}</h2>
            <div className="lp-meta">
              <span className="lp-state">{t(labels[task.state])}</span>
              {!closed && (
                <span data-priority={level}>
                  {en
                    ? (task.priority === null ? "Suggested · " : "") +
                      t(priorityNames[level]) +
                      " priority"
                    : (task.priority === null ? "建议" : "") +
                      priorityNames[level] +
                      "优先级"}
                </span>
              )}
              {onApps && (
                <button
                  type="button"
                  className="task-apps-button"
                  disabled={busy || !!editor}
                  aria-haspopup="dialog"
                  aria-label={(en ? "Linked apps for " : "关联应用 ") + task.title}
                  onClick={() => onApps(task)}
                >
                  <svg
                    aria-hidden="true"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeLinecap="round"
                    strokeWidth="2"
                  >
                    <path d="M9 15l6-6M7 11l-2 2a4 4 0 0 0 6 6l2-2M11 7l2-2a4 4 0 0 1 6 6l-2 2" />
                  </svg>
                  {en ? "Linked apps" : "关联应用"}
                </button>
              )}
              {task.dueAt && (
                <time dateTime={task.dueAt}>
                  <Icon name="clock" />
                  {en ? "Due " : ""}
                  {formatDue(task.dueAt, locale)}
                  {en ? "" : " 截止"}
                </time>
              )}
            </div>
          </div>
          {!closed && (
            <button
              type="button"
              className="lp-control"
              title={t("编辑")}
              aria-label={t("编辑") + " " + task.title}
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
              ? t("重开")
              : next === "paused"
                ? t("暂停")
                : task.state === "pending"
                  ? t("开始")
                  : t("继续")}
          </button>
        </div>
      )}
      {updating && editor.mode === "outcome" && (
        <OutcomeForm
          task={task}
          busy={busy}
          cancel={closeEditor}
          onPlan={onPlan}
          onTry={() => void change(() => api.transition(task.id, "active", task.state))}
          confirm={(state, note) =>
            void change(() => api.transition(task.id, state, task.state, note))
          }
        />
      )}
    </li>
  );
}
