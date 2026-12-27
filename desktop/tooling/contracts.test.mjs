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
  expect(wire.ipc.commands).toEqual(["login"]);
  expect(java.info.version).toBe("v" + wire.version);
  expect(java.servers.map((server) => server.url)).toEqual([wire.java.origin]);
  expect(Object.keys(java.paths)).toEqual(["/api/v1/sessions"]);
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
