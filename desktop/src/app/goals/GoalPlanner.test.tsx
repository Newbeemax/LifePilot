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
function setup(catalogFailure = false, weekly = false) {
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
    source: weekly ? "gpt_week" : "template",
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
    if (row.action === "gptStatus")
      return {
        status: "connection",
        connected: true,
        tokens: 0,
        issue: "",
        models: [{ slug: "gpt-6.1-terra", label: "Terra" }],
      };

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
    if (row.action === "choose" && weekly) {
      if (row.token === "1234")
        return { ...response, status: "gptError", source: "week", token: "retry" };
      return {
        ...response,
        status: "route",
        stages: ["Backend", "Verify"],
        steps: Array.from({ length: 7 }, (_, i) => ({
          title: "Exercise " + (i + 1),
          evidence: "Unit tests",
          minutes: 45,
        })),
      };
    }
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
    if (row.action === "review") {
      const draft = row.draft as { steps: { title: string }[]; hours: { day: string }[] };
      return {
        ...response,
        status: "reviewed",
        token: "new",
        steps: draft.steps,
        slots: weekly
          ? draft.hours.map((h, index) => ({
              day: h.day,
              start: "19:00",
              end: "19:45",
              index,
            }))
          : [],
      };
    }
    if (row.action === "schedule") return { ...response, status: "saved" };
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
    hours: expect.arrayContaining([
      expect.objectContaining({ start: "19:00", end: "22:00" }),
    ]),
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

it("leaves unavailable providers inert and sends the selected model only for generation", async () => {
  const { calls } = setup();
  const select = screen.getByLabelText("Goal generation");
  fireEvent.change(select, { target: { value: "Gemini" } });
  expect(screen.getByRole("button", { name: "Get suggestions" })).toBeDisabled();
  expect(calls.some((c) => c.action === "start")).toBe(false);
  fireEvent.change(select, { target: { value: "gpt" } });
  await screen.findByText(/Plan connected/);
  await press("Get suggestions");
  await waitFor(() =>
    expect(calls.find((c) => c.action === "start")?.model).toBe("gpt-6.1-terra"),
  );
  expect(calls.filter((c) => c.action === "start")).toHaveLength(1);
});

it("retains weekly choices on a failed expansion and previews seven editable days", async () => {
  const { calls, saved } = setup(false, true);
  fireEvent.change(screen.getByLabelText("Goal generation"), {
    target: { value: "gpt" },
  });
  await screen.findByText(/Plan connected/);
  await press("Get suggestions");
  await press("Expand with ChatGPT");
  expect(await screen.findByRole("alert")).toHaveTextContent("requested days");
  await press("Expand with ChatGPT");
  expect(await screen.findByRole("checkbox", { name: "Day 7" })).toBeChecked();
  expect(calls.filter((c) => c.action === "choose").at(-1)?.token).toBe("retry");
  await press("Preview");
  expect(await screen.findByText(/Daily schedule.*315/)).toHaveTextContent("315 min");
  expect(screen.getByText("Exercise 7")).toBeVisible();
  expect(screen.getAllByText(/19:00.*19:45/)).toHaveLength(7);
  expect(saved).not.toHaveBeenCalled();
  await press("Confirm and schedule (7)");
  await waitFor(() => expect(saved).toHaveBeenCalledOnce());
  expect(calls.find((c) => c.action === "schedule")).toEqual({
    action: "schedule",
    token: "new",
    id: expect.any(String),
  });
  expect(calls.some((c) => c.action === "save")).toBe(false);
});
