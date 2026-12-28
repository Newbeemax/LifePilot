import { useLanguage } from "../../shared/language";
import { useState, type FormEvent } from "react";
import type { Task } from "../../shared/tasks";
import { labels } from "./TaskList";
type Outcome = "completed" | "partial" | "cancelled";
/** Only a confirmed choice records an outcome. Dismissing the panel never changes task state. */
export function OutcomeForm({
  task,
  busy,
  confirm,
  cancel,
}: {
  task: Task;
  busy: boolean;
  confirm: (state: Outcome, note?: string) => void;
  cancel: () => void;
}) {
  const { t } = useLanguage();
  const [choice, setChoice] = useState<Outcome>("completed");
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const note = String(new FormData(event.currentTarget).get("note") ?? "").trim();
    confirm(choice, note || undefined);
  }
  return (
    <form className="lp-results" onSubmit={submit}>
      <fieldset disabled={busy}>
        <legend>{t("记录结果")}</legend>
        <div className="lp-choice">
          {(["completed", "partial", "cancelled"] as const).map(
            (value) =>
              task.state !== value && (
                <label key={value}>
                  <input
                    type="radio"
                    name="result"
                    value={value}
                    checked={choice === value}
                    onChange={() => setChoice(value)}
                  />
                  {t(labels[value])}
                </label>
              ),
          )}
        </div>
        <div className="lp-line">
          <input
            className="lp-title"
            name="note"
            aria-label={t("结果备注")}
            maxLength={2000}
            placeholder={t("备注（选填）")}
          />
          <button type="button" onClick={cancel}>
            {t("返回")}
          </button>
          <button type="submit" className="lp-primary">
            {t("确认")}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
