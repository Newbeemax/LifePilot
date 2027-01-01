import { readFileSync } from "node:fs";
import Ajv2020 from "ajv/dist/2020.js";
import addFormats from "ajv-formats";
import { expect, it } from "vitest";

function json(path) {
  return JSON.parse(readFileSync(new URL("../../" + path, import.meta.url), "utf8"));
}

const wire = json("contracts/v1/transport.json");
const samples = json("contracts/v1/examples.json");
const java = json("backend/openapi.json");
const ajv = new Ajv2020({ strict: true });
addFormats(ajv);
const ipc = ajv.compile(json("contracts/v1/ipc.schema.json"));
const problem = ajv.compile(java.components.schemas.ProblemDetail);

it("keeps desktop permissions and the Java HTTP surface explicit", () => {
  expect(wire.version).toBe(1);
  expect(wire.ipc.commands).toEqual([
    "login",
    "list_tasks",
    "create_task",
    "update_task",
    "transition_task",
    "load_plan",
    "confirm_plan",
    "language",
    "transfer",
    "reminder",
    "activity",
    "focus",
    "draft",
    "plan_preview",
    "goal_preview",
    "show_companion",
  ]);
  expect(java.info.version).toBe("v" + wire.version);
  expect(java.servers.map((server) => server.url)).toEqual([wire.java.origin]);
  expect(Object.keys(java.paths).sort()).toEqual([
    "/api/v1/plans",
    "/api/v1/plans/{day}",
    "/api/v1/reminders",
    "/api/v1/sessions",
    "/api/v1/tasks",
    "/api/v1/tasks/{id}",
    "/api/v1/tasks/{id}/state",
  ]);
  expect(Object.keys(java.paths["/api/v1/tasks"]).sort()).toEqual(["get", "post"]);
  expect(Object.keys(java.paths["/api/v1/tasks/{id}"])).toEqual(["put"]);
  expect(Object.keys(java.paths["/api/v1/tasks/{id}/state"])).toEqual(["patch"]);
  expect(Object.keys(java.paths["/api/v1/plans"])).toEqual(["put"]);
  expect(Object.keys(java.paths["/api/v1/plans/{day}"])).toEqual(["get"]);
  expect(Object.keys(java.paths["/api/v1/sessions"])).toEqual(["post"]);
  expect(Object.keys(java.components.schemas.LoginRequest.properties).sort()).toEqual([
    "password",
    "username",
  ]);
  expect(Object.keys(java.components.schemas.LoginResponse.properties).sort()).toEqual([
    "username",
    "zone",
  ]);
  expect(java.security).toEqual([{ desktop: [] }]);
  expect(java.components.securitySchemes.desktop).toEqual({
    type: "http",
    scheme: wire.java.auth.toLowerCase(),
  });
});

it("keeps create retries, explicit nulls and page cursors consistent with the task bridge", () => {
  const { TaskResponse, TaskPageResponse } = java.components.schemas;
  const post = java.paths["/api/v1/tasks"].post;
  for (const code of [200, 201]) {
    const payload = Object.values(post.responses[code].content);
    expect(payload[0].schema.$ref).toBe("#/components/schemas/TaskResponse");
  }
  expect([...TaskResponse.required].sort()).toEqual([
    "dueAt",
    "id",
    "parentId",
    "priority",
    "state",
    "suggested",
    "title",
  ]);
  expect([...TaskPageResponse.required].sort()).toEqual([
    "hasMore",
    "items",
    "nextCursor",
  ]);
  expect(TaskResponse.properties.parentId.type).toEqual(["string", "null"]);
  expect(TaskResponse.properties.id.type).toBe("string");
  expect(TaskResponse.properties.priority.type).toContain("null");
  expect(TaskResponse.properties.dueAt.type).toContain("null");
  expect(TaskPageResponse.properties.nextCursor.type).toContain("null");
});

it("checks the Java error against OpenAPI before projecting its safe fields", () => {
  const payload = samples.javaProblem;
  expect(problem(payload)).toBe(true);
  expect(problem({ ...payload, traceId: "invalid" })).toBe(false);
  expect(problem({ ...payload, violations: [{ field: "sample" }] })).toBe(false);
  expect(wire.java.errors[payload.status]).toBe(payload.code);
  expect(payload.instance).toBe("urn:uuid:" + payload.traceId);
  expect(samples.failure.error).toEqual({ code: payload.code, traceId: payload.traceId });
});

it("pairs request and response identifiers independently of the server trace", () => {
  for (const item of [samples.request, samples.success, samples.failure]) {
    expect(ipc(item)).toBe(true);
    expect(item.requestId).toBe(samples.request.requestId);
    expect(item.version).toBe(wire.version);
  }
  expect(samples.request.requestId).not.toBe(samples.javaProblem.traceId);
});

it.each([
  { ...samples.request, version: 2 },
  { ...samples.request, requestId: "invalid" },
  { ...samples.request, url: wire.java.origin },
  { ...samples.success, error: samples.failure.error },
  { ...samples.failure, error: samples.javaProblem },
  { ...samples.failure, error: { code: "PRIVATE", detail: "synthetic" } },
])("rejects malformed or overexposed envelopes %#", (message) => {
  expect(ipc(message)).toBe(false);
});

it("preserves large identifiers and UTC millisecond timestamps", () => {
  const { id, instant, date } = samples.scalars;
  expect(typeof id).toBe("string");
  expect(BigInt(id)).toBe(2n ** 63n - 1n);
  expect(new Date(instant).toISOString()).toBe(instant);
  expect(date).toMatch(/^\d{4}-\d{2}-\d{2}$/);
});

it("leaves time for each outer caller to process an AI failure", () => {
  const t = wire.proposed.timeoutsMs;
  expect(Object.values(t).every((ms) => Number.isSafeInteger(ms) && ms > 0)).toBe(true);
  expect(t.model).toBeLessThan(t.javaToAiResponse);
  expect(t.javaToAiConnect + t.javaToAiResponse).toBeLessThan(t.hostToJava);
  expect(t.hostToJava).toBeLessThan(t.ipc);
  expect(wire.proposed.automaticRetries).toBe(0);
});
