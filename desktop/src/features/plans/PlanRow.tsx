import type { Task } from "../../shared/tasks";
import { useLanguage } from "../../shared/language";
import { type PlanDraft, closed } from "./PlanDraft";

/** UI actions move one occurrence. They never change the task's execution state. */
export function PlanRow({
  index,
  draft,
  task,
  title,
  scheduling,
  update,
  move,
}: {
  index: number;
  draft: PlanDraft;
  task: Task | undefined;
  title: string;
  scheduling: boolean;
  update: (next: PlanDraft) => void;
  move: (index: number) => void;
}) {
  const { text: l, t } = useLanguage();
  const row = draft.slots[index];
  if (!row) return null;
  const done = closed(task);
  function time(key: "start" | "end", value: string) {
    update(draft.update(index, { [key]: value || null, estimated: false }));
  }
  return (
    <li className="plan-row">
      <div className="plan-row-head">
        <span className="plan-ordinal">{index + 1}</span>
        <h2>{title}</h2>
        <div>
          <button
            aria-label={l("上移", "Move up") + " " + title}
            disabled={!index}
            onClick={() => update(draft.reorder(index, -1))}
          >
            ↑
          </button>
          <button
            aria-label={l("下移", "Move down") + " " + title}
            disabled={index === draft.slots.length - 1}
            onClick={() => update(draft.reorder(index, 1))}
          >
            ↓
          </button>
          <button
            aria-label={l("从计划移除", "Remove from plan") + " " + title}
            title={l("从计划移除", "Remove from plan")}
            onClick={() => update(draft.remove(index))}
          >
            ×
          </button>
        </div>
      </div>
      <div className="plan-row-details">
        <span>
          {done
            ? task?.state === "completed"
              ? t("已完成")
              : t("已结束")
            : row.estimated
              ? l("建议时段", "Suggested")
              : row.start || row.end
                ? l("固定时段", "Fixed")
                : l("不定时", "Flexible")}
        </span>
        <input
          type="time"
          disabled={done}
          aria-label={l("开始时间", "Start time") + " " + title}
          value={row.start ?? ""}
          onChange={(e) => time("start", e.target.value)}
        />
        <span>–</span>
        <input
          type="time"
          disabled={done}
          aria-label={l("结束时间", "End time") + " " + title}
          value={row.end ?? ""}
          onChange={(e) => time("end", e.target.value)}
        />
        {!done && (row.start || row.end) && (
          <button
            onClick={() =>
              update(draft.update(index, { start: null, end: null, estimated: false }))
            }
          >
            {l("清空时间", "Clear times")}
          </button>
        )}
        {!done && scheduling && (!row.start || row.estimated) && (
          <label>
            <input
              aria-label={l("预计分钟", "Minutes") + " " + title}
              type="number"
              min="1"
              max="1439"
              value={row.duration || ""}
              onChange={(e) =>
                update(draft.update(index, { duration: Number(e.target.value) }))
              }
            />{" "}
            {l("分钟", "min")}
          </label>
        )}
        {!done && (
          <button
            aria-label={l("改期", "Reschedule") + " " + title}
            className="move-day"
            onClick={() => move(index)}
          >
            {l("改期", "Reschedule")} →
          </button>
        )}
      </div>
    </li>
  );
}
