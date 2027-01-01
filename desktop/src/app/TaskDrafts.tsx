import { useRef, useState, useEffect } from "react";
import { useLanguage } from "../shared/language";
import { DraftService, type Mode } from "../platform/drafts";
import "./drafts.css";

const service = new DraftService();
function row(title: string) {
  return { requestKey: crypto.randomUUID(), title, due: "" };
}
function instant(due: string) {
  if (!due) return null;
  const d = new Date(due);
  if (
    !Number.isFinite(d.getTime()) ||
    d.getFullYear() < 1000 ||
    d.getFullYear() > 9999 ||
    new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16) !==
      due
  )
    throw new Error("DATE");
  return d.toISOString();
}

/** A preview is local UI state. Never submit as a side effect of receiving a model response. */
export function TaskDrafts({
  openGoal,
  saved,
  expired,
  disabled,
}: {
  openGoal?: (text: string) => void;
  saved: () => void;
  expired: () => void;
  disabled: boolean;
}) {
  const { text: l } = useLanguage();
  const dialog = useRef<HTMLDialogElement>(null);
  const flight = useRef<AbortController | null>(null);
  const [source, setSource] = useState("");
  const [mode, setMode] = useState<Mode>("extract");
  const [items, setItems] = useState<ReturnType<typeof row>[]>([]);
  const [error, setError] = useState("");
  const [phase, setPhase] = useState<"idle" | "waiting" | "saving">("idle");
  const busy = phase !== "idle";
  const split = mode === "split";
  const reviewing = items.length > 0;
  useEffect(() => () => flight.current?.abort(), []);
  function close() {
    flight.current?.abort();
    dialog.current?.close();
    setPhase("idle");
    setItems([]);
    setSource("");
    setError("");
  }
  function handle(e: unknown, otherwise: string) {
    if (e instanceof Error && ["UNAUTHENTICATED", "FORBIDDEN"].includes(e.message))
      expired();
    else setError(otherwise);
  }
  async function preview() {
    if (busy || !source.trim()) return;
    const controller = new AbortController();
    flight.current = controller;
    setPhase("waiting");
    setError("");
    try {
      const titles = await service.generate(source.trim(), mode, controller.signal);
      if (!controller.signal.aborted) setItems(titles.map(row));
    } catch (e) {
      if (!controller.signal.aborted)
        handle(
          e,
          e instanceof Error && e.message === "BUSY"
            ? l(
                "上一份草稿还在生成，请稍后再试。",
                "A previous draft is still running. Try again shortly.",
              )
            : l(
                "本地 AI 未返回可用草稿。请检查本地服务，或手动整理。",
                "No usable draft from local AI. Check the local service or draft manually.",
              ),
        );
    } finally {
      if (!controller.signal.aborted) setPhase("idle");
    }
  }
  async function save() {
    if (busy || !reviewing) return;
    setPhase("saving");
    setError("");
    try {
      await service.confirm(
        mode,
        items.map(({ requestKey, title, due }) => ({
          requestKey,
          title: title.trim(),
          dueAt: instant(due),
        })),
      );
      close();
      saved();
    } catch (e) {
      handle(
        e,
        e instanceof Error && e.message === "DATE"
          ? l("请检查本机日期和时间。", "Check the local date and time.")
          : l(
              "无法确认保存结果。请原样重试或刷新任务列表。",
              "Save not confirmed. Retry unchanged or refresh your task list.",
            ),
      );
    } finally {
      setPhase("idle");
    }
  }
  function manual() {
    const lines = source
      .split(/\r?\n/)
      .map((s) => s.trim())
      .filter(Boolean);
    if (lines.length > 8 || lines.some((s) => s.length > 255)) {
      setError(
        l(
          "请分成最多 8 行，每行最多 255 个字符。",
          "Use up to 8 lines of 255 characters each.",
        ),
      );
      return;
    }
    if (split && lines.length === 1) lines.push("");
    setError("");
    setItems(lines.map(row));
  }
  return (
    <>
      <button
        type="button"
        className="draft-launch"
        disabled={disabled}
        onClick={() => dialog.current?.showModal()}
      >
        <span aria-hidden="true">✦</span>
        {l("AI 任务草稿", "AI task drafts")}
      </button>
      <dialog
        className="draft-panel"
        aria-label={l("任务草稿", "Task drafts")}
        ref={dialog}
        onCancel={(e) => {
          e.preventDefault();
          if (phase !== "saving") close();
        }}
      >
        <header>
          <h2>
            {reviewing
              ? l("核对任务", "Review tasks")
              : l("用一句话开始", "Start with a note")}
          </h2>
          <button type="button" disabled={phase === "saving"} onClick={close}>
            {l("取消", "Cancel")}
          </button>
        </header>
        {!reviewing ? (
          <>
            <div className="draft-switch">
              <button
                type="button"
                disabled={busy}
                aria-pressed={!split}
                onClick={() => setMode("extract")}
              >
                {l("提取任务", "Extract tasks")}
              </button>
              <button
                type="button"
                disabled={busy}
                aria-pressed={split}
                onClick={() => setMode("split")}
              >
                {l("拆解目标", "Break down a goal")}
              </button>
            </div>
            {openGoal && (
              <button
                type="button"
                disabled={busy}
                onClick={() => {
                  close();
                  openGoal(source);
                }}
              >
                {l("作为长期目标探索", "Explore as a goal")}
              </button>
            )}
            <textarea
              aria-label={l("任务描述", "Task description")}
              value={source}
              disabled={busy}
              maxLength={1000}
              rows={4}
              onChange={(e) => {
                setSource(e.target.value);
                setError("");
              }}
              placeholder={
                split
                  ? l("周五前准备好项目演示", "Prepare a project demo for Friday")
                  : l(
                      "明天联系设计师，下午去取快递",
                      "Call the designer tomorrow and collect my parcel in the afternoon",
                    )
              }
            />
            <p>
              {l(
                "仅将输入的文字交给本机 Qwen。确认前不会创建任务。",
                "Only this note goes to local Qwen. Nothing is saved until you confirm.",
              )}
            </p>
            <footer>
              <button type="button" disabled={busy || !source.trim()} onClick={manual}>
                {l("手动整理", "Draft manually")}
              </button>
              <button
                type="button"
                className="draft-primary"
                disabled={busy || !source.trim()}
                onClick={() => void preview()}
              >
                {busy ? l("正在生成…", "Drafting…") : l("生成预览", "Generate preview")}
              </button>
            </footer>
          </>
        ) : (
          <>
            <blockquote>{source}</blockquote>
            <p>
              {l(
                "请核对原文。截止时间需手动设置，使用本机时间。",
                "Check against your note. Set any deadlines manually in device time.",
              )}
            </p>
            <fieldset disabled={busy}>
              {items.map((item, index) => {
                const label = split
                  ? index === 0
                    ? l("主任务", "Goal")
                    : l("步骤 ", "Step ") + index
                  : l("任务 ", "Task ") + (index + 1);
                function change(patch: Partial<typeof item>) {
                  setItems((prev) =>
                    prev.map((r) => (r === item ? { ...r, ...patch } : r)),
                  );
                }
                return (
                  <div className="draft-entry" key={item.requestKey}>
                    <strong>{label}</strong>
                    <input
                      aria-label={label}
                      maxLength={255}
                      value={item.title}
                      onChange={(e) => change({ title: e.target.value })}
                    />
                    <input
                      type="datetime-local"
                      aria-label={label + l(" 截止时间", " deadline")}
                      value={item.due}
                      onChange={(e) => change({ due: e.target.value })}
                    />
                    <button
                      type="button"
                      aria-label={l("删除 ", "Remove ") + label}
                      disabled={items.length <= (split ? 2 : 1) || (split && index === 0)}
                      onClick={() => setItems(items.filter((r) => r !== item))}
                    >
                      ×
                    </button>
                  </div>
                );
              })}
              <button
                type="button"
                disabled={items.length >= 8}
                onClick={() => setItems([...items, row("")])}
              >
                {split ? l("+ 添加步骤", "+ Add step") : l("+ 添加任务", "+ Add task")}
              </button>
            </fieldset>
            <footer>
              <button
                type="button"
                disabled={busy}
                onClick={() => {
                  setItems([]);
                  setError("");
                }}
              >
                {l("返回编辑原文", "Edit note")}
              </button>
              <button
                type="button"
                className="draft-primary"
                disabled={busy || items.some((i) => !i.title.trim())}
                onClick={() => void save()}
              >
                {l("确认创建", "Confirm creation")} ({items.length})
              </button>
            </footer>
          </>
        )}
        {error && <p role="alert">{error}</p>}
      </dialog>
    </>
  );
}
