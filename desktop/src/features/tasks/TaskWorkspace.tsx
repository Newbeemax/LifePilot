import { useLanguage } from "../../shared/language";
import { type Ref, useImperativeHandle, useEffect, useRef, useState } from "react";
import type { Task, TaskApi, TaskInput } from "../../shared/tasks";

import { TaskList, filters, type Filter } from "./TaskList";
import { TaskDraft } from "./TaskDraft";
import { TaskForm } from "./TaskForm";
import { TaskRow, type Editor } from "./TaskRow";
import { Icon } from "./TaskIcon";
import { TaskGroups } from "../../shared/TaskGroups";
import { StepGroup } from "./StepGroup";
import "./tasks.css";

export type { Task, TaskApi, TaskInput } from "../../shared/tasks";

type Props = Readonly<{
  drafts?: (saved: () => void, disabled: boolean) => React.ReactNode;
  planSteps?: ((id: string) => void) | undefined;
  onApps?: ((task: Task) => void) | undefined;
  catalogVersion?: number;
  started?: Ref<(id: string) => void>;
  onChange?: () => void;
  onPlan?: (() => void) | undefined;
  api: TaskApi;
  zone: string;
  onSessionExpired: () => void;
}>;
const faults: Record<string, string> = {
  CONFLICT: "任务已有变化，请刷新后核对。",
  NOT_FOUND: "未找到这项任务，请刷新列表。",
  INVALID_INPUT: "请检查标题、截止时间和备注。",
};
function message(e: unknown) {
  const code = e instanceof Error ? e.message : "";
  if (code === "UNAUTHENTICATED" || code === "FORBIDDEN") return null;
  return (
    (Object.hasOwn(faults, code) && faults[code]) || "暂时无法连接本地服务，请稍后重试。"
  );
}

function QuietScene() {
  return (
    <svg width="134" height="72" viewBox="0 0 134 72" aria-hidden="true">
      <circle cx="63" cy="34" r="21" fill="#f7dc9c" />
      <path d="M4 53 35 28l11 9 6-4 28 20z" fill="#b1ded2" />
      <path d="m47 53 39-31 9 9 6-3 28 25Z" fill="#73b8a9" />
      <path d="M4 53q27-22 59-8t67 8Z" fill="#319786" />
      <path
        d="M12 57h101m-84 5h37m6 0h24M58 67h20"
        stroke="#8ccfc2"
        strokeWidth="2.3"
        strokeLinecap="round"
      />
      <path d="m94 12 23-9-9 21-4-8Z" fill="#24796f" />
      <path d="m104 16 13-13-9 21Z" fill="#6dc9bc" />
    </svg>
  );
}

/** Coordinates loading, session expiry and one write at a time for this signed-in workspace. */
export function TaskWorkspace({
  api,
  zone,
  onSessionExpired,
  catalogVersion,
  started,
  drafts,
  onApps,
  planSteps,
  onChange,
  onPlan,
}: Props) {
  const { t, locale } = useLanguage();
  const [list, setList] = useState(() => new TaskList());
  const { items: tasks, cursor } = list;
  useImperativeHandle(
    started,
    () => (id: string) => {
      setList((previous) => {
        const row = previous.items.find((item) => item.id === id);
        return row ? previous.save({ ...row, state: "active" }) : previous;
      });
    },
    [],
  );
  const [filter, setFilter] = useState<Filter>("open");
  const [editor, setEditor] = useState<Editor | null>(null);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");
  const [refresh, setRefresh] = useState(0);
  const [ready, setReady] = useState(false);
  const [draft] = useState(() => new TaskDraft());
  const lock = useRef(false);
  useEffect(() => {
    let current = true;
    async function load() {
      try {
        const page = await api.list();
        if (current) {
          setList(new TaskList(page));
          setReady(true);
        }
      } catch (reason) {
        if (!current) return;
        const detail = message(reason);
        if (detail === null) onSessionExpired();
        else setError(detail);
      } finally {
        if (current) setBusy(false);
      }
    }
    void load();
    return () => {
      current = false;
    };
  }, [api, onSessionExpired, refresh, catalogVersion]);
  function reload() {
    setBusy(true);
    setError("");
    setRefresh((n) => n + 1);
  }
  async function run(operation: () => Promise<void>) {
    if (lock.current || busy) return false;
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      await operation();
      return true;
    } catch (reason) {
      const detail = message(reason);
      if (detail === null) onSessionExpired();
      else setError(detail);
      return false;
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  function create(input: TaskInput) {
    return run(async () => {
      const added = await draft.submit(api, input);
      setList((prev) => prev.save(added, true));
      setFilter("open");
    });
  }
  function change(action: () => Promise<Task>) {
    return run(async () => {
      const result = await action();
      setList((prev) => prev.save(result));
      onChange?.();
      setEditor(null);
      if (filter === "closed" && !TaskList.closed(result)) setFilter("open");
    });
  }
  function more() {
    if (!cursor) return;
    void run(async () => {
      const page = await api.list(cursor);
      setList((prev) => prev.append(page));
    });
  }
  function closeEditor() {
    setEditor(null);
    setError("");
  }
  const shown = list.select(filter);
  const visible = new Set(shown.map((task) => task.id));
  const groups = new TaskGroups(tasks);
  const renderRow = (task: Task) => (
    <TaskRow
      key={task.id}
      task={task}
      onApps={onApps}
      api={api}
      editor={editor}
      busy={busy}
      change={change}
      setEditor={setEditor}
      onPlan={onPlan}
      closeEditor={closeEditor}
    />
  );
  const today = new Intl.DateTimeFormat(locale, {
    month: "long",
    day: "numeric",
    weekday: "long",
    timeZone: zone,
  }).format(new Date());

  return (
    <section className="lp-body" aria-label={t("任务工作空间")}>
      <div className="lp-heading">
        <h1>{t("我的任务")}</h1>
        <span>{today}</span>
        {drafts?.(
          () => {
            setFilter("open");
            reload();
            onChange?.();
          },
          busy || !!editor || !ready,
        )}
      </div>
      <TaskForm busy={busy || !!editor || !ready} save={create} />
      <div className="lp-tools">
        <div role="group" aria-label={t("筛选任务")}>
          {(Object.keys(filters) as Filter[]).map((value) => (
            <button
              key={value}
              type="button"
              disabled={!!editor}
              aria-pressed={filter === value}
              onClick={() => setFilter(value)}
            >
              {t(filters[value])}
            </button>
          ))}
        </div>
        <button
          type="button"
          className="lp-control"
          title={t("刷新任务")}
          aria-label={t("刷新任务")}
          disabled={busy || !!editor}
          onClick={reload}
        >
          <Icon name="refresh" />
        </button>
      </div>
      {error && (
        <p className="lp-alert" role="alert">
          {t(error)}
          {!editor && (
            <button type="button" onClick={reload} disabled={busy}>
              {t("刷新")}
            </button>
          )}
        </p>
      )}
      {!shown.length && !error && (
        <div className="lp-quiet">
          {busy ? (
            t("正在读取任务…")
          ) : (
            <>
              <QuietScene />
              <p>
                {tasks.length || cursor
                  ? t("这里暂时没有符合条件的任务")
                  : t("从一件小事开始")}
              </p>
              {!tasks.length && !cursor && (
                <span>{t("在上方写下任务，按 Enter 添加")}</span>
              )}
            </>
          )}
        </div>
      )}
      <ul className="lp-list" aria-busy={busy}>
        {groups.roots.map((root) => {
          const steps = groups.steps(root.id);
          if (!steps.length) return visible.has(root.id) ? renderRow(root) : null;
          return (
            <StepGroup
              key={root.id + filter}
              root={root}
              steps={steps}
              visible={visible}
              locked={busy || !!editor}
              planSteps={planSteps}
              renderRow={renderRow}
            />
          );
        })}
      </ul>
      {cursor && (
        <button
          className="lp-more"
          type="button"
          disabled={busy || !!editor}
          onClick={more}
        >
          {t("加载更多")}
        </button>
      )}
    </section>
  );
}
