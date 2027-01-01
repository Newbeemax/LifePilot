import type { Hour, View } from "../../platform/goals";
import { dayInZone, shiftDay } from "../../features/plans/PlanDraft";
import { useLanguage } from "../../shared/language";

export function WeekEditor({
  hours,
  set,
  zone,
}: {
  hours: Hour[];
  set: (hours: Hour[]) => void;
  zone: string;
}) {
  const { text: l, en } = useLanguage();
  const today = dayInZone(zone);
  return (
    <details className="gg-hours">
      <summary>
        {l("逐日调整可用时段", "Customise individual days")} · {hours.length}
      </summary>
      <p>
        {l(
          "可选。只在勾选的时段内试排，不填写则按顺序列出。",
          "Optional. Only selected windows can receive a time. Leave blank for an ordered list.",
        )}
      </p>
      {Array.from({ length: 28 }, (_, i) => {
        const day = shiftDay(today, i);
        const windows = hours.filter((h) => h.day === day);
        const label = new Date(day + "T12:00:00Z").toLocaleDateString(
          en ? "en-AU" : "zh-CN",
          { timeZone: "UTC", weekday: "short", month: "short", day: "numeric" },
        );
        return (
          <div className="gg-day" key={day}>
            <label>
              <input
                type="checkbox"
                checked={!!windows.length}
                onChange={(e) =>
                  set(
                    e.target.checked
                      ? [...hours, { day, start: "19:00", end: "22:00" }]
                      : hours.filter((h) => h.day !== day),
                  )
                }
              />
              {label}
            </label>
            <div>
              {windows.map((row, n) => (
                <div key={n} className="gg-bar">
                  {(["start", "end"] as const).map((k) => (
                    <input
                      key={k}
                      type="time"
                      aria-label={
                        label +
                        " " +
                        (n + 1) +
                        " " +
                        (k === "start" ? l("开始", "Start") : l("结束", "End"))
                      }
                      value={row[k]}
                      onChange={(e) =>
                        set(
                          hours.map((h) =>
                            h === row ? { ...h, [k]: e.target.value } : h,
                          ),
                        )
                      }
                    />
                  ))}
                  {windows.length === 1 ? (
                    <button
                      onClick={() => set([...hours, { day, start: "", end: "" }])}
                      aria-label={l("添加空档", "Add window")}
                    >
                      ＋
                    </button>
                  ) : (
                    <button
                      onClick={() => set(hours.filter((h) => h !== row))}
                      aria-label={l("删除空档", "Remove window")}
                    >
                      −
                    </button>
                  )}
                </div>
              ))}
            </div>
          </div>
        );
      })}
    </details>
  );
}

export function WeekSummary({
  view,
  confirm,
  busy,
}: {
  view: View;
  confirm: (day: string) => void;
  busy: boolean;
}) {
  const { text: l } = useLanguage();
  const days = [...new Set(view.slots.map((s) => s.day))];
  const next = days.find((d) => !view.confirmed.includes(d));
  return (
    <div className="gg-week">
      {view.gap > 0 && (
        <p className="gg-warn">
          {l("空档还差", "Short by")} {view.gap}{" "}
          {l(
            "分钟。已保留完整时长，可缩小行动范围后再预览。",
            "min. Durations remain unchanged. Reduce scope and preview again if needed.",
          )}
        </p>
      )}
      {days.map((day) => (
        <section key={day}>
          <div className="gg-bar">
            <b>
              {day} ·{" "}
              {new Date(day + "T12:00:00Z").toLocaleDateString(l("zh-CN", "en-AU"), {
                timeZone: "UTC",
                weekday: "long",
              })}
            </b>
            {view.status === "saved" &&
              (view.confirmed.includes(day) ? (
                <span>{l("已加入计划", "Scheduled")}</span>
              ) : (
                <button disabled={busy || day !== next} onClick={() => confirm(day)}>
                  {l("确认当天", "Confirm day")}
                </button>
              ))}
          </div>
          {view.slots
            .filter((s) => s.day === day)
            .map((s) => (
              <p key={s.index}>
                <time>
                  {s.start} – {s.end}
                </time>
                {" · "}
                {view.steps[s.index]?.minutes} min
                <b className="gg-activity">{view.steps[s.index]?.title}</b>
                {view.steps[s.index]?.evidence && (
                  <span>
                    {l("核验", "Check")} · {view.steps[s.index]?.evidence}
                  </span>
                )}
              </p>
            ))}
        </section>
      ))}
      {view.steps.some((_, i) => !view.slots.some((s) => s.index === i)) && (
        <section>
          <b>{l("暂不排期", "Unscheduled")}</b>
          {view.steps.map(
            (step, i) =>
              !view.slots.some((s) => s.index === i) && (
                <p key={i}>
                  {i + 1}. {step.title} · {step.minutes} min{" "}
                  {step.evidence && <span> · {step.evidence}</span>}
                </p>
              ),
          )}
        </section>
      )}
    </div>
  );
}
