import { TaskGroups } from "../../shared/TaskGroups";
import { StepPicker } from "./StepPicker";
import { useEffect, useRef, useState, useImperativeHandle, type Ref } from "react";
import type { PlanApi, Day } from "../../shared/plans";
import type { Task, TaskApi } from "../../shared/tasks";
import { useLanguage } from "../../shared/language";
import { PlanDraft, dayInZone, shiftDay, closed } from "./PlanDraft";
import { Scheduler } from "./Scheduler";
import { PlanRow } from "./PlanRow";
import "./plans.css";

type Props = {
  arrange?: (
    steps: readonly Task[],
    day: string,
    close: () => void,
    done: (first: string) => void,
  ) => React.ReactNode;
  smartPlan?: (
    day: string,
    revision: number,
    disabled: boolean,
    refresh: (saved: boolean) => void,
  ) => React.ReactNode;
  initialGoal?: string | undefined;
  chooseGoal?: Ref<(id: string) => void>;
  initialDay?: string | undefined;
  onSaved?: () => void;
  active: boolean;
  api: PlanApi;
  tasks: TaskApi;
  zone: string;
  onSessionExpired: () => void;
  onDraft: (locked: boolean) => void;
};
type Snapshot = { draft: PlanDraft; catalog: Map<string, Task>; next: Day | null };
type Gap = { shortfall: number; waiting: number };

/** Fetch all pages so earlier tasks and closed rows remain identifiable on historical plans. */
async function catalog(api: TaskApi, alive: () => boolean) {
  const index = new Map<string, Task>();
  let cursor: string | undefined;
  do {
    const page = await api.list(cursor);
    for (const task of page.items) index.set(task.id, task);
    cursor = page.nextCursor ?? undefined;
  } while (cursor && alive());
  return index;
}
function expiry(e: unknown) {
  return e instanceof Error && ["UNAUTHENTICATED", "FORBIDDEN"].includes(e.message);
}
/** Only the confirm action writes to MySQL. The second day is read before previewing a move. */
export function PlanWorkspace({
  arrange,
  smartPlan,
  initialDay,
  initialGoal,
  chooseGoal,
  onSaved,
  active,
  api,
  tasks,
  zone,
  onSessionExpired,
  onDraft,
}: Props) {
  const { text: l, locale, t } = useLanguage();
  const today = dayInZone(zone);
  const [day, setDay] = useState(initialDay ?? today);
  const [reload, setReload] = useState(0);
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null);
  const [selected, setSelected] = useState(initialGoal ?? "");
  useImperativeHandle(chooseGoal, () => setSelected, []);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState("");
  const [saved, setSaved] = useState(false);
  const [windowOpen, setWindowOpen] = useState(false);
  const [from, setFrom] = useState("09:00");
  const [to, setTo] = useState("17:00");
  const [gap, setGap] = useState<Gap | null>(null);
  const lock = useRef(false);
  useEffect(() => {
    if (!active) return;
    let live = true;
    async function load() {
      const result = await api.load(day);
      if (!live) return;
      const index = await catalog(tasks, () => live);
      // On return from the Tasks tab, refresh labels and eligibility without replacing a draft.
      if (live)
        setSnapshot((previous) =>
          previous
            ? { ...previous, catalog: index }
            : { draft: new PlanDraft(result), catalog: index, next: null },
        );
    }
    void load().catch((e: unknown) => {
      if (live) {
        if (expiry(e)) onSessionExpired();
        else setFailed("UNAVAILABLE");
      }
    });
    return () => {
      live = false;
    };
  }, [active, api, day, tasks, reload, onSessionExpired]);
  const draft = snapshot?.draft;
  const dirty = !!draft?.dirty;
  useEffect(() => {
    onDraft(dirty || busy);
  }, [onDraft, dirty, busy]);
  const issue = draft?.issue;
  const list = snapshot?.catalog;
  const groups = new TaskGroups([...(list?.values() ?? [])]);
  const eligible = groups.roots
    .flatMap((root) => [root, ...groups.steps(root.id)])
    .filter((task) => !closed(task));
  const available =
    eligible.find((task) => task.id === selected)?.id ??
    eligible.find((task) => task.parentId === selected)?.id ??
    eligible[0]?.id ??
    "";
  const parent = list?.get(available)?.parentId ?? available;
  const steps = groups.steps(parent);
  const label = (id: string) => {
    const item = list?.get(id);
    const root = item?.parentId ? list?.get(item.parentId) : undefined;
    return item
      ? (root ? root.title + " › " : "") + item.title
      : l("任务 #", "Task #") + id;
  };
  const alerts: Record<string, string> = {
    time: l(
      "请同时填写起止时间，结束时间应晚于开始时间。",
      "Enter both times, with the end later than the start.",
    ),
    overlap: l(
      "时间有重叠，请调整时段或清空其中一个时段。",
      "Two time slots overlap. Adjust or clear one slot.",
    ),
    capacity: l("每天最多安排 100 项。", "Each day can hold up to 100 entries."),
    SAME_DAY: l("请选择其他日期。", "Choose a different date."),
    CAPACITY: l(
      "目标日期的计划已满，请减少移入数量。",
      "The chosen day is full. Move fewer entries.",
    ),
    CONFLICT: l(
      "计划或任务已更新。请重新加载后再调整，当前草稿尚未保存。",
      "A plan or task changed. Reload before editing again. Your draft has not been saved.",
    ),
    INVALID_INPUT: l(
      "请检查日期和时间。时段须在同一天，且避开夏令时切换时的无效或重复时间。",
      "Check the date and times. Use one day and avoid missing or repeated daylight saving times.",
    ),
    DURATION: l(
      "预计用时应为 1 至 1439 分钟的整数。",
      "Use whole durations of 1 to 1439 minutes.",
    ),
    UNAVAILABLE: t("暂时无法连接本地服务，请稍后重试。"),
  };
  function navigate(value: string) {
    if (
      !/^\d{4}-\d{2}-\d{2}$/.test(value) ||
      value < "1001-01-01" ||
      value > "9998-12-31"
    )
      return;
    setSnapshot(null);
    setFailed("");
    setSaved(false);
    setDay(value);
    setReload((n) => n + 1);
    setGap(null);
    // Preserve the selected goal when choosing the day for its steps.
  }
  function update(next: PlanDraft, nextDay = snapshot?.next ?? null) {
    if (snapshot) setSnapshot({ ...snapshot, draft: next, next: nextDay });
    setSaved(false);
    setFailed("");
    setGap(null);
  }
  function failure(e: unknown) {
    if (expiry(e)) onSessionExpired();
    else
      setFailed(
        e instanceof Error && Object.hasOwn(alerts, e.message)
          ? e.message
          : "UNAVAILABLE",
      );
  }
  async function run(action: () => Promise<void>) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setFailed("");
    setSaved(false);
    try {
      await action();
    } catch (e) {
      failure(e);
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  function preview() {
    if (!snapshot) return;
    try {
      const result = new Scheduler(snapshot.catalog).preview(snapshot.draft, from, to);
      update(result.draft);
      setGap(result);
    } catch (e) {
      failure(e);
    }
  }
  function move(index: number) {
    if (!draft) return;
    void run(async () => {
      const target = snapshot?.next ?? (await api.load(shiftDay(day, 1)));
      if (target.items.length + draft.moved.length >= 100) throw new Error("CAPACITY");
      update(draft.defer(index), target);
    });
  }
  function destination(value: string) {
    if (
      !draft ||
      value === snapshot?.next?.day ||
      value < "1001-01-01" ||
      value > "9998-12-31"
    )
      return;
    void run(async () => {
      if (value === day) throw new Error("SAME_DAY");
      const target = await api.load(value);
      if (target.items.length + draft.moved.length > 100) throw new Error("CAPACITY");
      update(draft, target);
    });
  }
  function confirm() {
    if (!draft || !dirty || issue) return;
    void run(async () => {
      const [current] = await api.confirm(draft.batch(snapshot?.next ?? null));
      if (!current) throw new Error("UNAVAILABLE");
      update(new PlanDraft(current), null);
      setSaved(true);
      onSaved?.();
    });
  }
  const dateLabel = new Intl.DateTimeFormat(locale, {
    weekday: "short",
    month: "short",
    day: "numeric",
    timeZone: "UTC",
  }).format(new Date(day + "T12:00:00Z"));
  return (
    <section className="lp-body planner" aria-label={t("每日计划")}>
      <div className="planner-title">
        <h1>{t("每日计划")}</h1>
        <fieldset className="date-bar" disabled={dirty || busy}>
          <button
            type="button"
            aria-label={l("前一天", "Previous day")}
            disabled={day === "1001-01-01"}
            onClick={() => navigate(shiftDay(day, -1))}
          >
            ‹
          </button>
          <input
            type="date"
            aria-label={l("计划日期", "Plan date")}
            value={day}
            min="1001-01-01"
            max="9998-12-31"
            onChange={(e) => navigate(e.target.value)}
          />
          <button
            type="button"
            aria-label={l("后一天", "Next day")}
            disabled={day === "9998-12-31"}
            onClick={() => navigate(shiftDay(day, 1))}
          >
            ›
          </button>
          <button type="button" onClick={() => navigate(today)}>
            {l("今天", "Today")}
          </button>
        </fieldset>
      </div>
      {draft &&
        list &&
        smartPlan?.(
          day,
          draft.saved.revision,
          dirty || busy || day < today || day > shiftDay(today, 6),
          (ok) => {
            navigate(day);
            setSaved(ok);
            if (ok) onSaved?.();
          },
        )}
      {draft && list && (
        <fieldset disabled={busy} className="plan-editor">
          <div className="plan-compose">
            <select
              aria-label={l("选择任务", "Choose task")}
              value={available}
              onChange={(e) => setSelected(e.target.value)}
              disabled={!eligible.length}
            >
              {!eligible.length && (
                <option value="">
                  {l("请先在任务页添加待办", "Add an open task in Tasks first")}
                </option>
              )}
              {eligible.map((task) => (
                <option key={task.id} value={task.id}>
                  {label(task.id)}
                </option>
              ))}
            </select>
            <button
              className="lp-primary"
              disabled={!available || draft.slots.length >= 100}
              onClick={() => update(draft.add(available))}
            >
              {steps.length && available === parent
                ? l("仅加主任务", "Add goal only")
                : l("加入计划", "Add to plan")}
            </button>
          </div>
          {steps.length > 0 && (
            <StepPicker
              key={day + ":" + parent}
              title={label(parent)}
              steps={steps}
              arrange={
                arrange &&
                ((selectedSteps, close) =>
                  arrange(selectedSteps, day, close, (first) => {
                    navigate(first);
                    setSaved(true);
                    onSaved?.();
                  }))
              }
              draft={draft}
              update={update}
            />
          )}
          <div className="plan-info">
            <span>
              {dateLabel} · {draft.slots.length}
              {l(" 项", draft.slots.length === 1 ? " task" : " tasks")} · {zone}
            </span>
            <button aria-expanded={windowOpen} onClick={() => setWindowOpen(!windowOpen)}>
              {l("智能排程", "Auto-schedule")} {windowOpen ? "−" : "+"}
            </button>
          </div>
          {windowOpen && (
            <div className="plan-window">
              <div>
                <label>
                  {l("可用时段", "Available from")}{" "}
                  <input
                    type="time"
                    value={from}
                    onChange={(e) => setFrom(e.target.value)}
                  />
                </label>
                <label>
                  {l("至", "to")}{" "}
                  <input type="time" value={to} onChange={(e) => setTo(e.target.value)} />
                </label>
                <button
                  className="plan-secondary"
                  disabled={(!!issue && issue !== "overlap") || !draft.slots.length}
                  onClick={preview}
                >
                  {l("预览安排", "Preview")}
                </button>
              </div>
              <p>
                {l(
                  "保留手动时段，按截止时间和优先级安排其余任务。预计分钟数仅用于本次排程。",
                  "Manual slots stay fixed. Other tasks use deadlines and priority. Durations apply to this preview only.",
                )}
              </p>
            </div>
          )}
          {gap && gap.waiting > 0 && (
            <p role="status" className="plan-warning">
              {gap.shortfall
                ? l(
                    "还差 " + gap.shortfall + " 分钟。",
                    "Short by " + gap.shortfall + " min. ",
                  )
                : l("没有足够的连续时段。", "No continuous slot fits. ")}
              {l(
                "可延长可用时段重新预览，或保留 " + gap.waiting + " 项不定时。",
                "Extend the window and preview again, or leave " +
                  gap.waiting +
                  " unscheduled.",
              )}
            </p>
          )}
          {!draft.slots.length && !draft.moved.length && (
            <div className="plan-empty">
              <svg viewBox="0 0 78 62" width="76" fill="none" aria-hidden="true">
                <circle cx="50" cy="28" r="26" fill="#fbe3a7" />
                <rect
                  x="7"
                  y="10"
                  width="54"
                  height="47"
                  rx="10"
                  fill="#e0f3ea"
                  stroke="#52988a"
                  strokeWidth="2"
                />
                <path
                  d="M8 24h52M20 6v10m27-10v10M24 38l7 7 13-14"
                  stroke="#197368"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  strokeWidth="3"
                />
              </svg>
              <h2>{l("这一天还没有安排", "Nothing planned yet")}</h2>
              <p>
                {l(
                  "选择任务加入计划，可以只排顺序，稍后再定时间。",
                  "Add tasks in order. Times are optional.",
                )}
              </p>
            </div>
          )}
          <ol>
            {draft.slots.map((item, index) => (
              <PlanRow
                key={index + "-" + item.taskId}
                index={index}
                draft={draft}
                task={list.get(item.taskId)}
                title={label(item.taskId)}
                scheduling={windowOpen}
                update={update}
                move={move}
              />
            ))}
          </ol>
          {draft.moved.length > 0 && (
            <div className="plan-moves">
              <label>
                <strong>{l("移至其他日期，不指定时间", "Move without times to")}</strong>{" "}
                <input
                  aria-label={l("改期日期", "Destination date")}
                  type="date"
                  min="1001-01-01"
                  max="9998-12-31"
                  value={snapshot?.next?.day ?? ""}
                  onChange={(e) => destination(e.target.value)}
                />
              </label>
              {draft.moved.map((item, i) => (
                <div key={i}>
                  <span>{label(item.taskId)}</span>
                  <button
                    onClick={() =>
                      update(
                        draft.undoMove(i),
                        draft.moved.length === 1 ? null : (snapshot?.next ?? null),
                      )
                    }
                  >
                    {l("撤回", "Undo")}
                  </button>
                </div>
              ))}
            </div>
          )}
        </fieldset>
      )}
      {(issue || failed) && (
        <div className="plan-warning" role="alert">
          {alerts[issue ?? failed]}
          {(failed === "CONFLICT" || !draft) && (
            <button onClick={() => navigate(day)}>
              {dirty ? l("放弃草稿并刷新", "Discard and refresh") : t("刷新")}
            </button>
          )}
        </div>
      )}
      {!draft && !failed && <p>{l("正在读取计划…", "Loading plan…")}</p>}
      {draft && (
        <footer className="plan-actions">
          <span role="status">
            {dirty
              ? l("草稿未保存", "Unsaved draft")
              : saved
                ? l("计划已保存", "Plan saved")
                : draft.saved.revision
                  ? l("已保存 · 版本 ", "Saved · v") + draft.saved.revision
                  : l("暂无已保存的计划", "No saved plan")}
          </span>
          {dirty ? (
            <>
              <button
                disabled={busy}
                onClick={() => update(new PlanDraft(draft.saved), null)}
              >
                {l("放弃修改", "Discard")}
              </button>
              <button
                className="lp-primary"
                disabled={
                  busy || !!issue || ["CONFLICT", "SAME_DAY", "CAPACITY"].includes(failed)
                }
                onClick={confirm}
              >
                {busy ? l("处理中…", "Working…") : l("确认计划", "Confirm plan")}
              </button>
            </>
          ) : (
            <button disabled={busy} onClick={() => navigate(day)}>
              {t("刷新")}
            </button>
          )}
        </footer>
      )}
    </section>
  );
}
