import { useState, type ReactNode } from "react";
import { useLanguage } from "../../shared/language";
import type { Task } from "../../shared/tasks";
import { TaskList, labels } from "./TaskList";

/** Progress is a projection of confirmed step states, never a parent transition. */
export function StepGroup({
  root,
  steps,
  visible,
  locked,
  planSteps,
  renderRow,
}: {
  root: Task;
  steps: readonly Task[];
  visible: ReadonlySet<string>;
  locked: boolean;
  planSteps: ((id: string) => void) | undefined;
  renderRow: (task: Task) => ReactNode;
}) {
  const { text: l, t } = useLanguage();
  const [expanded, setExpanded] = useState(true);
  const showParent = visible.has(root.id);
  const done = steps.filter((s) => s.state === "completed").length;
  const skipped = steps.filter((s) => s.state === "cancelled").length;
  const open = steps.length - done - skipped;
  const matches = steps.some((s) => visible.has(s.id));
  if (!showParent && !matches) return null;
  return (
    <li className="lp-group">
      <div className="step-summary">
        <button
          type="button"
          disabled={locked}
          aria-expanded={expanded}
          aria-label={
            (expanded ? l("收起 ", "Collapse ") : l("展开 ", "Expand ")) + root.title
          }
          onClick={() => setExpanded(!expanded)}
        >
          <span aria-hidden="true">{expanded ? "▾" : "▸"}</span>
          {l("主任务", "Goal")}
        </button>
        <progress
          value={done}
          max={steps.length}
          aria-label={l("已完成步骤", "Completed steps")}
        />
        <span>
          {done}/{steps.length}{" "}
          {l("步已完成", steps.length === 1 ? "step complete" : "steps complete")}
        </span>
        {skipped > 0 && (
          <span>
            {skipped} {l("步已取消", "cancelled")}
          </span>
        )}
        {planSteps && open > 0 && (
          <button
            className="step-plan"
            type="button"
            disabled={locked}
            onClick={() => planSteps(root.id)}
          >
            {l("安排步骤", "Plan steps")} →
          </button>
        )}
      </div>
      {(!showParent || !expanded) && (
        <p className="step-context">
          {root.title} · {t(labels[root.state])}
        </p>
      )}
      {expanded && (
        <>
          {showParent && <ul className="step-root">{renderRow(root)}</ul>}
          {matches && (
            <ol className="step-items">
              {steps.map((s, i) =>
                visible.has(s.id) ? (
                  <li key={s.id} value={i + 1}>
                    <ul>{renderRow(s)}</ul>
                  </li>
                ) : null,
              )}
            </ol>
          )}
          {!open && !TaskList.closed(root) && (
            <p className="step-context">
              {l(
                "步骤均已结束，请自行确认主任务结果。",
                "All steps have ended. Please confirm the goal outcome separately.",
              )}
            </p>
          )}
        </>
      )}
    </li>
  );
}
