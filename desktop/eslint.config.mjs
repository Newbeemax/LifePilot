import js from "@eslint/js";
import { defineConfig, globalIgnores } from "eslint/config";
import hooks from "eslint-plugin-react-hooks";
import refresh from "eslint-plugin-react-refresh";
import globals from "globals";
import tseslint from "typescript-eslint";
import { layers } from "./tooling/layers.mjs";

export default defineConfig(
  globalIgnores(["dist/**", "src-tauri/**", "coverage/**", "node_modules/**"]),
  js.configs.recommended,
  {
    files: ["src/**/*.{js,jsx,mjs,cjs,mts,cts}"],
    rules: {
      "no-restricted-syntax": [
        "error",
        { selector: "Program", message: "Desktop source must use .ts or .tsx." },
      ],
    },
  },
  {
    files: ["**/*.mjs"],
    languageOptions: { globals: globals.node },
  },
  {
    files: ["**/*.{ts,tsx}"],
    extends: [tseslint.configs.recommended],
    rules: {
      "@typescript-eslint/consistent-type-imports": "error",
      "@typescript-eslint/no-non-null-assertion": "error",
    },
  },
  {
    files: ["src/**/*.{ts,tsx}"],
    extends: [hooks.configs.flat.recommended, refresh.configs.vite],
    languageOptions: { globals: globals.browser },
    plugins: { desktop: { rules: { layers } } },
    rules: {
      "desktop/layers": "error",
      "no-console": "error",
      "no-restricted-globals": [
        "error",
        {
          globals: [
            "fetch",
            "XMLHttpRequest",
            "WebSocket",
            "EventSource",
            "localStorage",
            "sessionStorage",
            "indexedDB",
            "__TAURI__",
            "__TAURI_INTERNALS__",
          ],
          checkGlobalObject: true,
        },
      ],
    },
  },
);
