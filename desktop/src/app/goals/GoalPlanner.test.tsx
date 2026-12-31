// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { it, expect, vi, afterEach } from "vitest";
import * as ipc from "../../platform/ipc";
import { GoalPlanner } from "./GoalPlanner";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});
function setup(catalogFailure = false) {
  for (const method of ["showModal", "close"])
    Object.defineProperty(HTMLDialogElement.prototype, method, {
      configurable: true,
      value: function (this: HTMLDialogElement) {
        this.toggleAttribute("open", method === "showModal");
      },
    });
  const calls: Record<string, unknown>[] = [];
  const saved = vi.fn();
  const response = {
    token: "1234",
    intent: "goal",
    source: "template",
    stages: [],
    choices: [],
    catalog: [],
    cursor: "",
    steps: [],
    slots: [],
    confirmed: [],
    gap: 0,
  };
  vi.spyOn(ipc, "request").mockImplementation(async (command, data) => {
    expect(command).toBe("goal_preview");
    const row = data as Record<string, unknown>;
    calls.push(row);
    if (row.action === "catalog" && catalogFailure) throw new Error("PRIVATE");
    if (row.action === "start")
      return {
        ...response,
        status: "choices",
        choices: [
          {
            name: "Backend",
            why: "Practice",
            trial: "Return an order",
            evidence: "Check status",
            minutes: 10,
            next: "Verify",
          },
        ],
      };
    if (row.action === "choose")
      return {
        ...response,
        status: "route",
        stages: ["API", "Test"],
        steps: [
          { title: "Try", evidence: "Check", minutes: 10 },
          { title: "Test", evidence: "Pass", minutes: 5 },
        ],
      };
    if (row.action === "review") return { ...response, status: "reviewed", token: "new" };
    if (row.action === "save") return { ...response, status: "saved" };
    return { ...response, status: row.action };
  });
  render(
    <GoalPlanner
      zone="UTC"
      seed="Java"
      close={vi.fn()}
      saved={saved}
      expired={vi.fn()}
      handoff={vi.fn()}
    />,
  );
  return { calls, saved };
}
async function press(name: string) {
  fireEvent.click(await screen.findByRole("button", { name }));
}
it("sends only selected steps, then only the confirmation token", async () => {
  const { calls, saved } = setup();
  await press("Get suggestions");
  await press("Choose this path");
  fireEvent.click(await screen.findByRole("checkbox", { name: "Action 2" }));
  await press("Preview");
  await screen.findByText("Review before saving");
  expect(calls.find((c) => c.action === "review")?.draft).toEqual({
    mode: "actions",
    title: "Java",
    stage: "API",
    hours: [],
    steps: [{ title: "Try", evidence: "Check", minutes: 10 }],
  });
  expect(saved).not.toHaveBeenCalled();
  await press("Confirm & save");
  await waitFor(() => expect(saved).toHaveBeenCalledOnce());
  expect(calls.find((c) => c.action === "save")).toEqual({
    id: expect.any(String),
    action: "save",
    token: "new",
  });
});
it("can review a manual goal without AI and leave without saving", async () => {
  const { calls } = setup();
  await press("Enter manually");
  await press("Preview");
  await screen.findByText("Review before saving");
  cleanup();
  expect(calls.some((c) => c.action === "save" || c.action === "start")).toBe(false);
  expect(calls.at(-1)?.action).toBe("cancel");
});

it("surfaces catalogue failures without disclosing the original exception", async () => {
  setup(true);
  const alert = await screen.findByRole("alert");
  expect(alert).toHaveTextContent("Not confirmed");
  expect(alert).not.toHaveTextContent("PRIVATE");
  await press("Enter manually");
  expect(await screen.findByText("Shape your actions")).toBeInTheDocument();
});
