import adapter from "@sveltejs/adapter-static";
import site from "./site.json" with { type: "json" };

const pagesBase = new URL(site.url).pathname.replace(/\/+$/, "");

/** @type {import('@sveltejs/kit').Config} */
const config = {
  kit: {
    adapter: adapter(),
    paths: { base: process.env.PLEZY_PAGES === "true" ? pagesBase : "" },
  },
};

export default config;
