import { useLanguage } from "../../shared/language";
import { useState, type FormEvent } from "react";
import type { Task, TaskInput } from "../../shared/tasks";
import { Icon } from "./TaskIcon";
// A datetime-local field uses this device's wall clock. The API only sees UTC instants.
function inputTime(iso: string | null) {
  if (!iso) return "";
  const date = new Date(iso);
  return new Date(date.getTime() - date.getTimezoneOffset() * 60000)
    .toISOString()
    .slice(0, 16);
}
/** One editor for new and existing tasks. An unchanged deadline retains its original precision. */
export function TaskForm({
  task,
  busy,
  save,
  cancel,
}: {
  task?: Task;
  busy: boolean;
  save: (v: TaskInput) => Promise<boolean>;
  cancel?: () => void;
}) {
  const { t } = useLanguage();
  const [details, setDetails] = useState(Boolean(task));
  const [error, setError] = useState("");
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    const title = String(data.get("title") ?? "").trim();
    const priority = (Number(data.get("priority")) || null) as TaskInput["priority"];
    const due = String(data.get("due") ?? "");
    if (!title) {
      setError("请先写下任务名称。");
      return;
    }
    let dueAt = task?.dueAt ?? null;
    if (due !== inputTime(dueAt)) {
      const date = new Date(due);
      if (
        due &&
        (!Number.isFinite(date.getTime()) ||
          inputTime(date.toISOString()) !== due ||
          date.getFullYear() < 1000 ||
          date.getFullYear() > 9999)
      ) {
        setError("请检查本机日期和时间。");
        return;
      }
      dueAt = due ? date.toISOString() : null;
    }
    setError("");
    if ((await save({ title, priority, dueAt })) && !task) {
      form.reset();
      setDetails(false);
      form.querySelector("input")?.focus();
    }
  }
  return (
    <form noValidate onSubmit={submit} className={task ? "lp-edit" : "lp-compose"}>
      <fieldset disabled={busy}>
        <div className="lp-line">
          {!task && <Icon name="plus" />}
          <input
            className="lp-title"
            aria-label={task ? t("编辑任务名称") : t("新任务名称")}
            autoComplete="off"
            name="title"
            maxLength={255}
            defaultValue={task?.title ?? ""}
            required
            placeholder={t("想做点什么？写下一个小任务…")}
          />
          {!task && (
            <button
              className="lp-control"
              type="button"
              title={t("截止时间与优先级")}
              aria-label={t("截止时间与优先级")}
              aria-expanded={details}
              onClick={() => setDetails(!details)}
            >
              <Icon name="options" />
            </button>
          )}
          {cancel && (
            <button type="button" onClick={cancel}>
              {t("取消")}
            </button>
          )}
          <button className="lp-primary" type="submit">
            {task ? t("保存") : t("添加")}
          </button>
        </div>
        <div className="lp-options" hidden={!details}>
          <label>
            {t("截止时间（本机）")}
            <input
              name="due"
              type="datetime-local"
              min="1000-01-01T00:00"
              max="9999-12-31T23:59"
              defaultValue={inputTime(task?.dueAt ?? null)}
            />
          </label>
          <label>
            {t("优先级")}
            <select name="priority" defaultValue={task?.priority ?? ""}>
              <option value="">{t("自动建议")}</option>
              <option value="3">{t("高")}</option>
              <option value="2">{t("中")}</option>
              <option value="1">{t("低")}</option>
            </select>
          </label>
        </div>
      </fieldset>
      {error && (
        <p className="lp-alert" role="alert">
          {t(error)}
        </p>
      )}
    </form>
  );
}
