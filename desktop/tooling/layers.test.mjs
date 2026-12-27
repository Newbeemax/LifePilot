import { ESLint } from "eslint";
import { expect, it } from "vitest";
import pkg from "../package.json";
import host from "../src-tauri/tauri.conf.json";

const lint = new ESLint();

async function violations(filePath, code) {
  const [result] = await lint.lintText(code, { filePath });
  return result.messages.map((message) => message.ruleId);
}

it("uses the host version in the desktop build", () => {
  expect(pkg.version).toBe(host.version);
});

it("requires TypeScript for runtime source", async () => {
  expect(await violations("src/app/untyped.js", "export const x = 1;")).toContain(
    "no-restricted-syntax",
  );
});

it.each([
  ["src/app/App.tsx", 'import "../shared/ui/BrandMark";'],
  ["src/app/App.tsx", 'import "../features/example";'],
  ["src/features/a/view.tsx", 'import "./model";'],
  ["src/platform/bridge.ts", 'import "@tauri-apps/api/core";'],
])("permits %s to use %s", async (file, code) => {
  expect(await violations(file, code)).toEqual([]);
});

it.each([
  ["src/shared/x.ts", 'export * from "../app/App";'],
  ["src/features/a/view.tsx", 'import "./nested/../../b/view";'],
  ["src/features/a/view.tsx", 'import("../../platform/bridge");'],
  ["src/shared/x.ts", 'export { value } from "../../secrets";'],
  ["src/app/App.tsx", 'import "@tauri-apps/api/core";'],
  ["src/app/App.tsx", 'import "node:fs";'],
  ["src/shared/x.ts", 'export type State = import("../app/App").State;'],
  ["src/features/a/view.tsx", 'import "../b";'],
  ["src/platform/bridge.ts", 'import "../features/a";'],
  ["src/app/App.tsx", "import(path);"],
])("rejects %s using %s", async (file, code) => {
  expect(await violations(file, code)).toContain("desktop/layers");
});

it.each(["fetch('/health');", "window.localStorage.clear();", "new WebSocket(url);"])(
  "rejects direct WebView access via %s",
  async (code) => {
    expect(await violations("src/app/App.tsx", code)).toContain("no-restricted-globals");
  },
);
