// Generates TypeScript types for the API from the OpenAPI specs committed in docs/api.
// Run after a spec changes: npm run api:types. The generated files are committed, so a
// change to the API shows up as a type error in the web app instead of a broken page.
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import openapiTS, { astToString } from "openapi-typescript";

const here = dirname(fileURLToPath(import.meta.url));
const specs = join(here, "..", "..", "docs", "api");
const out = join(here, "..", "src", "lib", "api", "generated");

const services = ["auth", "campaign", "donation", "media"];

mkdirSync(out, { recursive: true });
for (const service of services) {
  const spec = JSON.parse(readFileSync(join(specs, `${service}-service.json`), "utf8"));
  const ast = await openapiTS(spec, { alphabetize: true });
  const banner = `// Generated from docs/api/${service}-service.json by scripts/api-types.mjs. Do not edit.\n\n`;
  writeFileSync(join(out, `${service}.ts`), banner + astToString(ast));
  console.log(`wrote src/lib/api/generated/${service}.ts`);
}
