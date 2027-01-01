import { useState } from "react";
import { dayInZone, shiftDay } from "../../features/plans/PlanDraft";
import type { Hour } from "../../platform/goals";
import { useLanguage } from "../../shared/language";
import { WeekEditor } from "./Week";

import { propose, spread } from "./propose";
export function TimeWindows({
  hours,
  set,
  zone,
  count,
  note = "",
  first,
}: {
  hours: Hour[];
  set: (rows: Hour[]) => void;
  zone: string;
  count: number;
  note?: string;
  first?: string | undefined;
}) {
  const { text: l } = useLanguage();
  const today = dayInZone(zone);
  const [base, change] = useState<Hour>(
    () =>
      hours[0] ??
      propose(zone, note, 1, first)[0] ?? { day: today, start: "19:00", end: "22:00" },
  );
  const max = shiftDay(today, 28 - Math.min(14, Math.max(1, count || 1)));
  const valid =
    base.day >= today && base.day <= max && !!base.start && base.start < base.end;
  function edit(next: Hour) {
    change(next);
    if (
      next.day &&
      next.day >= today &&
      next.day <= max &&
      count <= 14 &&
      Number.isInteger(count)
    )
      set(spread(next, count));
    else set([]);
  }
  return (
    <div className="gg-times">
      <strong>
        {l("每日时间安排", "Daily schedule")} · {zone}
      </strong>
      <p>
        {l(
          "建议时段可修改。修改下方统一设置会重置逐日调整。预览时自动避开已有日程。",
          "Edit the suggested window for all days, then adjust individual dates. Preview skips busy times.",
        )}
      </p>
      <div className="gg-bar">
        <label>
          {l("开始日期", "First date")}
          <input
            type="date"
            min={today}
            max={max}
            value={base.day}
            onChange={(e) => edit({ ...base, day: e.target.value })}
          />
        </label>
        <label>
          {l("每天从", "Daily from")}
          <input
            type="time"
            value={base.start}
            onChange={(e) => edit({ ...base, start: e.target.value })}
          />
        </label>
        <label>
          {l("到", "Until")}
          <input
            type="time"
            value={base.end}
            onChange={(e) => edit({ ...base, end: e.target.value })}
          />
        </label>
        <button
          type="button"
          disabled={!valid || !count || !Number.isInteger(count) || count > 14}
          onClick={() => set(spread(base, count))}
        >
          {l("应用到 " + count + " 天", "Apply to " + count + " days")}
        </button>
      </div>
      {!valid && (
        <p className="gg-warn">
          {l(
            "请选择未来 28 天内的日期和同一天的有效时段。",
            "Use dates within 28 days and a valid same-day window.",
          )}
        </p>
      )}
      <WeekEditor hours={hours} zone={zone} set={set} />
      {hours.length > 0 && (
        <button type="button" onClick={() => set([])}>
          {l("清空时段", "Clear times")}
        </button>
      )}
    </div>
  );
}
