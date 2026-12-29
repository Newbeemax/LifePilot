import { useState } from "react";
import { BrandMark } from "../shared/ui/BrandMark";
import { LanguageSwitch } from "../shared/ui/LanguageSwitch";
import { useLanguage } from "../shared/language";
import { TaskWorkspace } from "../features/tasks/TaskWorkspace";
import { PlanWorkspace } from "../features/plans/PlanWorkspace";
import { tasks } from "../platform/tasks";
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
  const [planning, setPlanning] = useState(false);
  const [dirty, setDirty] = useState(false);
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
          <Backup onSessionExpired={onSessionExpired} />
          <LanguageSwitch />
          <span aria-hidden="true">{username.slice(0, 1).toUpperCase()}</span>
          <b title={zone}>{username}</b>
        </div>
      </header>
      <div hidden={planning}>
        <TaskWorkspace api={tasks} zone={zone} onSessionExpired={onSessionExpired} />
      </div>
      {(planning || dirty) && (
        <div hidden={!planning}>
          <PlanWorkspace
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
