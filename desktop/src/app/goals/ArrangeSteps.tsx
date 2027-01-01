import { useState, useEffect, useRef } from "react";
import { useLanguage } from "../../shared/language";
import type { Task } from "../../shared/tasks";
import { dayInZone, shiftDay } from "../../features/plans/PlanDraft";
import { GoalService, type View } from "../../platform/goals";
import { propose } from "./propose";
import { TimeWindows } from "./TimeWindows";
import { WeekSummary } from "./Week";
import "./goals.css";

export type ArrangeProps = {
  day: string;
  zone: string;
  close: () => void;
  done: (day: string) => void;
  expired: () => void;
  steps: readonly Task[];
};
// Existing actions stay local. Extra occurrences become independent tasks only on confirmation.
export function ArrangeSteps({ day, zone, steps, close, done, expired }: ArrangeProps) {
  const { text: l } = useLanguage();
  const modal = useRef<HTMLDialogElement>(null);
  const api = useRef<GoalService | null>(null);
  const today = dayInZone(zone);
  const first = day > today && day <= shiftDay(today, 14) ? day : undefined;
  const [rows, change] = useState(() =>
    steps.map((s) => ({
      id: s.id,
      minutes: Number(
        s.title.match(/(?<!\d)([1-9]\d{0,2})\s*(?:分钟|min\b)/i)?.[1] ?? 30,
      ),
      repeat: 1,
    })),
  );
  const count = rows.reduce((sum, p) => sum + p.repeat, 0);
  const [hours, set] = useState(() => propose(zone, "", steps.length, first));
  const [preview, show] = useState<View>();
  const [busy, wait] = useState(false);
  const [error, fail] = useState("");
  useEffect(() => {
    const el = modal.current;
    el?.showModal();
    return () => {
      api.current?.cancel();
      el?.close();
    };
  }, []);
  async function run() {
    if (busy) return;
    wait(true);
    fail("");
    if (!preview) {
      api.current?.cancel();
      api.current = new GoalService();
    }
    const client = api.current;
    try {
      if (!client) throw Error();
      if (preview) {
        const receipt = await client.send("schedule", { token: preview.token });
        if (receipt.status !== "saved" || !receipt.confirmed[0]) throw Error();
        done(receipt.confirmed[0]);
      } else {
        const view = await client.send("arrange", {
          arrangement: { picks: rows, hours },
        });
        if (view.status !== "reviewed") throw Error();
        show(view);
        if (modal.current) modal.current.scrollTop = 0;
      }
    } catch (e) {
      if (e instanceof Error && ["UNAUTHENTICATED", "FORBIDDEN"].includes(e.message))
        expired();
      else
        fail(
          l(
            "请核对时段，取消勾选已在其他日期排期的步骤，再重新预览。",
            "Check the times, deselect steps scheduled on other dates and preview again.",
          ),
        );
    } finally {
      wait(false);
    }
  }
  const invalid =
    rows.some(
      (p) =>
        ![p.minutes, p.repeat].every(Number.isInteger) ||
        p.minutes < 1 ||
        p.minutes > 1439 ||
        p.repeat < 1,
    ) ||
    count > 14 ||
    !hours.length ||
    hours.some((h) => !h.start || h.start >= h.end);
  return (
    <dialog
      ref={modal}
      className="draft-panel gg"
      onCancel={(e) => {
        e.preventDefault();
        if (!busy) close();
      }}
    >
      <fieldset disabled={busy}>
        <div className="gg-bar">
          <h2>{l("跨日排程", "Schedule across days")}</h2>
          <button onClick={close}>{l("关闭", "Close")}</button>
        </div>
        <p>
          {l(
            "按顺序每天一项，最多 14 项。时长为建议值。首次使用原任务，重复练习将新增独立子任务。",
            "One action per day, up to 14. Adjust the estimates below. Each repeat adds a separate subtask after the original.",
          )}
        </p>
        {!preview ? (
          <>
            <TimeWindows
              count={count}
              hours={hours}
              set={set}
              zone={zone}
              first={first}
            />
            {rows.map((row, i) => (
              <section key={row.id}>
                <b>{steps[i]?.title}</b>
                <div className="gg-bar">
                  {(["minutes", "repeat"] as const).map((k) => (
                    <label key={k}>
                      {k === "minutes"
                        ? l("每次分钟数", "Minutes per session")
                        : l("安排天数", "Days")}
                      <input
                        type="number"
                        min={1}
                        max={k === "repeat" ? 14 : 1439}
                        value={row[k] || ""}
                        onChange={(e) => {
                          const value = Number(e.target.value);
                          change(rows.map((r) => (r === row ? { ...r, [k]: value } : r)));
                          if (k === "repeat" && Number.isInteger(value) && value > 0) {
                            const size = count - row.repeat + value;
                            if (
                              size <= 14 &&
                              hours.length > 0 &&
                              (hours.length === count || row.repeat === 0)
                            ) {
                              const last = hours.at(-1);
                              if (!last) return;
                              const updated = hours.slice(0, size);
                              for (let n = 1; updated.length < size; n++)
                                updated.push({ ...last, day: shiftDay(last.day, n) });
                              if (updated.every((h) => h.day <= shiftDay(today, 27)))
                                set(updated);
                            }
                          }
                        }}
                      />
                    </label>
                  ))}
                </div>
              </section>
            ))}
            {count > 14 && (
              <p className="gg-warn">
                {l("总天数不能超过 14 天。", "Limit the total to 14 days.")}
              </p>
            )}
            <button className="gg-main" disabled={invalid} onClick={run}>
              {l("预览每日时段", "Preview daily times")} ({count})
            </button>
          </>
        ) : (
          <>
            <strong>
              {preview.slots.length}/{count}{" "}
              {l("项已排入预览，新增子任务", "placed in preview. New subtasks")} ·{" "}
              {count - rows.length}
            </strong>
            <WeekSummary view={preview} confirm={() => {}} busy={busy} />
            {preview.slots.length < count && (
              <p className="gg-warn">
                {l(
                  "可用时段不足，请增加日期或修改时段后再确认。",
                  "Add dates or adjust windows to fit all actions before confirming.",
                )}
              </p>
            )}
            <div className="gg-bar">
              <button
                onClick={() => {
                  show(undefined);
                  fail("");
                }}
              >
                {l("修改", "Edit")}
              </button>
              <button
                className="gg-main"
                disabled={preview.slots.length !== count}
                onClick={run}
              >
                {l("确认写入每日计划", "Confirm schedule")}
              </button>
            </div>
          </>
        )}
        {error && <p role="alert">{error}</p>}
      </fieldset>
    </dialog>
  );
}
