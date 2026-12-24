import { expect, test } from "vitest";
import { packageRoot } from "../../scripts/third-party-licenses";

test("a bundled file is traced to its package on Linux and on Windows", () => {
  expect(packageRoot("/app/node_modules/react/cjs/react.js")).toBe("/app/node_modules/react");
  expect(packageRoot("D:/My Files/app/node_modules/@tanstack/react-query/build/index.js")).toBe("D:/My Files/app/node_modules/@tanstack/react-query");
  expect(packageRoot("D:\\app\\node_modules\\react\\index.js")).toBe("D:/app/node_modules/react");
  expect(packageRoot("/app/src/main.tsx")).toBeUndefined();
});
