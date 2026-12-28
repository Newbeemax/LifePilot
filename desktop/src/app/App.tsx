import { useLanguage } from "../shared/language";
import { useCallback, useState, type FormEvent } from "react";
import { Workspace } from "./Workspace";
import { LanguageProvider } from "./LanguageProvider";
import { LanguageSwitch } from "../shared/ui/LanguageSwitch";

import { login } from "../platform/login";
import { BrandMark } from "../shared/ui/BrandMark";
import { Landscape } from "../shared/ui/Landscape";

const messages: Record<string, string> = {
  UNAUTHENTICATED: "用户名或密码不正确，请重新输入。",
  INVALID_INPUT: "请填写用户名和密码。",
  FORBIDDEN: "当前账号无法打开这个工作空间。",
  DESKTOP_REQUIRED: "请在 LifePilot 桌面应用中登录。",
  DEVICE_UNAVAILABLE: "本机凭据不可用，请重新启动后端和桌面应用。",
};
type AppProps = Readonly<{ version: string }>;
export function App(props: AppProps) {
  return (
    <LanguageProvider>
      <SignIn {...props} />
    </LanguageProvider>
  );
}
function SignIn({ version }: AppProps) {
  const { t } = useLanguage();
  const [user, setUser] = useState<Awaited<ReturnType<typeof login>>>();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const [visible, setVisible] = useState(false);
  const expire = useCallback(() => {
    setUser(undefined);
    setVisible(false);
    setError("登录已失效，请重新登录。");
  }, []);
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const form = event.currentTarget;
    const fields = new FormData(form);
    const username = String(fields.get("username") ?? "").trim();
    const password = String(fields.get("password") ?? "");
    if (!username || !password.trim()) {
      setError("请填写用户名和密码。");
      return;
    }
    setPending(true);
    setError("");
    try {
      const account = await login({ username, password });
      form.reset();
      setUser(account);
    } catch (reason) {
      const code = reason instanceof Error ? reason.message : "";
      setError(
        Object.hasOwn(messages, code)
          ? (messages[code] ?? "登录失败，请重试。")
          : "暂时无法连接本地服务，请启动后端后重试。",
      );
    } finally {
      setPending(false);
    }
  }
  if (user) {
    return (
      <Workspace username={user.username} zone={user.zone} onSessionExpired={expire} />
    );
  }
  return (
    <main className="login-shell">
      <aside className="scenery" aria-label="LifePilot">
        <div className="brand">
          <BrandMark />
          <h1>LifePilot</h1>
        </div>
        <Landscape />
        <span className="version">DESKTOP · {version}</span>
      </aside>
      <section className="entry">
        <form noValidate onSubmit={submit} className="panel" aria-busy={pending}>
          <div className="sign-heading">
            <h2>{t("欢迎回来")}</h2>
            <LanguageSwitch />
          </div>
          <p>{t("登录你的本地工作空间")}</p>
          <label htmlFor="name">{t("用户名")}</label>
          <input
            id="name"
            name="username"
            autoComplete="username"
            placeholder={t("输入用户名")}
            maxLength={64}
            required
            readOnly={pending}
          />
          <label htmlFor="password">{t("密码")}</label>
          <div className="relative">
            <input
              id="password"
              name="password"
              type={visible ? "text" : "password"}
              autoComplete="current-password"
              placeholder={t("输入密码")}
              maxLength={128}
              required
              readOnly={pending}
            />
            <button
              className="eye"
              type="button"
              aria-label={visible ? t("隐藏密码") : t("显示密码")}
              onClick={() => setVisible(!visible)}
            >
              <svg
                width="20"
                height="20"
                fill="none"
                viewBox="0 0 24 24"
                stroke="currentColor"
                strokeWidth="1.65"
                strokeLinecap="round"
                aria-hidden="true"
              >
                <path d="M2 12Q6 5 12 5t10 7q-4 7-10 7T2 12Z" />
                <circle cx="12" cy="12" r="3" />
                {visible && <path d="M3 3l18 18" />}
              </svg>
            </button>
          </div>
          {error && (
            <div className="error" role="alert">
              {t(error)}
            </div>
          )}
          <button className="submit" type="submit" disabled={pending}>
            {pending ? t("正在登录…") : t("登录")}
            {!pending && (
              <svg
                width="20"
                height="20"
                viewBox="0 0 24 24"
                stroke="currentColor"
                fill="none"
                strokeWidth="2"
                strokeLinecap="round"
                strokeLinejoin="round"
                aria-hidden="true"
              >
                <path d="M4 12h16m-6-6 6 6-6 6" />
              </svg>
            )}
          </button>
        </form>
      </section>
    </main>
  );
}
