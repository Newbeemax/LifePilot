import { useEffect, useState, useRef } from "react";
import { request } from "../../platform/ipc";
import { useLanguage } from "../../shared/language";

type Model = { slug: string; label: string };
type Connection = {
  status: string;
  connected: boolean;
  models: Model[];
  tokens: number;
  issue: string;
};
export const levels = ["Auto", "Fast", "Standard", "Deep", "Expert"] as const;
export const labels = ["自动", "快速", "标准", "深度", "专家"];
const families = ["", "luna", "terra", "sol", "astra"];
export function resolveModel(
  models: Model[],
  level: string,
  text: string,
): Model | undefined {
  // Auto never enters Expert. Unknown models are offered only by their exact name.
  if (level === "Auto") {
    const family =
      text.length > 240 || /长期|半年|三个月|quarter|months|roadmap/i.test(text)
        ? "Deep"
        : text.length < 25
          ? "Fast"
          : "Standard";
    return [family, "Standard", "Fast", "Deep"]
      .map((k) => resolveModel(models, k, text))
      .find(Boolean);
  }
  const index = levels.findIndex((k) => k === level);
  return models.find((m) =>
    index > 0 ? m.slug.split("-").includes(families[index] ?? "") : m.slug === level,
  );
}
export function useProvider(text: string) {
  const [provider, pick] = useState("local");
  const [level, choose] = useState("Standard");
  const [saved, mark] = useState("");
  const [account, set] = useState<Connection>({
    status: "connection",
    connected: false,
    models: [],
    tokens: 0,
    issue: "",
  });
  const seq = useRef(0);
  const [busy, wait] = useState(false);
  const [tested, test] = useState(false);
  const expired = useRef(false);
  async function manage(action: string) {
    const id = ++seq.current;
    wait(true);
    test(false);
    const call = (name: string) =>
      request("goal_preview", {
        action: name,
        id: crypto.randomUUID(),
      }) as Promise<Connection>;
    try {
      let data = await call(action);
      let refresh = action === "gptStatus";
      const until = Date.now() + 240000;
      while (id === seq.current) {
        if (data.status === "connecting") {
          if (Date.now() > until) throw new Error();
          await new Promise((done) => setTimeout(done, 800));
          if (id !== seq.current) return;
          data = await call("gptStatus");
        } else if (refresh && data.connected && !data.models.length && !data.issue) {
          refresh = false;
          data = await call("gptRefresh");
        } else {
          if (data.status !== "connection") throw new Error();
          set(data);
          test(action === "gptRefresh" && !data.issue);
          if (action === "gptDisconnect" && !data.connected) mark("local");
          break;
        }
      }
    } catch (e) {
      if (id === seq.current) {
        expired.current =
          e instanceof Error && ["UNAUTHENTICATED", "FORBIDDEN"].includes(e.message);
        set((old) => ({ ...old, models: [], issue: "offline" }));
      }
    } finally {
      if (id === seq.current) wait(false);
    }
  }
  useEffect(() => {
    let active = true;
    const first = seq.current;
    void request("goal_preview", { id: crypto.randomUUID(), action: "gptPreference" })
      .then((value) => {
        if (!active || seq.current !== first) return;
        const v = (value as { value?: string }).value;
        if (v && v !== "local") {
          choose(v);
          pick("gpt");
        }
      })
      .catch(() => undefined);
    return () => {
      active = false;
    };
  }, []);
  useEffect(() => {
    const stop = () => {
      seq.current += 1;
    };
    const timer = setTimeout(() => {
      if (provider === "gpt") void manage("gptStatus");
    }, 0);
    return () => {
      clearTimeout(timer);
      stop();
    };
  }, [provider]);
  async function save() {
    const value = provider === "local" ? "local" : level;
    try {
      const answer = await request("goal_preview", {
        id: crypto.randomUUID(),
        action: "gptPreference",
        model: value,
      });
      mark((answer as { value: string }).value === value ? value : "failed");
    } catch {
      mark("failed");
    }
  }
  const model = resolveModel(account.models, level, text);
  return {
    provider,
    level,
    account,
    model,
    busy,
    tested,
    manage,
    expired,
    save,
    saved,
    select: (v: string) => {
      seq.current += 1;
      pick(v);
      mark("");
      wait(false);
    },
    change: (v: string) => {
      choose(v);
      mark("");
    },
    ready:
      provider === "local" ||
      (provider === "gpt" && account.connected && !busy && !!model && !account.issue),
  };
}
export function useCloudError() {
  const { text: l } = useLanguage();
  return (code: string) =>
    ({
      limit: l(
        "额度或请求频率已达上限，请在 ChatGPT 查看用量。",
        "Usage or rate limit reached. Check ChatGPT usage.",
      ),
      reauth: l("请重新授权 ChatGPT。", "Reconnect ChatGPT."),
      denied: l(
        "授权已取消或未授予会员用量权限。",
        "Cancelled or plan access was not granted.",
      ),
      week: l(
        "返回的行动数与目标天数不符，已保留原方向。请重试或手动编辑。",
        "The number of actions differs from the requested days. Your choices are still here.",
      ),
      steps: l(
        "行动或核验内容不完整、重复或超出长度，请重试或手动编辑。",
        "Actions or checks are incomplete, duplicated or too long. Retry or edit manually.",
      ),
      choices: l(
        "推荐方向格式不完整，请重试或改用手动填写。",
        "Incomplete suggestions. Retry or enter manually.",
      ),
      invalid: l(
        "结果未通过校验，请重试或改用手动输入。",
        "Validation failed. Try again or enter manually.",
      ),
      models: l(
        "模型不可用，请刷新模型列表。",
        "Model unavailable. Refresh the model list.",
      ),
      revoke: l(
        "本机已断开，请在 ChatGPT 设置中撤销授权。",
        "Disconnected locally. Revoke access in ChatGPT settings.",
      ),
      rejected: l(
        "请求被拒绝，请检查会员授权或改选模型。",
        "Request rejected. Check plan access or select another model.",
      ),
    })[code] ??
    l(
      "连接未完成，请检查网络后重试。",
      "Connection failed. Check your network and retry.",
    );
}
