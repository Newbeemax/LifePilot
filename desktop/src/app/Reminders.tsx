import { createPortal } from "react-dom";
import { useEffect, useRef, useState } from "react";
import { useLanguage } from "../shared/language";
import {
  reminder,
  type Snapshot,
  type Setting,
  type Feedback,
} from "../platform/reminder";
import { inDesktop, request } from "../platform/ipc";
import "./reminders.css";

type Props = {
  anchor?: HTMLDivElement | null;
  onSessionExpired: () => void;
  onStart: (id: string) => void;
  onEdit: (day: string) => void;
  revision: number;
  dirty: boolean;
};

/** The desktop host owns the periodic clock. Refresh immediately on return or after edits. */
export function Reminders({
  anchor,
  onSessionExpired,
  onStart,
  onEdit,
  revision,
  dirty,
}: Props) {
  const { text: l } = useLanguage();
  const [state, setState] = useState<Snapshot>();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState(false);
  const [message, setMessage] = useState("");
  const [open, setOpen] = useState(false);
  const serial = useRef(0);
  async function showCompanion() {
    setOpen(false);
    try {
      await request("show_companion", {});
      setMessage(
        l(
          "拖动小燕可改变位置。双击打开工作台。",
          "Drag the swallow to move it. Double-click to open LifePilot.",
        ),
      );
    } catch {
      setMessage(
        l(
          "桌宠需要 Windows 本地安装版。",
          "The companion requires the installed Windows app.",
        ),
      );
    }
  }
  const card = state?.card;
  const label = l("提醒设置", "Reminder settings");
  useEffect(() => {
    if (pending) return;
    let live = true;
    async function poll() {
      if (document.hidden || document.querySelector("dialog[open]")) return;
      const version = ++serial.current;
      try {
        const data = await reminder("poll");
        if (live && serial.current === version) {
          setState(data);
          setError(false);
        }
      } catch (e) {
        if (!live || serial.current !== version) return;
        if (e instanceof Error && ["UNAUTHENTICATED", "FORBIDDEN"].includes(e.message))
          onSessionExpired();
        else {
          setError(true);
          setState(undefined);
        }
      }
    }
    void poll();
    window.addEventListener("lp-reminder-poll", poll);
    window.addEventListener("focus", poll);
    document.addEventListener("visibilitychange", poll);
    return () => {
      live = false;
      window.removeEventListener("lp-reminder-poll", poll);
      window.removeEventListener("focus", poll);
      document.removeEventListener("visibilitychange", poll);
    };
  }, [pending, revision, onSessionExpired]);
  useEffect(() => {
    if (!message) return;
    const timer = window.setTimeout(() => setMessage(""), 7000);
    return () => window.clearTimeout(timer);
  }, [message]);
  async function act(action: Setting | Feedback, id?: string) {
    if (pending) return;
    serial.current++;
    setPending(true);
    setMessage("");
    try {
      const next = await reminder(action, id);
      setState(next);
      if (action === "smaller" && card) {
        onStart(card.taskId);
        setMessage(
          l(
            "已开始。先试五分钟，什么时候结束由你决定。",
            "Started. Try five minutes and decide when to stop.",
          ),
        );
      }
      if (action === "later")
        setMessage(
          l(
            "十分钟后再提醒，计划时间不变。",
            "We’ll check back in 10 minutes. Your plan hasn’t changed.",
          ),
        );
      if (action === "edit" && card) onEdit(card.day);
      if (action === "reject" && state?.suggestions && !next.suggestions)
        setMessage(
          l(
            "已暂停估算时段建议。可在提醒设置中恢复。",
            "Suggested reminders paused. Turn them back on in reminder settings.",
          ),
        );
    } catch (e) {
      if (e instanceof Error && ["UNAUTHENTICATED", "FORBIDDEN"].includes(e.message))
        onSessionExpired();
      else
        setMessage(
          l(
            "未能应用这次操作，请核对最新计划。",
            "Couldn’t apply that change. Check the latest plan.",
          ),
        );
    } finally {
      setPending(false);
    }
  }
  const content = (
    <>
      {card && !state.muted && (
        <aside
          className="notice-card"
          role="region"
          aria-label={l("日程提醒", "Schedule reminder")}
        >
          <div aria-live="polite">
            <strong>{card.title}</strong>
            <p>
              {l(
                "现在方便开始吗？也可以晚一点再做。",
                "Ready to start? It’s fine to come back later.",
              )}
            </p>
          </div>
          <div className="notice-buttons">
            <button disabled={pending} onClick={() => void act("smaller", card.id)}>
              {l("先试五分钟", "Try 5 min")}
            </button>
            <button disabled={pending} onClick={() => void act("later", card.id)}>
              {l("十分钟后提醒", "In 10 min")}
            </button>
            <button
              disabled={pending || dirty}
              title={
                dirty ? l("请先处理计划草稿", "Finish your plan draft first") : undefined
              }
              onClick={() => void act("edit", card.id)}
            >
              {l("改期", "Reschedule")}
            </button>
            {card.suggested && (
              <button disabled={pending} onClick={() => void act("reject", card.id)}>
                {l("不合适", "Not helpful")}
              </button>
            )}
            <button
              className="notice-close"
              aria-label={l("关闭本次", "Dismiss")}
              title={l("关闭本次", "Dismiss")}
              disabled={pending}
              onClick={() => void act("dismiss", card.id)}
            >
              <svg width="16" height="16" viewBox="0 0 16 16" aria-hidden="true">
                <path
                  d="M3 3l10 10M3 13 13 3"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="1.5"
                  strokeLinecap="round"
                />
              </svg>
            </button>
          </div>
        </aside>
      )}
      {message && (
        <div className="notice-message" role="status">
          {message}
        </div>
      )}
    </>
  );
  return (
    <>
      <div
        className="notice-tools"
        onKeyDown={(e) => {
          if (e.key === "Escape") setOpen(false);
        }}
        onBlur={(e) => {
          if (!e.currentTarget.contains(e.relatedTarget)) setOpen(false);
        }}
      >
        <button
          className="notice-toggle"
          type="button"
          aria-label={label}
          title={label}
          aria-expanded={open}
          onClick={() => setOpen(!open)}
        >
          <svg
            width="20"
            height="20"
            viewBox="0 0 24 24"
            stroke="currentColor"
            fill="none"
            strokeWidth="1.7"
            strokeLinecap="round"
            aria-hidden="true"
          >
            <path d="M5 10a7 7 0 0114 0v4l2 3H3l2-3zM10 20q2 3 4 0" />
            {state?.muted && <path d="M3 3l18 18" />}
          </svg>
        </button>
        {open && (
          <div className="notice-settings">
            <strong>{label}</strong>
            {inDesktop() && (
              <button
                className="companion-show"
                type="button"
                onClick={() => void showCompanion()}
              >
                {l("显示桌面伙伴", "Show desktop companion")}
              </button>
            )}
            {state && (
              <>
                <label>
                  <input
                    type="checkbox"
                    disabled={pending}
                    checked={state.muted}
                    onChange={() => void act(state.muted ? "unmute" : "mute")}
                  />
                  {l("免打扰", "Do not disturb")}
                </label>
                <label>
                  <input
                    type="checkbox"
                    disabled={pending}
                    checked={state.suggestions}
                    onChange={() => void act(state.suggestions ? "disable" : "enable")}
                  />
                  {l("估算时段建议", "Suggested time slots")}
                </label>
                <p>
                  {l(
                    "关闭建议后，手动定时仍会提醒。免打扰会暂停所有提醒。",
                    "Turning off suggestions keeps reminders for times you set. Do not disturb pauses all reminders.",
                  )}
                </p>
              </>
            )}
            {error && (
              <p role="alert">{l("提醒服务暂不可用", "Reminders unavailable")}</p>
            )}
          </div>
        )}
      </div>
      {anchor ? createPortal(content, anchor) : content}
    </>
  );
}
