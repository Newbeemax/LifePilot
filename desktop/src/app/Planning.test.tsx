// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { afterEach, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { App } from "./App";
import { tasks } from "../platform/tasks";
import { plans } from "../platform/plans";
import * as bridge from "../platform/login";
import * as ipc from "../platform/ipc";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});
const click = (name: string) => fireEvent.click(screen.getByRole("button", { name }));
function setup() {
  const store = vi.spyOn(ipc, "request").mockResolvedValue({ value: "zh-CN" });
  vi.spyOn(bridge, "login").mockResolvedValue({
    username: "demo",
    zone: "Australia/Melbourne",
  });
  vi.spyOn(tasks, "list").mockResolvedValue({
    items: [
      {
        id: "7",
        title: "阅读",
        state: "pending",
        priority: null,
        suggested: 2,
        dueAt: null,
      },
    ],
    nextCursor: null,
    hasMore: false,
  });
  vi.spyOn(plans, "load").mockImplementation(async (day) => ({
    day,
    items: [],
    revision: 0,
  }));
  const confirm = vi
    .spyOn(plans, "confirm")
    .mockImplementation(async (days) => days.map((day) => ({ ...day, revision: 1 })));
  render(<App version="1" />);
  return { store, confirm };
}
async function enter() {
  fireEvent.change(await screen.findByLabelText("用户名"), { target: { value: "demo" } });
  fireEvent.change(screen.getByLabelText("密码"), { target: { value: "fixture" } });
  click("登录");
  await screen.findByText("阅读");
  click("每日计划");
  await screen.findByRole("button", { name: "加入计划" });
}
it("switches language before login, persists the choice and translates validation", async () => {
  const { store } = setup();
  await screen.findByLabelText("用户名");
  click("English");
  await screen.findByText("Welcome back");
  expect(store).toHaveBeenCalledWith("language", { value: "en-AU" });
  click("Sign in");
  expect(await screen.findByText("Enter your username and password.")).toBeVisible();
  click("中文");
  expect(await screen.findByText("请填写用户名和密码。")).toBeVisible();
});
it("preserves a preview across languages and tabs, then discards without writing", async () => {
  const { confirm } = setup();
  await enter();
  click("加入计划");
  click("任务");
  click("每日计划");
  click("English");
  expect(await screen.findByText("Unsaved draft")).toBeVisible();
  expect(screen.getByRole("heading", { name: "阅读" })).toBeVisible();
  click("Discard");
  expect(confirm).not.toHaveBeenCalled();
  expect(screen.getByText("Nothing planned yet")).toBeVisible();
});
it("confirms one atomic move, with no write during preview", async () => {
  const { confirm } = setup();
  await enter();
  click("加入计划");
  click("改期 阅读");
  await screen.findByText(/移至其他日期，不指定时间/);
  fireEvent.change(screen.getByLabelText("改期日期"), {
    target: { value: "2030-11-16" },
  });
  await waitFor(() =>
    expect(screen.getByRole("button", { name: "确认计划" })).toBeEnabled(),
  );
  expect(confirm).not.toHaveBeenCalled();
  click("确认计划");
  await screen.findByText("计划已保存");
  expect(confirm).toHaveBeenCalledOnce();
  expect(confirm.mock.calls[0]?.[0][1]?.day).toBe("2030-11-16");
  expect(confirm.mock.calls[0]?.[0].map((day) => day.items.length)).toEqual([0, 1]);
});
it("keeps the user's draft when a newer plan exists", async () => {
  const { confirm } = setup();
  confirm.mockRejectedValueOnce(new Error("CONFLICT"));
  await enter();
  click("加入计划");
  click("确认计划");
  await waitFor(() =>
    expect(screen.getByRole("alert")).toHaveTextContent("计划或任务已更新"),
  );
  expect(screen.getByRole("heading", { name: "阅读" })).toBeVisible();
  expect(screen.getByRole("button", { name: "确认计划" })).toBeDisabled();
});
