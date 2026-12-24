// Writes third-party-licenses.txt into the build: the name, version and licence text of every npm package whose code
// ends up in the browser bundle, as their licences ask when the code is redistributed.
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import type { Plugin } from "vite";

// Vite writes module ids with forward slashes on every system, Windows included.
export function packageRoot(id: string): string | undefined {
  const file = id.replaceAll("\\", "/");
  const marker = "/node_modules/";
  const index = file.lastIndexOf(marker);
  if (index < 0) return undefined;
  const rest = file.slice(index + marker.length).split("/");
  const depth = rest[0]?.startsWith("@") ? 2 : 1;
  return file.slice(0, index + marker.length) + rest.slice(0, depth).join("/");
}

export function thirdPartyLicenses(): Plugin {
  return {
    name: "third-party-licenses",
    apply: "build",
    generateBundle(_options, bundle) {
      const roots = new Set<string>();
      for (const output of Object.values(bundle)) {
        if (output.type !== "chunk") continue;
        for (const id of Object.keys(output.modules)) {
          const root = packageRoot(id.replace(/^\0/, "").split("?")[0] ?? id);
          if (root && existsSync(join(root, "package.json"))) roots.add(root);
        }
      }
      if (roots.size === 0) this.error("Found no packages in the bundle, so the licence file would be empty");
      const sections = [...roots]
        .map((root) => {
          const pkg = JSON.parse(readFileSync(join(root, "package.json"), "utf8")) as {
            name: string;
            version: string;
            license?: string;
          };
          const file = readdirSync(root).find((name) => /^licen[cs]e/i.test(name));
          if (!file) this.error(`${pkg.name} has no licence file to include`);
          const text = readFileSync(join(root, file), "utf8").trim();
          return `${pkg.name} ${pkg.version} (${pkg.license ?? "see text"})\n\n${text}`;
        })
        .sort();
      this.emitFile({
        type: "asset",
        fileName: "third-party-licenses.txt",
        source:
          "Ward Admissions includes the following open-source packages in its browser code.\n\n" +
          sections.join(`\n\n${"-".repeat(72)}\n\n`) +
          "\n",
      });
    },
  };
}
