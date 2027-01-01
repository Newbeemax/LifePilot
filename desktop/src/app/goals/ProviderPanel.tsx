import { useState, useRef, useEffect } from "react";
import { useLanguage } from "../../shared/language";
import { useCloudError, useProvider, resolveModel, levels, labels } from "./provider";
export function ProviderPanel({ p }: { p: ReturnType<typeof useProvider> }) {
  const { text: l } = useLanguage();
  const issue = useCloudError();
  const { provider, level, account: a, busy } = p;
  return (
    <section className="gg-provider">
      <div className="gg-pickers">
        <label>
          {l("方案生成", "Goal generation")}
          <select
            disabled={busy}
            value={provider}
            onChange={(e) => p.select(e.target.value)}
          >
            <option value="local">Local · Qwen3.5-4B</option>
            <option value="gpt">OpenAI · ChatGPT</option>
            {["Gemini", "Claude", "DeepSeek", l("自定义模型", "Custom provider")].map(
              (x) => (
                <option key={x} value={x}>
                  {x} · {l("即将开放", "Coming soon")}
                </option>
              ),
            )}
          </select>
        </label>
        {provider === "gpt" && a.connected && (
          <label>
            {l("模型等级", "Model level")}
            <select
              disabled={busy}
              value={level}
              onChange={(e) => p.change(e.target.value)}
            >
              {levels.map((k, i) => (
                <option key={k} disabled={!resolveModel(a.models, k, "")} value={k}>
                  {l(labels[i] ?? k, k)}
                </option>
              ))}
              <optgroup label={l("账户可用型号", "Available models")}>
                {a.models.map((m) => (
                  <option key={m.slug} value={m.slug}>
                    {m.label}
                  </option>
                ))}
              </optgroup>
            </select>
          </label>
        )}
      </div>
      {provider === "gpt" ? (
        <>
          <p>
            {l(
              "仅发送本次目标、补充限制与所选方向。获取方向和展开行动各使用一次 ChatGPT 会员额度。",
              "Only your goal, constraints and selected direction go to ChatGPT. Suggestions and expansion each use your ChatGPT plan.",
            )}
          </p>
          {busy ? (
            <div role="status">
              {l(
                "正在连接，请在浏览器中完成授权（如有提示）。",
                "Connecting. Complete sign-in in your browser if prompted.",
              )}
              <button onClick={() => void p.manage("gptAbort")}>
                {l("取消连接", "Cancel connection")}
              </button>
            </div>
          ) : (
            <>
              {a.connected && (
                <p>
                  {l("会员已连接", "Plan connected")} ·{" "}
                  <b>
                    {p.model?.label ?? l("请选择可用模型", "Choose an available model")}
                  </b>{" "}
                  · {l("本次运行已报告", "Reported this session")}{" "}
                  {a.tokens.toLocaleString()} tokens
                </p>
              )}
              <div className="gg-controls">
                {(!a.connected || !!a.issue) && (
                  <button onClick={() => void p.manage("gptLogin")}>
                    {a.connected
                      ? l("重新授权", "Reconnect")
                      : l("使用 ChatGPT 登录", "Sign in with ChatGPT")}
                  </button>
                )}
                {a.connected && (
                  <>
                    <button onClick={() => void p.manage("gptRefresh")}>
                      {l("测试连接", "Test connection")}
                    </button>
                    <button onClick={() => void p.manage("gptDisconnect")}>
                      {l("断开连接", "Disconnect")}
                    </button>
                  </>
                )}
              </div>
              {p.tested && (
                <p role="status">
                  {l(
                    "已获取模型目录，未发起推理。",
                    "Model list refreshed. No inference used.",
                  )}
                </p>
              )}
              {a.issue && <p role="alert">{issue(a.issue)}</p>}
              <small>
                {l(
                  "管理用量：ChatGPT → 设置 → 使用情况",
                  "Manage usage in ChatGPT → Settings → Usage",
                )}
              </small>
            </>
          )}
        </>
      ) : provider === "local" ? (
        <p>
          {l(
            "仅在本机生成，不会发送日历或使用记录。",
            "Local generation only. Your calendar and activity stay private.",
          )}
        </p>
      ) : (
        <p role="status">
          {l(
            "该模型正在开发中，将在后续版本开放。",
            "This provider is under development and will be available in a future release.",
          )}
        </p>
      )}
    </section>
  );
}

export function ModelSettings() {
  const { text: l } = useLanguage();
  const [open, toggle] = useState(false);
  return (
    <>
      <button className="draft-launch gg-launch" onClick={() => toggle(true)}>
        {l("AI 模型", "AI models")}
      </button>
      {open && <Settings close={() => toggle(false)} />}
    </>
  );
}
function Settings({ close }: { close: () => void }) {
  const { text: l } = useLanguage();
  const p = useProvider("");
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const el = dialog.current;
    el?.showModal();
    return () => el?.close();
  }, []);
  return (
    <dialog className="draft-panel gg" ref={dialog} onCancel={close}>
      <header>
        <h2>{l("方案生成设置", "Goal generation settings")}</h2>
        <button onClick={close}>{l("关闭", "Close")}</button>
      </header>
      <ProviderPanel p={p} />
      <button disabled={!p.ready} className="gg-main" onClick={() => void p.save()}>
        {l("设为默认", "Set as default")}
      </button>
      {p.saved && (
        <p role="status">
          {p.saved === "failed"
            ? l("保存失败", "Save failed")
            : l("已保存", "Preference saved")}
        </p>
      )}
    </dialog>
  );
}
