import { createContext, useContext } from "react";
export type Locale = "zh-CN" | "en-AU";
export const DEFAULT_LOCALE: Locale = "en-AU";
export const LocaleContext = createContext<{
  locale: Locale;
  toggle: () => void;
  busy: boolean;
  failed: boolean;
}>({ locale: DEFAULT_LOCALE, toggle: () => {}, busy: false, failed: false });

// Only static interface copy is translated. Task titles and notes always stay as entered.
const english: Record<string, string> = {
  "用户名或密码不正确，请重新输入。": "Incorrect username or password. Please try again.",
  "请填写用户名和密码。": "Enter your username and password.",
  "当前账号无法打开这个工作空间。": "This account cannot open this workspace.",
  "请在 LifePilot 桌面应用中登录。": "Sign in using the LifePilot desktop app.",
  "本机凭据不可用，请重新启动后端和桌面应用。":
    "Device credentials unavailable. Restart the service and app.",
  "登录已失效，请重新登录。": "Your session has expired. Please sign in again.",
  "登录失败，请重试。": "Sign-in failed. Try again.",
  "暂时无法连接本地服务，请启动后端后重试。": "Start the local service and try again.",
  欢迎回来: "Welcome back",
  登录你的本地工作空间: "Sign in to your local workspace",
  用户名: "Username",
  输入用户名: "Enter username",
  密码: "Password",
  输入密码: "Enter password",
  隐藏密码: "Hide password",
  显示密码: "Show password",
  "正在登录…": "Signing in…",
  登录: "Sign in",
  记录结果: "Record outcome",
  结果备注: "Outcome note",
  "备注（选填）": "Note (optional)",
  返回: "Back",
  确认: "Confirm",
  "请先写下任务名称。": "Enter a task name.",
  "请检查本机日期和时间。": "Check the local date and time.",
  编辑任务名称: "Edit task name",
  新任务名称: "New task name",
  "想做点什么？写下一个小任务…": "What would you like to do?",
  截止时间与优先级: "Deadline and priority",
  取消: "Cancel",
  保存: "Save",
  添加: "Add",
  "截止时间（本机）": "Due (device time)",
  优先级: "Priority",
  自动建议: "Automatic",
  高: "High",
  中: "Medium",
  低: "Low",
  待办: "To do",
  进行中: "In progress",
  已暂停: "Paused",
  部分完成: "Partly done",
  已完成: "Completed",
  已取消: "Cancelled",
  未结束: "Open",
  已结束: "Closed",
  全部: "All",
  编辑: "Edit",
  重开: "Reopen",
  暂停: "Pause",
  开始: "Start",
  继续: "Resume",
  "任务已有变化，请刷新后核对。": "The task changed. Refresh and check it.",
  "未找到这项任务，请刷新列表。": "Task not found. Refresh the list.",
  "请检查标题、截止时间和备注。": "Check the title, deadline and note.",
  "暂时无法连接本地服务，请稍后重试。": "Local service unavailable. Try again shortly.",
  任务工作空间: "Task workspace",
  我的任务: "My tasks",
  筛选任务: "Filter tasks",
  刷新任务: "Refresh tasks",
  刷新: "Refresh",
  "正在读取任务…": "Loading tasks…",
  这里暂时没有符合条件的任务: "No matching tasks",
  从一件小事开始: "Start with one small task",
  "在上方写下任务，按 Enter 添加": "Type a task above and press Enter",
  目标建议: "Goal planner",
  加载更多: "Load more",
  每日计划: "Daily plan",
  任务: "Tasks",
  语言设置未保存: "Language preference not saved",
};
export function useLanguage() {
  const context = useContext(LocaleContext);
  const en = context.locale === "en-AU";
  return {
    ...context,
    en,
    t: (key: string) => (en ? (english[key] ?? key) : key),
    text: (zh: string, eng: string) => (en ? eng : zh),
  };
}
