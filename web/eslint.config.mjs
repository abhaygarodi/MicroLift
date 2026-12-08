import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";
import prettier from "eslint-config-prettier/flat";

const eslintConfig = defineConfig([
  ...nextVitals,
  ...nextTs,
  // Formatting is Prettier's job (npm run format); turn off the rules that would disagree with it.
  prettier,
  {
    rules: {
      "no-restricted-syntax": [
        "error",
        {
          // A form pressed before the page hydrates is sent by the browser itself. Without
          // method="post" that is a GET, which puts passwords and emails in the address bar,
          // the history and every access log on the way.
          selector: "JSXOpeningElement[name.name='form']:not(:has(JSXAttribute[name.name='method']))",
          message: 'Give every <form> method="post", so a submit before hydration never puts its fields in the URL.',
        },
      ],
    },
  },
  globalIgnores([".next/**", "out/**", "build/**", "coverage/**", "next-env.d.ts", "src/lib/api/generated/**"]),
]);

export default eslintConfig;
