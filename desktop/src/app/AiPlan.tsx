import { useEffect, useRef, useState } from "react";
import {
  PlanPreviewService,
  type Edit,
  type Hours,
  type Review,
  type Row,
} from "../platform/planPreview";
import { useLanguage } from "../shared/language";
import "./ai-plan.css";

type Props = {
  note?: string | undefined;
  consumed?: () => void;
  day: string;
  revision: number;
  zone: string;
  disabled: boolean;
  expired: () => void;
  done: (saved: boolean) => void;
};
type Local = (zh: string, en: string) => string;
const initial = () => [{ start: "09:00", end: "17:00" }];
function describe(row: Row, l: Local) {
  const messages: Record<string, string> = {
    SCHEDULED: row.start + " – " + row.end,
    ORDERED: l("不指定时间", "Untimed"),
    SKIPPED: l("本次跳过", "Excluded"),
    OTHER_DAY: l("日期不符", "Different date") + " · " + row.day,
    TENTATIVE: l("待确认的活动", "Tentative activity"),
    MISSING_DURATION: l("缺少时长", "Duration needed"),
    AMBIGUOUS_DEADLINE: l("截止时间待确认", "Check deadline"),
    AMBIGUOUS_TIME: l("时间有歧义", "Check time"),
    DEADLINE_CONFLICT: l("与截止时间冲突", "Deadline conflict"),
    DEADLINE: l("截止前无空档", "No gap before deadline"),
    FIXED_OVERLAP: l("时段重叠", "Overlap") + " · " + row.conflict,
    WINDOW_TOO_SHORT: l("时间窗口不足", "Window too short"),
    PREDECESSOR: l("请先调整前序步骤", "Check earlier step"),
    PAST_START: l("开始时间已过", "Start has passed"),
    OUTSIDE_AVAILABILITY: l("超出可用时间", "Outside availability"),
    FRAGMENTED: l("没有连续空档", "No continuous gap"),
    OVER_CAPACITY: l("时间不足", "Not enough time"),
    DAY_LIMIT: l("已达每日上限", "Daily limit reached"),
    OVERNIGHT: l("跨午夜", "Overnight interval"),
    REPEATED_LOCAL_TIME: l("夏令时重复时刻", "Repeated local time"),
    MISSING_LOCAL_TIME: l("夏令时跳过的时刻", "Skipped local time"),
    OUTSIDE_HORIZON: l("超出未来七天", "Outside seven days"),
    UNVERIFIED_EVIDENCE: l("无法核实原文", "Unverified evidence"),
    INVALID_DURATION: l("用时无效", "Invalid duration"),
  };
  return (
    messages[row.reason || row.status] ?? l("需核对日期或时间", "Review date or time")
  );
}
function editFor(row: Row): Edit {
  return {
    id: row.id,
    title: row.title,
    mode: row.mode,
    minutes: row.minutes || 30,
    start: "",
    due: row.due.slice(11, 16),
  };
}
function ReviewItem({
  row,
  value,
  change,
  changed,
}: {
  row: Row;
  value: Edit;
  change: (patch: Partial<Edit>) => void;
  changed: boolean;
}) {
  const { text: l } = useLanguage();
  const name = row.id;
  return (
    <article
      className="ai-item"
      data-warning={!changed && !["SCHEDULED", "ORDERED", "SKIPPED"].includes(row.status)}
    >
      <div className="ai-meta">
        <strong>
          {changed
            ? l("等待重新排程", "Replan needed")
            : (row.order ? row.order + " · " : "") + describe(row, l)}
        </strong>
        <span>
          {row.optional && l("可选 · ", "Optional · ")}
          {row.minutes > 0 &&
            (row.source === "USER" ? "" : l("预计 ", "Est. ")) +
              row.minutes +
              l(" 分钟", " min")}
        </span>
      </div>
      <div className="ai-fields">
        <input
          aria-label={l("任务名称 ", "Task title ") + name}
          value={value.title}
          maxLength={255}
          onChange={(e) => change({ title: e.target.value })}
        />
        <select
          aria-label={l("安排方式 ", "Schedule mode ") + name}
          value={value.mode}
          onChange={(e) => change({ mode: e.target.value as Edit["mode"] })}
        >
          <option value="auto">{l("沿用原文", "As written")}</option>
          <option value="manual">{l("手动调整", "Adjust time")}</option>
          <option value="skip">{l("本次跳过", "Skip task")}</option>
        </select>
      </div>
      <small>
        {l("原文 · ", "Source · ")}
        {row.evidence}
      </small>
      {row.due && (
        <small>
          {l("截止 · ", "Due · ")}
          {row.due.replace("T", " ")}
        </small>
      )}
      {value.mode === "manual" && (
        <>
          <div className="ai-controls">
            <label>
              {l("用时（分钟）", "Minutes")}
              <input
                type="number"
                min="1"
                max="1439"
                value={value.minutes || ""}
                onChange={(e) => change({ minutes: Number(e.target.value) })}
              />
            </label>
            <label>
              {l("固定开始", "Fixed start")}
              <input
                type="time"
                value={value.start}
                onChange={(e) => change({ start: e.target.value })}
              />
            </label>
            <label>
              {l("截止", "Due by")}
              <input
                type="time"
                value={value.due}
                onChange={(e) => change({ due: e.target.value })}
              />
            </label>
          </div>
          <small>
            {l(
              "替换原时间限制，改用所选日期。开始时间留空则自动排程。",
              "Replaces inferred times on the selected date. Leave the start blank for automatic placement.",
            )}
          </small>
        </>
      )}
    </article>
  );
}

/** Edits invalidate the visible offer immediately. Only a fresh server review can enable confirmation. */
export function AiPlan({
  note,
  consumed,
  day,
  revision,
  zone,
  disabled,
  expired,
  done,
}: Props) {
  const { text: l } = useLanguage();
  const dialog = useRef<HTMLDialogElement>(null);
  const flight = useRef<PlanPreviewService | null>(null);
  const [text, setText] = useState("");
  const [hours, setHours] = useState<Hours[]>(initial);
  const [timed, setTimed] = useState(false);
  const [goal, setGoal] = useState("");
  const [phase, setPhase] = useState<"idle" | "waiting" | "saving">("idle");
  const [view, setView] = useState<Review | null>(null);
  const [edits, setEdits] = useState<Edit[]>([]);
  const [dirty, setDirty] = useState(false);
  const [checked, setChecked] = useState(false);
  const [error, setError] = useState("");
  useEffect(() => {
    if (!note || disabled || !dialog.current || dialog.current.open) return;
    setText(note);
    dialog.current.showModal();
    consumed?.();
  }, [note, disabled, consumed]);
  const count =
    (view?.rows.filter((r) => r.order > 0).length ?? 0) + (view?.goal ? 1 : 0);
  const busy = phase !== "idle";
  const stale = error === "CONFLICT" || error === "EXPIRED";
  const uncertain = error === "RETRY";
  const validHours = !timed || hours.every((h) => h.start && h.end && h.start < h.end);
  const canReplan =
    validHours &&
    edits.every(
      (e) =>
        e.title.trim() &&
        (e.mode !== "manual" ||
          (Number.isInteger(e.minutes) && e.minutes > 0 && e.minutes < 1440)),
    );
  useEffect(() => () => flight.current?.cancel(), []);
  function reset() {
    flight.current?.cancel();
    flight.current = null;
    setView(null);
    setEdits([]);
    setGoal("");
    setDirty(false);
    setPhase("idle");
    setError("");
  }
  function close(saved = false) {
    const reload = stale || uncertain;
    if (saved) flight.current = null;
    reset();
    setHours(initial());
    setTimed(false);
    setText("");
    dialog.current?.close();
    if (saved || reload) done(saved);
  }
  function invalidate() {
    setDirty(true);
    setError("");
  }
  function patch(id: string, change: Partial<Edit>) {
    setEdits((rows) => rows.map((e) => (e.id === id ? { ...e, ...change } : e)));
    invalidate();
  }
  async function run(operation: "generate" | "manual" | "replan" | "confirm") {
    if (busy) return;
    const saving = operation === "confirm";
    const fresh = operation === "generate" || operation === "manual";
    if (fresh) {
      flight.current?.cancel();
      flight.current = new PlanPreviewService();
    }
    const service = flight.current;
    if (!service) return;
    setPhase(saving ? "saving" : "waiting");
    setError("");
    try {
      if (saving && view) {
        await service.confirm(view.token);
        if (flight.current === service) close(true);
        return;
      }
      const windows = timed ? hours : [];
      const data =
        !fresh && view
          ? await service.replan(view.token, windows, goal.trim(), edits)
          : await service.generate(day, revision, text, windows, operation === "manual");
      if (flight.current !== service) return;
      setChecked(false);
      setView(data);
      setGoal(data.goal);
      setEdits(
        data.rows.map((r, i) =>
          !fresh && r.mode === "manual" && edits[i]
            ? { ...edits[i], title: r.title }
            : editFor(r),
        ),
      );
      setDirty(false);
      if (dialog.current) dialog.current.scrollTop = 0;
    } catch (e) {
      if (flight.current !== service) return;
      const code = e instanceof Error ? e.message : "UNAVAILABLE";
      if (["UNAUTHENTICATED", "FORBIDDEN"].includes(code)) expired();
      else setError(saving && code === "UNAVAILABLE" ? "RETRY" : code);
    } finally {
      if (flight.current === service) setPhase("idle");
    }
  }
  const errors: Record<string, string> = {
    BUSY: l(
      "上一份预览仍在生成，请稍后重试。",
      "Another preview is running. Try again shortly.",
    ),
    CONFLICT: l(
      "计划已更新或开始时间已过。请刷新后重新生成。",
      "The day changed or a start time passed. Refresh before generating again.",
    ),
    EXPIRED: l(
      "预览已过期。请刷新计划以核对保存结果。",
      "Preview expired. Refresh the plan to check what was saved.",
    ),
    INVALID_INPUT: l(
      "请核对时段、标题和时长，手动输入最多 8 行。",
      "Check times, titles and durations. Manual input accepts up to eight lines.",
    ),
    RETRY: l(
      "未收到保存结果。可原样重试，不会重复创建。",
      "Save not acknowledged. Retry the same confirmation to avoid duplicate tasks.",
    ),
  };
  return (
    <>
      <button
        type="button"
        className="ai-launch"
        disabled={disabled}
        onClick={() => dialog.current?.showModal()}
      >
        <span aria-hidden="true">✦</span>
        {l("AI 计划预览", "AI plan preview")}
      </button>
      <dialog
        ref={dialog}
        className="draft-panel ai-dialog"
        aria-label={l("智能计划", "AI planner")}
        onCancel={(e) => {
          e.preventDefault();
          if (phase !== "saving") close();
        }}
      >
        <header>
          <div>
            <h2>
              {view
                ? l("核对当天安排", "Review your day")
                : l("把想法排进一天", "Plan from a note")}
            </h2>
            <small>
              {day} · {zone}
            </small>
          </div>
          <button
            onClick={() => close()}
            disabled={phase === "saving"}
            aria-label={l("关闭预览", "Close preview")}
          >
            ×
          </button>
        </header>
        <fieldset disabled={busy || stale || uncertain}>
          {!view ? (
            <>
              <label>
                {l("这一天要做什么？", "What needs doing?")}
                <textarea
                  rows={4}
                  value={text}
                  maxLength={1000}
                  onChange={(e) => setText(e.target.value)}
                  placeholder={l(
                    "上午准备汇报两小时，下午三点到四点开会。",
                    "Prepare a report for two hours in the morning. Meet from 3 to 4 pm.",
                  )}
                />
              </label>
              <p>
                {l(
                  "仅将这段文字发送给本地 AI。也可每行输入一项任务，跳过模型。",
                  "Only this note goes to local AI. To skip AI, enter one task per line.",
                )}
              </p>
            </>
          ) : (
            <details>
              <summary>{l("查看输入原文", "Show original note")}</summary>
              <blockquote>{text}</blockquote>
            </details>
          )}
          <details key={view?.token ?? "compose"} className="ai-options" open={!view}>
            <summary>
              {view
                ? l("调整时段或主任务", "Hours and goal")
                : l("排程选项", "Schedule options")}
              {view && (
                <small>
                  {timed
                    ? hours.map((h) => h.start + "–" + h.end).join(" · ")
                    : l("不指定时间", "No time slots")}
                  {goal.trim() ? " · " + goal.trim() : ""}
                </small>
              )}
            </summary>
            <div className="ai-hours">
              <label>
                <input
                  type="checkbox"
                  checked={timed}
                  onChange={(e) => {
                    setTimed(e.target.checked);
                    invalidate();
                  }}
                />
                {l("按我的可用时间排程", "Schedule in my available hours")}
              </label>
              {timed ? (
                <>
                  {hours.map((h, i) => (
                    <div key={i} className="ai-controls">
                      {(["start", "end"] as const).map((k) => (
                        <label key={k}>
                          {k === "start" ? l("从", "From") : l("至", "To")}
                          <input
                            type="time"
                            value={h[k]}
                            onChange={(e) => {
                              setHours(
                                hours.map((v, j) =>
                                  j === i ? { ...v, [k]: e.target.value } : v,
                                ),
                              );
                              invalidate();
                            }}
                          />
                        </label>
                      ))}
                      {hours.length > 1 && (
                        <button
                          onClick={() => {
                            setHours(hours.filter((_, j) => i !== j));
                            invalidate();
                          }}
                        >
                          {l("移除", "Remove")}
                        </button>
                      )}
                    </div>
                  ))}
                  {hours.length < 4 && (
                    <button
                      onClick={() => {
                        setHours([...hours, { start: "", end: "" }]);
                        invalidate();
                      }}
                    >
                      {l("＋ 添加时段", "+ Add hours")}
                    </button>
                  )}
                  {!validHours && (
                    <p role="alert">
                      {l(
                        "结束时间须晚于开始时间。",
                        "Each range needs a later end time.",
                      )}
                    </p>
                  )}
                </>
              ) : (
                <small>
                  {l(
                    "仅生成有序清单，确认后不占用时段。",
                    "List only. No times will be reserved, even after confirmation.",
                  )}
                </small>
              )}
            </div>
            {view && (
              <>
                <label>
                  {l("归入新主任务（可选）", "Group under a new goal (optional)")}
                  <input
                    value={goal}
                    maxLength={255}
                    onChange={(e) => {
                      setGoal(e.target.value);
                      invalidate();
                    }}
                  />
                </label>
              </>
            )}
          </details>
          {view && (
            <>
              {view.unassigned && (
                <label className="ai-check">
                  <input
                    type="checkbox"
                    checked={checked}
                    onChange={(e) => setChecked(e.target.checked)}
                  />
                  {l(
                    "部分原文未匹配。我已核对原文，仅保存所列任务。",
                    "Some text was unmatched. I checked the note and want to save only the listed tasks.",
                  )}
                </label>
              )}
              <div className="ai-summary" role="status">
                {dirty
                  ? l("修改后请重新预览", "Replan to review your edits")
                  : view.shortfall > 0
                    ? l(
                        "还差 " + view.shortfall + " 分钟",
                        "Short by " + view.shortfall + " min",
                      )
                    : view.remaining >= 0
                      ? l(
                          "剩余 " + view.remaining + " 分钟",
                          view.remaining + " min free",
                        )
                      : l("仅清单", "List only")}
              </div>
              {!dirty &&
                view.suggestions.map((s) => (
                  <button
                    key={s.waiting}
                    onClick={() => patch(s.id, { mode: "manual", minutes: s.minutes })}
                  >
                    {l("尝试将 ", "Try reducing ")}
                    {edits.find((e) => e.id === s.id)?.title}
                    {l(" 缩至 ", " to ")}
                    {s.minutes} min
                  </button>
                ))}
              {!dirty && view.canSave && (
                <small>
                  {l(
                    "确认将新增 " + count + " 个任务，保留原有安排。",
                    "Add " +
                      count +
                      (count === 1 ? " task" : " tasks") +
                      " and keep existing entries.",
                  )}
                </small>
              )}
              {view.rows
                .map((row, index) => ({ row, index }))
                .sort((a, b) => (a.row.order || 99) - (b.row.order || 99))
                .map(({ row: r, index: i }) => {
                  const value = edits[i];
                  return value ? (
                    <ReviewItem
                      key={r.id}
                      row={r}
                      value={value}
                      changed={dirty}
                      change={(c) => patch(r.id, c)}
                    />
                  ) : null;
                })}
              {!dirty && !view.canSave && (
                <p role="alert">
                  {l(
                    "请调整或跳过冲突项，并确保当天不超过 100 项。",
                    "Adjust or skip unresolved tasks. Keep at least one task and no more than 100 entries for the day.",
                  )}
                </p>
              )}
            </>
          )}
        </fieldset>
        {error && (
          <p role="alert">
            {errors[error] ??
              l(
                "本地 AI 暂不可用，可保留原文并按行添加。",
                "Local AI is unavailable. Keep your note and use one task per line.",
              )}
          </p>
        )}
        <footer>
          {stale ? (
            <button onClick={() => close()}>
              {l("关闭并刷新", "Close and refresh")}
            </button>
          ) : (
            <>
              <button disabled={phase === "saving"} onClick={() => close()}>
                {l("取消", "Cancel")}
              </button>
              {!view ? (
                <>
                  <button
                    disabled={busy || !text.trim() || !validHours}
                    onClick={() => run("manual")}
                  >
                    {l("按行预览", "Use lines")}
                  </button>
                  <button
                    className="draft-primary"
                    disabled={busy || !text.trim() || !validHours}
                    onClick={() => run("generate")}
                  >
                    {busy
                      ? l("正在生成…", "Planning…")
                      : l("AI 生成预览", "Generate preview")}
                  </button>
                </>
              ) : (
                <>
                  <button disabled={busy || uncertain} onClick={reset}>
                    {l("编辑原文", "Edit note")}
                  </button>
                  {dirty ? (
                    <button
                      className="draft-primary"
                      disabled={busy || !canReplan}
                      onClick={() => run("replan")}
                    >
                      {l("重新排程", "Replan")}
                    </button>
                  ) : (
                    <button
                      className="draft-primary"
                      disabled={busy || !view.canSave || (view.unassigned && !checked)}
                      onClick={() => run("confirm")}
                    >
                      {uncertain
                        ? l("重试确认", "Retry confirmation")
                        : phase === "saving"
                          ? l("保存中…", "Saving…")
                          : l("确认并保存", "Confirm & save")}
                    </button>
                  )}
                </>
              )}
            </>
          )}
        </footer>
      </dialog>
    </>
  );
}
