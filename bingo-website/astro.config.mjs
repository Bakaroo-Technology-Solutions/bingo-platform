import { defineConfig } from "astro/config";

const environment = process.env.PUBLIC_DEPLOY_ENVIRONMENT || "dev";
const siteUrl = process.env.PUBLIC_SITE_URL?.trim() || (environment === "dev"
  ? "http://localhost:5174" : "http://127.0.0.1:4321");
if (!["dev", "qa", "prod"].includes(environment)) {
  throw new Error("PUBLIC_DEPLOY_ENVIRONMENT must be dev, qa, or prod");
}
const site = new URL(siteUrl);
if (site.hostname.replace(/\.$/, "") === "bingo.bakaroo.com" && environment !== "prod") {
  throw new Error("The production site URL requires PUBLIC_DEPLOY_ENVIRONMENT=prod");
}
if (environment === "prod" && (site.origin !== "https://bingo.bakaroo.com"
    || site.username || site.password || site.pathname !== "/" || site.search || site.hash)) {
  throw new Error("Production requires the explicit HTTPS production site origin");
}
if (environment !== "prod" && process.env.PUBLIC_SITE_INDEXABLE === "true") {
  throw new Error("Only production sites may enable public indexing");
}

export default defineConfig({
  site: siteUrl,
  output: "static",
  server: { host: "127.0.0.1", port: environment === "qa" ? 4321 : 5174 },
  vite: { server: { strictPort: true } },
});
