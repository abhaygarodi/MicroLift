import nextJest from "next/jest.js";

const createJestConfig = nextJest({ dir: "./" });

/** @type {import('jest').Config} */
const config = {
  testEnvironment: "jsdom",
  setupFilesAfterEnv: ["<rootDir>/jest.setup.ts"],
  moduleNameMapper: {
    "^@/(.*)$": "<rootDir>/src/$1",
    // server-only refuses to load outside a React server build; in tests it is harmless.
    "^server-only$": "<rootDir>/src/test/empty-module.ts",
  },
  testPathIgnorePatterns: ["/node_modules/", "/.next/", "/e2e/"],
  coverageProvider: "v8",
  collectCoverageFrom: ["src/**/*.{ts,tsx}", "!src/lib/api/generated/**", "!src/**/*.d.ts", "!src/test/**"],
  // coverage/lcov.info is what SonarQube reads (ci/scripts/sonar-web.sh).
  coverageReporters: ["lcov", "text-summary"],
};

export default createJestConfig(config);
