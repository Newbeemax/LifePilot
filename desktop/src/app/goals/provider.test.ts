import { expect, it } from "vitest";
import { resolveModel } from "./provider";
it("never assigns Expert automatically, even when no other model is available", () => {
  const expert = { slug: "gpt-6.3-astra", label: "Astra" };
  expect(resolveModel([expert], "Auto", "plan")).toBeUndefined();
  expect(resolveModel([expert], "Expert", "plan")).toBe(expert);
  expect(resolveModel([expert], "Standard", "plan")).toBeUndefined();
  const fast = { slug: "gpt-6-luna", label: "Luna" };
  const deep = { slug: "gpt-6.2-sol", label: "Sol" };
  expect(resolveModel([expert, deep, fast], "Auto", "Learn Java")).toBe(fast);
  expect(resolveModel([expert, deep, fast], "Auto", "学习三个月")).toBe(deep);
});
