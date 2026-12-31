import { describe, expect, it } from "vitest";
import { isTestEnvironmentConfig } from "./environment";

describe("test environment detection", () => {
  it("recognizes an explicitly configured local test build", () => {
    expect(
      isTestEnvironmentConfig("http://localhost:8080", "localhost", "qa"),
    ).toBe(true);
  });

  it("does not treat dev as QA when using a local API", () => {
    expect(
      isTestEnvironmentConfig("http://localhost:8080", "localhost", "dev"),
    ).toBe(false);
  });

  it("recognizes the test API URL on a local app host", () => {
    expect(
      isTestEnvironmentConfig(
        "https://api.test.bingo.bakaroo.com",
        "localhost",
      ),
    ).toBe(true);
  });

  it("recognizes the deployed test admin host", () => {
    expect(
      isTestEnvironmentConfig(
        "https://admin.test.bingo.bakaroo.com",
        "admin.test.bingo.bakaroo.com",
      ),
    ).toBe(true);
  });

  it("does not label the production admin host as test", () => {
    expect(
      isTestEnvironmentConfig(
        "https://api.bingo.bakaroo.com",
        "admin.bingo.bakaroo.com",
        "prod",
      ),
    ).toBe(false);
  });
});
