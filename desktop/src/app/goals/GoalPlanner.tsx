import { useEffect, useEffectEvent, useRef, useState } from "react";
import {
  GoalService,
  type Goal,
  type Step,
  type Hour,
  type Draft,
  type View,
} from "../../platform/goals";
import { useLanguage } from "../../shared/language";
import { propose } from "./propose";
import { TimeWindows } from "./TimeWindows";
import { WeekSummary } from "./Week";
import "./goals.css";
import { ProviderPanel } from "./ProviderPanel";
import { useProvider, useCloudError } from "./provider";

type Props = {
  seed: string;
  zone: string;
  close: () => void;
  saved: () => void;
  expired: () => void;
  openDay?: ((day: string) => void) | undefined;
  handoff: (note: string) => void;
};
const blank = () => ({ title: "", evidence: "", minutes: 10, selected: true });
const singleLine = (s: string) => s.replace(/\s+/gu, " ").trim().slice(0, 255);

/** Local edits do not mutate a server offer. Previewing again rotates its confirmation token. */
export function GoalPlanner({
  seed,
  zone,
  close,
  saved,
  expired,
  handoff,
  openDay,
}: Props) {
  const { text: l } = useLanguage();
  const modal = useRef<HTMLDialogElement>(null);
  const client = useRef<GoalService | null>(null);
  const [note, setNote] = useState(seed);
  const [detail, setDetail] = useState("");
  const provider = useProvider(note + " " + detail);
  const cloud = provider.provider === "gpt";
  const cloudError = useCloudError();

  const [linked, link] = useState<Goal>();
  const [catalog, setCatalog] = useState<Goal[]>([]);
  const [cursor, setCursor] = useState("");
  const [result, setResult] = useState<View>();
  const weekly = result?.source === "gpt_week";
  const fromGPT = weekly || result?.source === "gpt";
  const [busy, wait] = useState("");
  const [error, fail] = useState("");
  const [edit, editing] = useState(false);
  const [mode, setMode] = useState<Draft["mode"]>("actions");
  const [title, name] = useState(singleLine(seed));
  const [stage, setStage] = useState("");
  const [steps, setSteps] = useState([blank()]);
  const [hours, setHours] = useState<Hour[]>([]);
  const [page, setPage] = useState<"note" | "choose" | "edit" | "review" | "saved">(
    "note",
  );
  const writing = busy === "day" || busy === "save" || busy === "schedule";
  const message = (e: unknown) => {
    const code = e instanceof Error ? e.message : "";
    if (["FORBIDDEN", "UNAUTHENTICATED"].includes(code)) expired();
    else if (code !== "CANCELLED")
      fail(
        code === "EXPIRED"
          ? l("预览已过期，请重新开始。", "Preview expired. Start again.")
          : code === "CONFLICT"
            ? l(
                "任务或计划已变化，请刷新后核对。",
                "Tasks or plans changed. Refresh and review.",
              )
            : l(
                "操作未确认。请检查输入和已有记录，再重试。",
                "Not confirmed. Check inputs and saved records before retrying.",
              ),
      );
  };
  const onCatalogError = useEffectEvent(message);
  useEffect(() => {
    const el = modal.current;
    el?.showModal();
    const api = new GoalService();
    client.current = api;
    void api
      .send("catalog", { cursor: "" })
      .then((v) => {
        if (client.current === api) {
          setCatalog(v.catalog);
          setCursor(v.cursor);
        }
      })
      .catch((e) => {
        if (client.current === api) onCatalogError(e);
      });
    return () => {
      client.current?.cancel();
      client.current = null;
      el?.close();
    };
  }, []);
  function show(next: typeof page) {
    setPage(next);
    fail("");
    if (modal.current) modal.current.scrollTop = 0;
  }
  function reset() {
    client.current?.cancel();
    client.current = null;
    wait("");
    setResult(undefined);
    editing(false);
    setHours([]);
    show("note");
  }
  async function run(action: string, fields: object = {}) {
    if (busy) return;
    const starting = action === "start" || action === "manual";
    if (starting) {
      client.current?.cancel();
      client.current = new GoalService();
    }
    const api = client.current ?? (client.current = new GoalService());
    wait(action);
    fail("");
    try {
      const reply = await api.send(
        action,
        action === "start" && cloud ? { ...fields, model: provider.model?.slug } : fields,
      );
      if (client.current !== api) return;
      if (reply.status === "catalog") {
        setCatalog((old) => [...old, ...reply.catalog]);
        setCursor(reply.cursor);
        return;
      }
      if (cloud && ["start", "choose"].includes(action))
        void provider.manage("gptStatus");
      if (reply.status === "gptError") {
        if (action === "choose" && result) setResult({ ...result, token: reply.token });
        else reset();
        fail(cloudError(reply.source));
        return;
      }
      setResult(reply);
      if (reply.status === "saved") {
        show("saved");
        saved();
        return;
      }
      if (reply.status === "reviewed") {
        show("review");
        return;
      }
      if (starting) {
        name(linked?.title ?? singleLine(note));
        setHours([]);
      }
      if (reply.status === "choices" && reply.choices.length) {
        show("choose");
        return;
      }
      if (reply.status === "route") {
        setStage(reply.stages[0] ?? "");
        setSteps(reply.steps.map((s) => ({ ...s, selected: true })));
        setMode("actions");
        setHours(propose(zone, combined, reply.steps.length));
        show("edit");
        return;
      }
      if (reply.status === "choices" && ["event", "task"].includes(reply.intent)) {
        show("choose");
        return;
      }
      manual(action !== "manual");
    } catch (e) {
      if (client.current === api) message(e);
    } finally {
      if (client.current === api) wait("");
    }
  }
  function manual(fallback = false) {
    editing(fallback);
    setStage("");
    setMode("goal");
    setSteps([blank()]);
    setHours([]);
    show("edit");
  }
  const combined = [note.trim(), detail.trim()].filter(Boolean).join("\n");
  const selected: Step[] = steps
    .filter((s) => s.selected)
    .map((s) => ({
      title: s.title.trim(),
      evidence: s.evidence.trim(),
      minutes: s.minutes,
    }));
  const chosen = mode === "goal" ? [] : selected;
  const total = chosen.reduce((sum, step) => sum + step.minutes, 0);
  const draft: Draft = {
    mode,
    title: mode === "trial" ? "" : title.trim(),
    stage: mode === "actions" ? stage.trim() : "",
    steps: chosen,
    hours: chosen.length ? hours : [],
  };
  const invalid =
    (!draft.title && mode !== "trial") ||
    (mode === "actions" && !draft.stage) ||
    (mode !== "goal" && !chosen.length) ||
    (mode === "trial" && chosen.length !== 1) ||
    chosen.some(
      (s) =>
        !s.title ||
        !Number.isInteger(s.minutes) ||
        s.minutes < 1 ||
        s.minutes > 1439 ||
        s.title.length + (s.evidence ? 3 + s.evidence.length : 0) > 255,
    ) ||
    new Set(chosen.map((s) => s.title.toLowerCase())).size !== chosen.length ||
    draft.hours.some((h) => !h.start || h.start >= h.end);
  function update(index: number, value: Partial<ReturnType<typeof blank>>) {
    setSteps((old) => old.map((s, i) => (i === index ? { ...s, ...value } : s)));
  }
  const token = result?.token;
  const labels = {
    note: l("目标建议", "Goal planner"),
    choose: l("选择方向", "Choose a direction"),
    edit: l("设计行动", "Shape your actions"),
    review: l("核对保存内容", "Review before saving"),
    saved: l("已保存", "Saved"),
  };
  return (
    <dialog
      ref={modal}
      aria-label={l("目标建议", "Goal planner")}
      className="draft-panel gg"
      onCancel={(e) => {
        e.preventDefault();
        if (!writing) close();
      }}
    >
      <header>
        <div>
          <small>LifePilot / {l("目标", "Goals")}</small>
          <h2>{labels[page]}</h2>
        </div>
        <button disabled={writing} onClick={close}>
          {l("关闭", "Close")}
        </button>
      </header>
      <div className="gg-progress" aria-hidden="true">
        {Object.keys(labels).map((k, i) => (
          <i key={k} className={i <= Object.keys(labels).indexOf(page) ? "on" : ""} />
        ))}
      </div>
      {busy && (
        <p role="status">
          {writing
            ? l("正在确认…", "Confirming…")
            : cloud && ["start", "choose"].includes(busy)
              ? l("正在使用 ChatGPT 会员额度生成…", "Generating with your ChatGPT plan…")
              : l("正在本地处理…", "Working locally…")}
          {!writing && <button onClick={reset}>{l("取消生成", "Cancel preview")}</button>}
        </p>
      )}
      {error && (
        <p className="gg-warn" role="alert">
          {error}
        </p>
      )}
      <fieldset disabled={!!busy}>
        {page === "note" && (
          <>
            <label>
              {l("想实现什么目标？", "What would you like to achieve?")}
              <textarea
                value={note}
                maxLength={1000}
                rows={3}
                onChange={(e) => {
                  setNote(e.target.value);
                  link(undefined);
                }}
                placeholder={l("例如，我想学 Java", "For example, I want to learn Java")}
              />
            </label>
            <label>
              {l(
                "已有基础或限制？（可跳过）",
                "Any experience or constraints? (optional)",
              )}
              <input
                value={detail}
                maxLength={255}
                onChange={(e) => setDetail(e.target.value)}
                placeholder={l(
                  "每天只有 20 分钟，已有编程基础",
                  "I know the basics and have 20 minutes a day",
                )}
              />
            </label>
            {linked && (
              <p>
                {l("沿用目标", "Continuing")} · {linked.title}
              </p>
            )}
            <ProviderPanel p={provider} />
            {combined.length > 1000 && (
              <p role="alert">
                {l("合计最多 1000 个字符。", "Use at most 1,000 characters in total.")}
              </p>
            )}
            <div className="gg-bar">
              <button
                disabled={!note.trim()}
                onClick={() => run("manual", { text: note, goalId: linked?.id ?? "" })}
              >
                {l("手动填写", "Enter manually")}
              </button>
              <button
                className="gg-main"
                disabled={!provider.ready || !note.trim() || combined.length > 1000}
                onClick={() => run("start", { text: combined, goalId: linked?.id ?? "" })}
              >
                {l("获取建议", "Get suggestions")} <span aria-hidden="true">→</span>
              </button>
            </div>
            {catalog.length > 0 && (
              <div className="gg-catalog">
                <h3>{l("继续已有目标", "Continue a saved goal")}</h3>
                {catalog.map((g) => (
                  <button
                    key={g.id}
                    onClick={() => {
                      link(g);
                      setNote(g.title);
                      setDetail("");
                      modal.current?.scrollTo?.(0, 0);
                    }}
                  >
                    <b>{g.title}</b>
                    <span>
                      {g.stage ? g.stage + " · " + g.actions : l("仅目标", "Goal only")}
                    </span>
                  </button>
                ))}
                {cursor && (
                  <button onClick={() => run("catalog", { cursor })}>
                    {l("加载更多", "More goals")}
                  </button>
                )}
              </div>
            )}
          </>
        )}
        {page === "choose" && result && (
          <>
            <p>{note}</p>
            {!result.choices.length ? (
              <>
                <h3>
                  {result.intent === "event"
                    ? l("已识别固定时间", "Fixed time detected")
                    : l("已识别单次任务", "One-off task detected")}
                </h3>
                <button className="gg-main" onClick={() => handoff(combined)}>
                  {l("带入 AI 计划预览", "Open in AI plan preview")}
                </button>
              </>
            ) : (
              <>
                <p>
                  {fromGPT
                    ? "ChatGPT · " + provider.model?.label
                    : result.source === "model"
                      ? l("本机模型建议", "Local model suggestions")
                      : l("本地试做模板", "Local starter exercises")}{" "}
                  ·{" "}
                  {l(
                    "时间为建议值，可修改。只选一个方向。",
                    "Estimates are editable. Choose one direction.",
                  )}
                </p>
                <div className="gg-grid">
                  {result.choices.map((c, i) => (
                    <section key={i}>
                      <small>
                        {l("方向", "Path")} 0{i + 1} · {c.minutes} min
                      </small>
                      <h3>{c.name}</h3>
                      <p>{c.why}</p>
                      <b>{l("试做", "First trial")}</b>
                      <p>{c.trial}</p>
                      <b>{l("核验", "Check")}</b>
                      <p>{c.evidence}</p>
                      <button
                        className="gg-main"
                        onClick={() => run("choose", { index: i, token })}
                      >
                        {fromGPT
                          ? l("用 ChatGPT 展开方案", "Expand with ChatGPT")
                          : l("选择此方向", "Choose this path")}
                      </button>
                    </section>
                  ))}
                </div>
              </>
            )}
            <div className="gg-bar">
              <button onClick={reset}>{l("返回", "Back")}</button>
              {fromGPT && (
                <button
                  onClick={() =>
                    run("start", { text: combined, goalId: linked?.id ?? "" })
                  }
                >
                  {l("重新生成", "Regenerate")}
                </button>
              )}
              <button onClick={() => manual()}>
                {l("改为手动目标", "Make a manual goal")}
              </button>
            </div>
          </>
        )}
        {page === "edit" && (
          <>
            {edit && (
              <p className="gg-warn">
                {l(
                  "当前没有可靠建议。可以手动保存目标，或自行添加行动。",
                  "No reliable suggestion is available. Save the goal or add actions manually.",
                )}
              </p>
            )}
            {fromGPT && <small>ChatGPT · {provider.model?.label}</small>}
            {result?.stages.length ? (
              <p className="gg-route">{result.stages.join("  →  ")}</p>
            ) : null}
            <div className="gg-bar">
              {(["goal", "actions", "trial"] as const).map((k) => (
                <button key={k} aria-pressed={mode === k} onClick={() => setMode(k)}>
                  {
                    {
                      goal: l("仅目标", "Goal only"),
                      actions: l("目标和行动", "Goal + actions"),
                      trial: l("独立试做", "Single trial"),
                    }[k]
                  }
                </button>
              ))}
            </div>
            {mode !== "trial" && (
              <label>
                {l("目标名称", "Goal name")}
                <input
                  readOnly={!!linked}
                  maxLength={255}
                  value={title}
                  onChange={(e) => name(e.target.value)}
                />
              </label>
            )}
            {mode === "actions" && (
              <label>
                {l("当前阶段", "Current stage")}
                <input
                  value={stage}
                  maxLength={255}
                  onChange={(e) => setStage(e.target.value)}
                />
              </label>
            )}
            {mode !== "goal" && (
              <>
                <p>
                  {mode === "trial"
                    ? l(
                        "仅勾选一项，不建立目标或阶段。",
                        "Select one action without a goal or stage.",
                      )
                    : l(
                        "按勾选顺序安排。名称和核验说明合计最多 255 字符。",
                        "Steps follow the order shown. Limit each combined title and check to 255 characters.",
                      )}
                </p>
                {mode === "actions" && chosen.length > 0 && (
                  <TimeWindows
                    zone={zone}
                    hours={hours}
                    set={setHours}
                    count={chosen.length}
                    note={combined}
                  />
                )}
                {weekly && mode === "actions" && (
                  <div className="gg-week-info">
                    <strong>
                      {l("每日行动方案", "Daily actions")} · {chosen.length}{" "}
                      {l("项", "actions")} · {total} {l("分钟", "min")}
                    </strong>
                    <p>
                      {l(
                        "按顺序每天安排一项。排不下的行动会保留为未排期。",
                        "One action per available day, in order. Unplaced actions stay unscheduled.",
                      )}
                    </p>
                  </div>
                )}
                {steps.map((s, i) => (
                  <section key={i} className="gg-step">
                    <div className="gg-bar">
                      <label>
                        <input
                          type="checkbox"
                          checked={s.selected}
                          onChange={(e) => update(i, { selected: e.target.checked })}
                        />
                        {weekly && mode === "actions"
                          ? l("第 " + (i + 1) + " 天", "Day " + (i + 1))
                          : l("行动 ", "Action ") + (i + 1)}
                      </label>
                      <button
                        onClick={() => setSteps((old) => old.filter((_, n) => n !== i))}
                      >
                        {l("移除", "Remove")}
                      </button>
                    </div>
                    <textarea
                      rows={2}
                      aria-label={l("行动名称", "Action title") + " " + (i + 1)}
                      disabled={!s.selected}
                      maxLength={255}
                      value={s.title}
                      onChange={(e) =>
                        update(i, { title: e.target.value.replace(/[\r\n]+/g, " ") })
                      }
                    />
                    <div className="gg-line">
                      <label>
                        {l("成果核验", "Check for completion")}
                        <textarea
                          rows={2}
                          disabled={!s.selected}
                          maxLength={255}
                          value={s.evidence}
                          onChange={(e) =>
                            update(i, {
                              evidence: e.target.value.replace(/[\r\n]+/g, " "),
                            })
                          }
                        />
                      </label>
                      <label>
                        {l("分钟", "Minutes")}
                        <input
                          disabled={!s.selected}
                          type="number"
                          min={1}
                          max={1439}
                          value={s.minutes || ""}
                          onChange={(e) => update(i, { minutes: Number(e.target.value) })}
                        />
                      </label>
                    </div>
                  </section>
                ))}
                {steps.length < 14 && (
                  <button onClick={() => setSteps([...steps, blank()])}>
                    ＋ {l("添加行动", "Add action")}
                  </button>
                )}
                {mode === "trial" && (
                  <TimeWindows
                    hours={hours}
                    set={setHours}
                    zone={zone}
                    count={1}
                    note={combined}
                  />
                )}
              </>
            )}
            <div className="gg-bar">
              <button onClick={() => (result?.choices.length ? show("choose") : reset())}>
                {l("返回", "Back")}
              </button>
              <button
                className="gg-main"
                disabled={invalid}
                onClick={() => run("review", { token, draft })}
              >
                {l("预览", "Preview")} <span aria-hidden="true">→</span>
              </button>
            </div>
          </>
        )}
        {(page === "review" || page === "saved") && result && (
          <>
            <h3>{draft.title || chosen[0]?.title}</h3>
            {draft.stage && <p>{draft.stage}</p>}
            {page === "review" ? (
              <>
                <p>
                  {l("将新增", "New records")} · {linked || mode === "trial" ? 0 : 1}{" "}
                  {l("目标", "goals")} · {mode === "actions" ? 1 : 0}{" "}
                  {l("阶段", "stages")} · {chosen.length} {l("行动", "actions")}
                </p>
                <p>
                  {l(
                    "确认并排期会一次写入下方时段，未排期的行动只保存为任务。也可仅保存任务，稍后逐日确认。",
                    "Confirm and schedule to add the times below. Unplaced actions remain tasks. You can also save without scheduling and confirm dates individually.",
                  )}
                </p>
                {weekly && mode === "actions" && (
                  <strong>
                    {l("每日排程", "Daily schedule")} · {total} {l("分钟", "min")} ·{" "}
                    {result.slots.length}/{chosen.length} {l("已排期", "scheduled")}
                  </strong>
                )}
                {result.slots.length < chosen.length && (
                  <p className="gg-warn">
                    {l(
                      "有行动未排期。可返回修改时段或添加日期。",
                      "Some actions have no slot. Edit the windows or add dates.",
                    )}
                  </p>
                )}
              </>
            ) : (
              <p>
                {l(
                  "关闭后保留已保存的内容。尚未确认的时段不会写入计划。",
                  "Closing keeps your saved work. Unconfirmed times will not be scheduled.",
                )}
              </p>
            )}
            <WeekSummary
              view={result}
              busy={!!busy}
              confirm={(day) => run("day", { token, day })}
            />
            <div className="gg-bar">
              {page === "review" ? (
                <>
                  <button onClick={() => show("edit")}>{l("修改", "Edit")}</button>
                  {result.slots.length > 0 && (
                    <button
                      className="gg-main"
                      onClick={() => run("schedule", { token })}
                    >
                      {l("确认保存并排期", "Confirm and schedule")} ({result.slots.length}
                      )
                    </button>
                  )}
                  <button
                    className={result.slots.length ? "" : "gg-main"}
                    onClick={() => run("save", { token })}
                  >
                    {result.slots.length
                      ? l("仅保存，不排期", "Save without scheduling")
                      : l("确认保存", "Confirm & save")}
                  </button>
                </>
              ) : (
                <>
                  {openDay && result.confirmed.length > 0 && (
                    <button
                      onClick={() => {
                        close();
                        if (result.confirmed[0]) openDay(result.confirmed[0]);
                      }}
                    >
                      {l("查看首日计划", "Open first day")}
                    </button>
                  )}
                  <button className="gg-main" onClick={close}>
                    {l("完成", "Done")}
                  </button>
                </>
              )}
            </div>
          </>
        )}
        {error && page !== "note" && (
          <button onClick={reset}>{l("重新开始", "Start over")}</button>
        )}
      </fieldset>
    </dialog>
  );
}
