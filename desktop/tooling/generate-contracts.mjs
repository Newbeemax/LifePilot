import { readFile, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import openapiTS, { astToString } from "openapi-typescript";
import { format, resolveConfig } from "prettier";

const source = new URL("../../backend/openapi.json", import.meta.url);
const target = fileURLToPath(new URL("../src/shared/contracts/java.ts", import.meta.url));
const snapshot = JSON.parse(await readFile(source, "utf8"), (key, value) => {
  if (key === "$ref" && !value.startsWith("#/")) {
    throw new Error("The Java snapshot must use local references only.");
  }
  return value;
});
const types = astToString(await openapiTS(snapshot));
const expected = await format(
  "// Generated from backend/openapi.json by npm run contracts:generate.\n" + types,
  { ...(await resolveConfig(target)), filepath: target },
);
if (process.argv.includes("--check")) {
  const current = await readFile(target, "utf8");
  if (current !== expected) {
    throw new Error("Java API types are out of date. Run npm run contracts:generate.");
  }
} else {
  await writeFile(target, expected);
}
