import { useRef, useState, useEffect } from "react";
import { useLanguage } from "../shared/language";
import type { Task } from "../shared/tasks";
import {
  focus,
  type FocusView,
  type FocusCard,
  type FocusCommand,
} from "../platform/focus";
import { validName } from "../platform/activity";
import { inDesktop } from "../platform/ipc";
import "./task-apps.css";

function signedOut(error: unknown) {
  return (
    error instanceof Error && ["UNAUTHENTICATED", "FORBIDDEN"].includes(error.message)
  );
}

/** Links are task settings. Only the privacy panel grants access to observations. */
export function TaskApps({
  task,
  close,
  expired,
}: {
  task: Task;
  close: () => void;
  expired: () => void;
}) {
  const { text: l } = useLanguage();
  const ref = useRef<HTMLDialogElement>(null);
  const [view, setView] = useState<FocusView>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [tool, setTool] = useState("");
  const [watch, setWatch] = useState("");
  const closed = ["completed", "cancelled"].includes(task.state);
  const unavailable = l(
    "请在 Windows 安装版中使用该功能。连接失败时请重新打开。",
    "Use the installed Windows app. Reopen this panel if disconnected.",
  );
  useEffect(() => {
    let live = true;
    const dialog = ref.current;
    if (!dialog?.open) dialog?.showModal();
    void focus({ action: "get", id: task.id })
      .then((v) => {
        if (live) setView(v);
      })
      .catch((e) => {
        if (!live) return;
        if (signedOut(e)) expired();
        else setError(unavailable);
      });
    return () => {
      live = false;
    };
  }, [task.id, expired, unavailable]);
  async function act(command: FocusCommand) {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      setView(await focus(command));
      if (command.action === "link") setTool("");
      if (command.action === "watch") setWatch("");
    } catch (e) {
      if (signedOut(e)) expired();
      else
        setError(
          e instanceof Error && e.message === "CONFLICT"
            ? l(
                "请检查隐私排除列表、任务状态和应用设置。",
                "Check your exclusions, task status and app selections.",
              )
            : unavailable,
        );
    } finally {
      setBusy(false);
    }
  }
  function entry(kind: "link" | "watch") {
    if (!view || closed) return null;
    const link = kind === "link";
    const name = link ? tool : watch;
    const value = name.trim().toLowerCase();
    const invalid =
      !validName(value) || view.apps.includes(value) || view.trigger === value;
    return (
      <form
        onSubmit={(e) => {
          e.preventDefault();
          if (!invalid && !busy) void act({ action: kind, id: task.id, app: value });
        }}
      >
        <input
          value={name}
          maxLength={255}
          autoComplete="off"
          spellCheck={false}
          aria-label={
            link ? l("任务应用名", "Task app name") : l("提醒应用名", "Check-in app name")
          }
          placeholder={link ? "editor.exe" : "game.exe"}
          onChange={(e) => (link ? setTool : setWatch)(e.target.value)}
        />
        <button className="lp-primary" disabled={invalid}>
          {link ? l("关联", "Link") : l("开启提醒", "Enable check-in")}
        </button>
      </form>
    );
  }
  return (
    <dialog
      ref={ref}
      className="lp-backup task-apps"
      aria-labelledby="apps-heading"
      onCancel={(e) => {
        e.preventDefault();
        if (!busy) close();
      }}
    >
      <header>
        <h2 id="apps-heading">{l("关联应用", "Linked apps")}</h2>
        <button disabled={busy} onClick={close}>
          {l("关闭", "Close")}
        </button>
      </header>
      <p className="apps-title">{task.title}</p>
      {!view && !error && <p role="status">{l("正在读取…", "Loading…")}</p>}
      {view && (
        <fieldset disabled={busy}>
          <section>
            <h3>{l("任务工具", "Task tools")}</h3>
            <p>
              {l(
                "输入程序文件名，不含路径。只有这项任务单独运行时，才会计入已授权的关联时长。关联不会开启采集，也不会自动完成任务。",
                "Enter just the executable name. Authorised time is counted only when this is the sole running task. Linking never enables recording or completes a task.",
              )}
            </p>
            {view.apps.map((app) => (
              <div className="apps-item" key={app}>
                <strong>{app}</strong>
                <button onClick={() => void act({ action: "unlink", app, id: task.id })}>
                  {l("解除关联", "Unlink")}
                </button>
              </div>
            ))}
            {view.apps.length < 20 && entry("link")}
            <p className="apps-duration">
              {l("保留明细中的关联时长", "Linked time in retained history")} ·{" "}
              {Math.floor(view.linkedMs / 60000)} {l("分", "min")}{" "}
              {Math.floor(view.linkedMs / 1000) % 60} {l("秒", "sec")}
            </p>
          </section>
          <section>
            <h3>{l("切换应用后提醒我", "Check in after an app switch")}</h3>
            <p>
              {l(
                "可选。先使用任务工具，再切换到下方指定的另一款应用并连续停留 5 分钟时，询问是否回到任务。每次执行至多一次，间隔至少 30 分钟。",
                "Optional. After using a task tool, spend 5 continuous minutes in the app below to get a gentle check-in. At most once per session and 30 minutes apart.",
              )}
            </p>
            {view.trigger ? (
              <div className="apps-item">
                <strong>{view.trigger}</strong>
                <button onClick={() => void act({ action: "off", id: task.id })}>
                  {l("关闭提醒", "Turn off")}
                </button>
              </div>
            ) : view.apps.length ? (
              entry("watch")
            ) : (
              !closed && <p>{l("先关联一个任务工具。", "Link a task tool first.")}</p>
            )}
            {!view.ready && !closed && (
              <p className="apps-tip">
                {l(
                  "提醒当前不可用。请在「本地活动」中开启记录和空闲检测，并关闭免打扰。",
                  "Check-ins are paused. Enable recording and idle detection in Local activity and turn off Do not disturb.",
                )}
              </p>
            )}
          </section>
        </fieldset>
      )}
      {error && <p role="alert">{error}</p>}
    </dialog>
  );
}

/** Never submit an outcome from a check-in. Feedback only addresses the displayed prompt. */
export function FocusPrompt({
  revision,
  expired,
}: {
  revision: number;
  expired: () => void;
}) {
  const { text: l } = useLanguage();
  const [card, setCard] = useState<FocusCard | null>(null);
  const [pending, setPending] = useState(false);
  useEffect(() => {
    if (pending || !inDesktop()) return;
    let live = true;
    let seq = 0;
    async function poll() {
      if (document.hidden || document.querySelector("dialog[open]")) return;
      const n = ++seq;
      try {
        const next = await focus({ action: "poll" });
        if (live && n === seq) setCard(next.card);
      } catch (e) {
        if (live && n === seq) {
          setCard(null);
          if (signedOut(e)) expired();
        }
      }
    }
    void poll();
    const timer = window.setInterval(() => void poll(), 15000);
    window.addEventListener("focus", poll);
    document.addEventListener("visibilitychange", poll);
    return () => {
      live = false;
      clearInterval(timer);
      window.removeEventListener("focus", poll);
      document.removeEventListener("visibilitychange", poll);
    };
  }, [revision, expired, pending]);
  async function reply(action: "correct" | "dismiss") {
    if (!card || pending) return;
    setPending(true);
    try {
      await focus({ action, id: card.id });
    } catch (e) {
      if (signedOut(e)) expired();
    } finally {
      setCard(null);
      setPending(false);
    }
  }
  if (!card) return null;
  return (
    <aside className="notice-card" aria-label={l("应用提醒", "App check-in")}>
      <div aria-live="polite">
        <strong>{card.title}</strong>
        <p>
          {l(
            "已在你指定的应用停留 5 分钟。想回到任务吗？",
            "Five minutes in your chosen app. Would you like to return to this task?",
          )}
        </p>
      </div>
      <div className="notice-buttons">
        <button disabled={pending} onClick={() => void reply("dismiss")}>
          {l("知道了", "Got it")}
        </button>
        <button disabled={pending} onClick={() => void reply("correct")}>
          {l("这也是任务的一部分", "This is part of the task")}
        </button>
      </div>
    </aside>
  );
}
