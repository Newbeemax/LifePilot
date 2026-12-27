import path from "node:path";

// Relative imports only. Resolve dot segments before comparing feature ownership.
const allowed = {
  "main.tsx": ["app", "styles.css"],
  app: ["app", "features", "platform", "shared"],
  features: ["features", "shared"],
  platform: ["platform", "shared"],
  shared: ["shared"],
};

export const layers = {
  meta: {
    type: "problem",
    schema: [],
    messages: {
      blocked: "Import from {{source}} to {{target}} violates the desktop layer policy.",
      dynamic: "Use a literal module path so the layer check can resolve it.",
    },
  },
  create(context) {
    const root = path.join(context.cwd, "src");
    const filename = context.filename;
    const [from, owner] = path.relative(root, filename).split(path.sep);
    const test = /\.test\.tsx?$/.test(filename);

    function check(node) {
      const target = (node.source ?? node.argument).value;
      if (typeof target !== "string") {
        context.report({ node, messageId: "dynamic" });
        return;
      }

      if (target.startsWith(".")) {
        const resolved = path.resolve(path.dirname(filename), target);
        const [to, feature] = path.relative(root, resolved).split(path.sep);
        const crossFeature =
          from === "features" && to === "features" && owner !== feature;
        if (allowed[from]?.includes(to) && !crossFeature) return;
      } else {
        if (/^react(-dom)?(\/|$)/.test(target)) return;
        if (from === "platform" && target.startsWith("@tauri-apps/api/")) return;
        if (test && (target === "vitest" || target.startsWith("@testing-library/")))
          return;
      }

      context.report({ node, messageId: "blocked", data: { source: from, target } });
    }

    return {
      ImportDeclaration: check,
      ImportExpression: check,
      TSImportType: check,
      ExportAllDeclaration: check,
      "ExportNamedDeclaration[source]": check,
    };
  },
};
