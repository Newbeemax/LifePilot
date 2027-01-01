import { useState } from "react";
import type { Task } from "../../shared/tasks";
import { useLanguage } from "../../shared/language";
import type { PlanDraft } from "./PlanDraft";

/** The selection changes a local draft only. The existing plan confirmation owns persistence. */
export function StepPicker({
  title,
  steps,
  draft,
  update,
  arrange,
}: {
  arrange?: ((steps: readonly Task[], close: () => void) => React.ReactNode) | undefined;
  title: string;
  steps: readonly Task[];
  draft: PlanDraft;
  update: (next: PlanDraft) => void;
}) {
  const { text: l } = useLanguage();
  const [open, setOpen] = useState(false);
  const [excluded, setExcluded] = useState<Set<string>>(() => new Set());
  const available = draft.availableSteps(steps);
  const chosen = available.filter((task) => !excluded.has(task.id));
  const full = draft.slots.length + chosen.length > 100;
  function toggle(id: string) {
    setExcluded((previous) => {
      const next = new Set(previous);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }
  return (
    <section className="step-picker" aria-label={l("安排步骤", "Plan steps")}>
      <h2>{title}</h2>
      {available.length === 0 ? (
        <p>
          {l(
            "没有可添加的步骤。已结束、已安排或已改期的步骤会自动跳过。",
            "No more steps to add. Closed, scheduled and deferred steps are skipped.",
          )}
        </p>
      ) : (
        <>
          <p>
            {l(
              "勾选要加入当天草稿的步骤。确认计划后才会保存。",
              "Choose steps for this day. Only confirming the plan saves your changes.",
            )}
          </p>
          {available.map((task) => (
            <label key={task.id}>
              <input
                type="checkbox"
                checked={!excluded.has(task.id)}
                onChange={() => toggle(task.id)}
              />
              {task.title}
            </label>
          ))}
          {arrange && (
            <div className="spread-launch">
              <button
                type="button"
                className="plan-secondary"
                disabled={!chosen.length || chosen.length > 14 || draft.dirty}
                onClick={() => setOpen(true)}
              >
                {l("跨日排程", "Schedule across days")}
              </button>
              <span>
                {draft.dirty
                  ? l("请先处理当天草稿。", "Finish the current draft first.")
                  : l(
                      "按日期和时段安排，支持重复练习。",
                      "Choose daily times and repeated practice.",
                    )}
              </span>
              {open && arrange(chosen, () => setOpen(false))}
            </div>
          )}
          {full && (
            <p role="alert">
              {l(
                "当天最多安排 100 项，请减少所选步骤。",
                "Limit of 100 entries per day. Select fewer steps.",
              )}
            </p>
          )}
          <button
            type="button"
            className="plan-secondary"
            disabled={!chosen.length || full}
            onClick={() => update(draft.addSteps(chosen))}
          >
            {l("加入所选步骤", "Add selected steps")} ({chosen.length})
          </button>
        </>
      )}
    </section>
  );
}
