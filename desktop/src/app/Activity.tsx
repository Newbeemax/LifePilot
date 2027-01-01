import { inDesktop } from "../platform/ipc";
import { useEffect, useState, useRef } from "react";
import { useLanguage } from "../shared/language";
import { activity, validName, type ActivityView } from "../platform/activity";
import "./activity.css";

/** Configuration is opt-in. Reading the report never starts a new grant. */
export function Activity({ onSessionExpired }: { onSessionExpired: () => void }) {
  const { text: l } = useLanguage();
  const dialog = useRef<HTMLDialogElement>(null);
  const [view, setView] = useState<ActivityView>();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const [name, setName] = useState("");
  const [confirm, setConfirm] = useState(false);
  const [fg, setFg] = useState(false);
  const [timing, setTiming] = useState(false);
  const [idle, setIdle] = useState(false);
  const serial = useRef(0);
  const [trayRevision, setTrayRevision] = useState(0);
  const label = l("本地活动", "Local activity");
  useEffect(() => {
    if (!inDesktop()) return;
    function paused() {
      setTrayRevision((n) => n + 1);
    }
    window.addEventListener("lp-activity-paused", paused);
    let live = true;
    const version = ++serial.current;
    void activity({ action: "view" })
      .then((data) => {
        if (live && version === serial.current) {
          setView(data);
          setIdle(data.idle);
        }
      })
      .catch(() => {
        if (live && version === serial.current) setFailed(true);
      });
    return () => {
      live = false;
      window.removeEventListener("lp-activity-paused", paused);
    };
  }, [trayRevision]);
  async function run(command: Parameters<typeof activity>[0]) {
    serial.current++;
    setBusy(true);
    setFailed(false);
    setConfirm(false);
    try {
      const next = await activity(command);
      setView(next);
      if (command.action === "exclude") setName("");
      if (command.action !== "view" || !command.day) {
        setFg(false);
        setTiming(false);
        setIdle(next.idle);
      }
    } catch (e) {
      if (e instanceof Error && ["UNAUTHENTICATED", "FORBIDDEN"].includes(e.message))
        onSessionExpired();
      else setFailed(true);
    } finally {
      setBusy(false);
    }
  }
  function duration(ms: number) {
    const mins = Math.floor(ms / 60000);
    if (mins >= 60)
      return Math.floor(mins / 60) + l(" 小时 ", " h ") + (mins % 60) + l(" 分", " min");
    if (mins) return mins + l(" 分钟", " min");
    return Math.max(1, Math.round(ms / 1000)) + l(" 秒", " sec");
  }
  const running = view?.running;
  const title = failed
    ? l("活动状态未知", "Activity status unknown")
    : running
      ? l("正在记录本地活动", "Recording local activity")
      : label;
  const total = view?.totals.reduce((sum, row) => sum + row.ms, 0) ?? 0;
  return (
    <>
      <button
        type="button"
        className="activity-open"
        aria-label={title}
        title={title}
        aria-haspopup="dialog"
        data-live={running}
        onClick={() => {
          setConfirm(false);
          setName("");
          dialog.current?.showModal();
          void run({ action: "view" });
        }}
      >
        <svg
          aria-hidden="true"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth="1.8"
          strokeLinecap="round"
        >
          <path d="M4 19h16M6 15v-4m6 4V4m6 11V8" />
        </svg>
      </button>
      <dialog
        ref={dialog}
        className="lp-backup activity-panel"
        aria-labelledby="activity-heading"
        onCancel={(e) => {
          if (busy) e.preventDefault();
        }}
      >
        <header>
          <h2 id="activity-heading">{label}</h2>
          <button type="button" disabled={busy} onClick={() => dialog.current?.close()}>
            {l("关闭", "Close")}
          </button>
        </header>
        {failed && (
          <p role="alert">
            {l(
              "无法确认当前状态。请在 Windows 安装版中重试。",
              "Status unavailable. Retry in the installed Windows app.",
            )}
            <button onClick={() => void run({ action: "view" })}>
              {l("重试", "Retry")}
            </button>
          </p>
        )}
        {!view && busy && <p role="status">{l("正在读取…", "Loading…")}</p>}
        {view && (
          <fieldset disabled={busy}>
            <section className="activity-permissions">
              <div className="activity-line">
                <strong>
                  {failed
                    ? title
                    : running
                      ? l("正在记录", "Recording")
                      : l("记录已停止", "Recording off")}
                </strong>
                {running && (
                  <button
                    className="lp-primary"
                    onClick={() => void run({ action: "pause" })}
                  >
                    {l("暂停记录", "Pause")}
                  </button>
                )}
              </div>
              <p>
                {l(
                  "私人数据仅保存在本机。授权后每 5 秒采样一次，登录后在托盘中也会继续。不读取窗口标题、按键内容或截图。",
                  "Private to this PC. Once enabled, sampling runs every 5 seconds while signed in, including in the tray. No window titles, keystrokes or screenshots.",
                )}
              </p>
              {running ? (
                <p>
                  {view.idle
                    ? l(
                        "连续 60 秒无输入后跳过记录。",
                        "Sampling skips periods after 60 seconds without input.",
                      )
                    : l(
                        "空闲检测已关闭，前台时长可能包含空闲时间。",
                        "Idle detection is off. Foreground time may include idle time.",
                      )}
                </p>
              ) : (
                <>
                  <label>
                    <input
                      type="checkbox"
                      checked={fg}
                      onChange={(e) => setFg(e.target.checked)}
                    />
                    {l(
                      "允许读取前台应用名（必选）",
                      "Allow foreground app names (required)",
                    )}
                  </label>
                  <label>
                    <input
                      type="checkbox"
                      checked={timing}
                      onChange={(e) => setTiming(e.target.checked)}
                    />
                    {l(
                      "允许保存活动起止时间（必选）",
                      "Allow recording start and end times (required)",
                    )}
                  </label>
                  <label>
                    <input
                      type="checkbox"
                      checked={idle}
                      onChange={(e) => setIdle(e.target.checked)}
                    />
                    {l(
                      "检测空闲，60 秒无输入后跳过记录",
                      "Detect idle time and skip after 60 seconds without input",
                    )}
                  </label>
                </>
              )}
              <div className="activity-actions">
                {!running && (
                  <button
                    className="lp-primary"
                    disabled={!fg || !timing || failed}
                    onClick={() =>
                      void run({ action: "start", foreground: true, active: true, idle })
                    }
                  >
                    {l("开始记录", "Start recording")}
                  </button>
                )}
                <button onClick={() => void run({ action: "revoke" })}>
                  {l("撤销全部授权", "Revoke access")}
                </button>
              </div>
            </section>
            <section>
              <h3>{l("排除应用", "Excluded apps")}</h3>
              <p>
                {l(
                  "排除会立即移除该应用的任务关联和相关提醒设置，历史记录保留。",
                  "Excluding an app removes its task links and related check-ins immediately. Past records are kept.",
                )}
              </p>
              <form
                className="activity-line"
                onSubmit={(e) => {
                  e.preventDefault();
                  if (validName(name.trim()) && !busy)
                    void run({ action: "exclude", app: name.trim() });
                }}
              >
                <input
                  aria-label={l("程序文件名", "Executable name")}
                  autoComplete="off"
                  placeholder="example.exe"
                  maxLength={255}
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                />
                <button disabled={!validName(name.trim()) || view.excluded.length >= 100}>
                  {l("排除", "Exclude")}
                </button>
              </form>
              {view.excluded.map((app) => (
                <div key={app} className="activity-line">
                  <strong>{app}</strong>
                  <button onClick={() => void run({ action: "include", app })}>
                    {l("移除", "Remove")}
                  </button>
                </div>
              ))}
            </section>
            <section>
              <div className="activity-line">
                <h3>{l("每日前台时长", "Daily foreground time")}</h3>
                <input
                  aria-label={l("报告日期", "Report date")}
                  type="date"
                  value={view.day}
                  onChange={(e) => {
                    if (e.target.value) void run({ action: "view", day: e.target.value });
                  }}
                />
                <button onClick={() => void run({ action: "view", day: view.day })}>
                  {l("刷新", "Refresh")}
                </button>
              </div>
              {total === 0 ? (
                <p>{l("当天没有活动记录。", "No activity recorded for this day.")}</p>
              ) : (
                view.totals.map((row) => (
                  <div className="activity-usage" key={row.app}>
                    <strong>{row.app}</strong>
                    <meter min="0" max={total} value={row.ms} aria-label={row.app} />
                    {duration(row.ms)}
                  </div>
                ))
              )}
              <p>
                {l(
                  "时长不代表任务成果。明细保留 14 天，汇总保留 90 天，均不随备份迁移。",
                  "Time does not indicate task completion. Details are retained for 14 days and totals for 90 days. Both stay out of backups.",
                )}
              </p>
              {confirm ? (
                <>
                  <p role="alert">
                    {l(
                      "将暂停记录并删除所有日期的明细和汇总，保留排除列表和任务。此操作无法撤销。",
                      "This pauses recording and permanently deletes all activity details and totals for every day. Exclusions and tasks are kept.",
                    )}
                  </p>
                  <button onClick={() => setConfirm(false)}>{l("取消", "Cancel")}</button>
                  <button
                    className="activity-delete"
                    onClick={() => void run({ action: "clear" })}
                  >
                    {l("确认清除", "Confirm deletion")}
                  </button>
                </>
              ) : (
                <button className="activity-delete" onClick={() => setConfirm(true)}>
                  {l("清除全部活动记录", "Clear all activity")}
                </button>
              )}
            </section>
          </fieldset>
        )}
      </dialog>
    </>
  );
}
