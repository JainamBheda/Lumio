/**
 * Writes a release of the extension to extension/dist, pointed at a deployed Pentalamp:
 *
 *   node build.mjs --api https://api.example.com --app https://example.com
 *
 * Upload the contents of dist, zipped, to the Chrome Web Store. For development, load extension/src as it is.
 */
import { cp, readFile, rm, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { parseArgs } from "node:util";

export function origin(value, name) {
  let url;
  try { url = new URL(value); } catch { throw new Error(`--${name} needs an address such as https://example.com`); }
  if (url.protocol !== "https:" || url.username || url.pathname !== "/" || url.search || url.hash) {
    throw new Error(`--${name} must be an https address with nothing after the host name`);
  }
  return url.origin;
}

/** The two files that name an address; everything else is copied as it is. */
export function release(manifest, api, app) {
  return {
    manifest: `${JSON.stringify({ ...JSON.parse(manifest), host_permissions: [`${api}/*`] }, null, 2)}\n`,
    config: `export const API_ORIGIN = ${JSON.stringify(api)};\nexport const APP_ORIGIN = ${JSON.stringify(app)};\n`,
  };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const { values } = parseArgs({ options: { api: { type: "string" }, app: { type: "string" } } });
  try {
    const api = origin(values.api, "api");
    const app = origin(values.app, "app");
    const from = new URL("./src/", import.meta.url);
    const to = new URL("./dist/", import.meta.url);
    const files = release(await readFile(new URL("manifest.json", from), "utf8"), api, app);
    await rm(to, { recursive: true, force: true });
    await cp(from, to, { recursive: true });
    await writeFile(new URL("manifest.json", to), files.manifest);
    await writeFile(new URL("config.js", to), files.config);
    console.log(`Wrote ${fileURLToPath(to)} for ${api}`);
  } catch (problem) {
    console.error(problem.message);
    process.exitCode = 1;
  }
}
