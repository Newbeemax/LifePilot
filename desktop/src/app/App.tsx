import { useState, type FormEvent } from "react";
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
export function App({ version }: AppProps) {
  const [user, setUser] = useState<Awaited<ReturnType<typeof login>>>();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const [visible, setVisible] = useState(false);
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
        {user ? (
          <div role="status" className="panel">
            <svg aria-hidden="true" viewBox="0 0 48 48" width="48" className="mb-5">
              <circle cx="24" cy="24" r="24" fill="#daf5eb" />
              <path
                d="m14 24 7 7 14-15"
                fill="none"
                stroke="#096d68"
                strokeWidth="3"
                strokeLinecap="round"
              />
            </svg>
            <h2>你好，{user.username}</h2>
            <p>已登录本地工作空间</p>
            <div className="zone">时区 · {user.zone}</div>
          </div>
        ) : (
          <form onSubmit={submit} className="panel" aria-busy={pending}>
            <h2>欢迎回来</h2>
            <p>登录你的本地工作空间</p>
            <label htmlFor="name">用户名</label>
            <input
              id="name"
              name="username"
              autoComplete="username"
              placeholder="输入用户名"
              maxLength={64}
              required
              readOnly={pending}
            />
            <label htmlFor="password">密码</label>
            <div className="relative">
              <input
                id="password"
                name="password"
                type={visible ? "text" : "password"}
                autoComplete="current-password"
                placeholder="输入密码"
                maxLength={128}
                required
                readOnly={pending}
              />
              <button
                className="eye"
                type="button"
                aria-label={visible ? "隐藏密码" : "显示密码"}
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
                {error}
              </div>
            )}
            <button className="submit" type="submit" disabled={pending}>
              {pending ? "正在登录…" : "登录"}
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
        )}
      </section>
    </main>
  );
}
