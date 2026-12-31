import { spawnSync } from "node:child_process";
import { describe, expect, it } from "vitest";

const configLoader = `
import { loadConfigFromFile } from "vite";
const loaded = await loadConfigFromFile(
  { command: "build", mode: "production" },
  "vite.config.ts",
);
if (!loaded) process.exitCode = 1;
`;

const loadConfig = (environment: string, apiTarget: string) =>
  spawnSync(process.execPath, ["--input-type=module", "-e", configLoader], {
    cwd: process.cwd(),
    env: {
      ...process.env,
      VITE_DEPLOY_ENVIRONMENT: environment,
      VITE_API_BASE_URL: apiTarget,
    },
    encoding: "utf8",
  });

describe("Vite environment profile validation", () => {
  it("uses a strict local DEV port and proxies WebSocket connections", () => {
    const result = spawnSync(process.execPath, ["--input-type=module", "-e", `
      import { loadConfigFromFile } from "vite";
      const { config } = await loadConfigFromFile(
        { command: "serve", mode: "development" }, "vite.config.ts",
      );
      const server = config.server;
      if (server.host !== "127.0.0.1" || server.port !== 5173 ||
          server.strictPort !== true || server.proxy["/ws"].ws !== true ||
          server.proxy["/ws"].target !== "http://localhost:8080") process.exit(1);
    `], {
      cwd: process.cwd(),
      env: { ...process.env, VITE_DEPLOY_ENVIRONMENT: "dev", VITE_API_BASE_URL: "http://localhost:8080" },
      encoding: "utf8",
    });
    expect(result.status, result.stderr).toBe(0);
  });

  it("keeps the QA development server on its dedicated port", () => {
    const result = spawnSync(process.execPath, ["--input-type=module", "-e", `
      import { loadConfigFromFile } from "vite";
      const { config } = await loadConfigFromFile(
        { command: "serve", mode: "development" }, "vite.config.ts",
      );
      if (config.server.port !== 5174 || config.server.strictPort !== true) process.exit(1);
    `], {
      cwd: process.cwd(),
      env: { ...process.env, VITE_DEPLOY_ENVIRONMENT: "qa", VITE_API_BASE_URL: "http://127.0.0.1:8080" },
      encoding: "utf8",
    });
    expect(result.status, result.stderr).toBe(0);
  });

  it.each([
    ["dev", "http://127.0.0.1:8080"],
    ["qa", "http://127.0.0.1:8080"],
    ["prod", "https://api.bingo.bakaroo.com"],
  ])("accepts the %s profile with its intended API target", (environment, apiTarget) => {
    expect(loadConfig(environment, apiTarget).status).toBe(0);
  });

  it.each([
    ["staging", "http://127.0.0.1:8080", "VITE_DEPLOY_ENVIRONMENT must be dev, qa, or prod"],
    ["qa", "", "VITE_API_BASE_URL must be explicit outside dev"],
    ["prod", "http://127.0.0.1:8080", "Production Admin builds must use the production API"],
    ["dev", "https://api.bingo.bakaroo.com", "The production API requires VITE_DEPLOY_ENVIRONMENT=prod"],
    ["dev", "https://api.test.bingo.bakaroo.com", "The QA API requires VITE_DEPLOY_ENVIRONMENT=qa"],
  ])("rejects the %s profile/API mapping", (environment, apiTarget, message) => {
    const result = loadConfig(environment, apiTarget);

    expect(result.status).not.toBe(0);
    expect(result.stderr).toContain(message);
  });
});
