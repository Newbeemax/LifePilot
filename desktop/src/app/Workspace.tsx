import { useEffect, useRef, useState } from "react";
import { BrandMark } from "../shared/ui/BrandMark";
import { LanguageSwitch } from "../shared/ui/LanguageSwitch";
import { useLanguage } from "../shared/language";
import { TaskWorkspace } from "../features/tasks/TaskWorkspace";
import { dayInZone } from "../features/plans/PlanDraft";
import { PlanWorkspace } from "../features/plans/PlanWorkspace";
import { tasks } from "../platform/tasks";
import { AiPlan } from "./AiPlan";
import { ModelSettings } from "./goals/ProviderPanel";
import { ArrangeSteps } from "./goals/ArrangeSteps";
import { GoalPlanner } from "./goals/GoalPlanner";
import { TaskDrafts } from "./TaskDrafts";
import { Reminders } from "./Reminders";
import { TaskApps, FocusPrompt } from "./TaskApps";
import type { Task } from "../shared/tasks";
import { Activity } from "./Activity";
import { Backup } from "./Backup";
import { plans } from "../platform/plans";

/** Keep the task form mounted when previewing a plan. Unsaved changes stay local. */
export function Workspace({
  username,
  zone,
  onSessionExpired,
}: {
  username: string;
  zone: string;
  onSessionExpired: () => void;
}) {
  const { t } = useLanguage();
  const [appTask, setAppTask] = useState<Task>();
  const [anchor, setAnchor] = useState<HTMLDivElement | null>(null);
  const [seed, setSeed] = useState<string>();
  const [forward, send] = useState<string>();
  const [planning, setPlanning] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [catalogVersion, setCatalogVersion] = useState(0);
  const [revision, setRevision] = useState(0);
  const started = useRef<((id: string) => void) | null>(null);
  const [goal, setGoal] = useState<string>();
  const chooseGoal = useRef<((id: string) => void) | null>(null);
  function planSteps(id: string) {
    if (!dirty) setTarget(undefined);
    setGoal(id);
    chooseGoal.current?.(id);
    setPlanning(true);
  }
  const [target, setTarget] = useState<{ day: string; key: number }>();
  // The native companion can start a task while this WebView is suspended.
  useEffect(() => {
    function sync() {
      setCatalogVersion((n) => n + 1);
      setRevision((n) => n + 1);
    }
    function viewTasks() {
      if (!document.querySelector("dialog[open]")) setPlanning(false);
    }
    function viewPlan() {
      if (document.querySelector("dialog[open]")) return;
      // Due slots belong to the local day. Never replace an unsaved planning draft.
      if (!dirty) {
        setGoal(undefined);
        setTarget((previous) => ({
          day: dayInZone(zone),
          key: (previous?.key ?? 0) + 1,
        }));
      }
      setPlanning(true);
    }
    window.addEventListener("lp-companion-tasks", viewTasks);
    window.addEventListener("lp-companion-change", sync);
    window.addEventListener("lp-companion-plan", viewPlan);
    return () => {
      window.removeEventListener("lp-companion-tasks", viewTasks);
      window.removeEventListener("lp-companion-change", sync);
      window.removeEventListener("lp-companion-plan", viewPlan);
    };
  }, [dirty, zone]);
  function refresh() {
    setRevision((n) => n + 1);
  }
  function editDay(day: string) {
    setGoal(undefined);
    if (!dirty) setTarget((prev) => ({ day, key: (prev?.key ?? 0) + 1 }));
    setPlanning(true);
  }
  return (
    <main className="lp-work">
      <header className="lp-head">
        <div className="lp-logo">
          <BrandMark />
          <b>LifePilot</b>
        </div>
        <nav className="workspace-nav">
          <button
            type="button"
            aria-pressed={!planning}
            onClick={() => setPlanning(false)}
          >
            {t("任务")}
          </button>
          <button type="button" aria-pressed={planning} onClick={() => setPlanning(true)}>
            {t("每日计划")}
          </button>
        </nav>
        <div className="lp-user">
          <Reminders
            anchor={anchor}
            onSessionExpired={onSessionExpired}
            dirty={dirty}
            revision={revision}
            onStart={(id) => started.current?.(id)}
            onEdit={editDay}
          />
          <Activity onSessionExpired={onSessionExpired} />
          <Backup onSessionExpired={onSessionExpired} />
          <LanguageSwitch />
          <span aria-hidden="true">{username.slice(0, 1).toUpperCase()}</span>
          <b title={zone}>{username}</b>
        </div>
      </header>
      {appTask && (
        <TaskApps
          task={appTask}
          close={() => setAppTask(undefined)}
          expired={onSessionExpired}
        />
      )}
      <div ref={setAnchor} className="notice-area">
        <FocusPrompt revision={revision} expired={onSessionExpired} />
      </div>
      <div hidden={planning}>
        <TaskWorkspace
          drafts={(saved, disabled) => (
            <>
              <TaskDrafts
                disabled={disabled}
                saved={saved}
                expired={onSessionExpired}
                openGoal={setSeed}
              />
              <button
                className="draft-launch gg-launch"
                disabled={disabled}
                onClick={() => setSeed("")}
              >
                {t("目标建议")}
              </button>
              <ModelSettings />
              {seed !== undefined && (
                <GoalPlanner
                  zone={zone}
                  seed={seed}
                  openDay={dirty ? undefined : editDay}
                  saved={saved}
                  expired={onSessionExpired}
                  close={() => setSeed(undefined)}
                  handoff={(note) => {
                    send(note);
                    setSeed(undefined);
                    setPlanning(true);
                  }}
                />
              )}
            </>
          )}
          planSteps={planSteps}
          catalogVersion={catalogVersion}
          started={started}
          onApps={setAppTask}
          onChange={refresh}
          onPlan={() => setPlanning(true)}
          api={tasks}
          zone={zone}
          onSessionExpired={onSessionExpired}
        />
      </div>
      {(planning || dirty) && (
        <div hidden={!planning}>
          <PlanWorkspace
            key={target?.key}
            arrange={(steps, day, close, done) => (
              <ArrangeSteps
                steps={steps}
                day={day}
                close={close}
                done={done}
                zone={zone}
                expired={onSessionExpired}
              />
            )}
            initialGoal={goal}
            chooseGoal={chooseGoal}
            smartPlan={(day, revision, disabled, done) => (
              <AiPlan
                note={forward}
                consumed={() => send(undefined)}
                day={day}
                zone={zone}
                revision={revision}
                disabled={disabled}
                expired={onSessionExpired}
                done={(ok) => {
                  if (ok) setCatalogVersion((n) => n + 1);
                  done(ok);
                }}
              />
            )}
            initialDay={target?.day}
            onSaved={refresh}
            active={planning}
            api={plans}
            tasks={tasks}
            zone={zone}
            onSessionExpired={onSessionExpired}
            onDraft={setDirty}
          />
        </div>
      )}
    </main>
  );
}
