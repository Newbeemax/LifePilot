// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { LocaleContext } from "../../shared/language";
import { TaskWorkspace, type Task, type TaskApi } from "./TaskWorkspace";

const task: Task = {
  id: "9223372036854775807",
  title: "整理资料",
  state: "pending",
  priority: null,
  suggested: 2,
  dueAt: null,
};
const page = { items: [task], nextCursor: null, hasMore: false };
function setup(list = vi.fn<TaskApi["list"]>().mockResolvedValue(page)) {
  const api = {
    list,
    create: vi.fn<TaskApi["create"]>(),
    update: vi.fn<TaskApi["update"]>(),
    transition: vi.fn<TaskApi["transition"]>(),
  };
  const expired = vi.fn();
  render(
    <LocaleContext.Provider
      value={{ locale: "zh-CN", toggle: vi.fn(), busy: false, failed: false }}
    >
      <TaskWorkspace api={api} zone="Australia/Melbourne" onSessionExpired={expired} />
    </LocaleContext.Provider>,
  );
  return { api, expired };
}
const button = (name: string) => screen.getByRole("button", { name });
const click = (name: string) => fireEvent.click(button(name));
const change = (name: string, value: string) =>
  fireEvent.change(screen.getByLabelText(name), { target: { value } });
afterEach(cleanup);

it("keeps a failed draft, sends a stable request key on retry, and blocks duplicate submissions", async () => {
  const { api } = setup();
  await screen.findByText(task.title);
  api.create
    .mockRejectedValueOnce(new Error("UNAVAILABLE"))
    .mockResolvedValueOnce({ ...task, id: "123", title: "阅读", priority: 3 });
  change("新任务名称", " 阅读 ");
  click("截止时间与优先级");
  change("优先级", "3");
  change("截止时间（本机）", "2027-01-02T10:00");
  click("添加");
  click("添加");
  expect(await screen.findByRole("alert")).toHaveTextContent("重试");
  expect(api.create).toHaveBeenCalledTimes(1);
  expect(screen.getByLabelText("新任务名称")).toHaveValue(" 阅读 ");
  click("添加");
  await screen.findByText("阅读");
  const [first, second] = api.create.mock.calls;
  expect(second).toEqual(first);
  expect(first?.[0]).toEqual({
    title: "阅读",
    priority: 3,
    dueAt: new Date(2027, 0, 2, 10).toISOString(),
    requestKey: expect.stringMatching(/^[a-f0-9-]{36}$/),
  });
  expect(screen.getByLabelText("新任务名称")).toHaveValue("");
});
it("preserves identifier precision, expected state and deadline when editing", async () => {
  const dueAt = "2027-01-02T11:59:59.963Z";
  const { api } = setup(
    vi.fn<TaskApi["list"]>().mockResolvedValue({ ...page, items: [{ ...task, dueAt }] }),
  );
  await screen.findByText(task.title);
  api.update.mockResolvedValueOnce({ ...task, title: "新名称", dueAt });
  click("编辑 整理资料");
  change("编辑任务名称", "新名称");
  click("保存");
  await screen.findByText("新名称");
  expect(api.update).toHaveBeenCalledWith(task.id, {
    title: "新名称",
    priority: null,
    dueAt,
    expectedState: "pending",
  });
});
it("uses explicit confirmation for outcomes and supports reopening", async () => {
  const { api } = setup();
  await screen.findByText(task.title);
  api.transition.mockImplementation(async (_id, state) => ({ ...task, state }));
  click("开始");
  await screen.findByRole("button", { name: "暂停" });
  click("暂停");
  await screen.findByRole("button", { name: "继续" });
  click("记录结果 整理资料");
  click("返回");
  expect(api.transition).toHaveBeenCalledTimes(2);
  click("记录结果 整理资料");
  fireEvent.click(screen.getByLabelText("部分完成"));
  change("结果备注", "还剩一页");
  click("确认");
  await screen.findByText("部分完成", { selector: ".lp-state" });
  expect(api.transition).toHaveBeenLastCalledWith(
    task.id,
    "partial",
    "paused",
    "还剩一页",
  );
  click("记录结果 整理资料");
  expect(screen.queryByLabelText("部分完成")).not.toBeInTheDocument();
  fireEvent.click(screen.getByLabelText("已取消"));
  click("确认");
  await waitFor(() => expect(screen.queryByText(task.title)).not.toBeInTheDocument());
  click("已结束");
  click("重开");
  await screen.findByText("待办");
  expect(api.transition).toHaveBeenLastCalledWith(task.id, "pending", "cancelled");
});
it("can complete a task without starting a timer", async () => {
  const { api } = setup();
  await screen.findByText(task.title);
  api.transition.mockResolvedValueOnce({ ...task, state: "completed" });
  click("记录结果 整理资料");
  click("确认");
  await waitFor(() => expect(screen.queryByText(task.title)).not.toBeInTheDocument());
  click("已结束");
  expect(screen.getByText("已完成")).toBeVisible();
  expect(api.transition).toHaveBeenCalledWith(task.id, "completed", "pending", undefined);
});
it("can page through tasks even if a filter hides every loaded item", async () => {
  const list = vi
    .fn<TaskApi["list"]>()
    .mockResolvedValueOnce({
      ...page,
      items: [{ ...task, state: "completed" }],
      hasMore: true,
      nextCursor: task.id,
    })
    .mockResolvedValueOnce({
      ...page,
      items: [{ ...task, id: "19", title: "补充一页" }],
    });
  setup(list);
  fireEvent.click(await screen.findByRole("button", { name: "加载更多" }));
  await screen.findByText("补充一页");
  expect(list).toHaveBeenLastCalledWith(task.id);
  expect(screen.queryByText(task.title)).not.toBeInTheDocument();
  click("全部");
  expect(screen.getByText(task.title)).toBeVisible();
});
it("handles an expired session without echoing private response details", async () => {
  const { expired } = setup(
    vi.fn<TaskApi["list"]>().mockRejectedValue(new Error("UNAUTHENTICATED")),
  );
  await waitFor(() => expect(expired).toHaveBeenCalledOnce());
  expect(screen.queryByText(/UNAUTHENTICATED/)).not.toBeInTheDocument();
});
