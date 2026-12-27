import adapter from "@sveltejs/adapter-static";

/** @type {import('@sveltejs/kit').Config} */
const config = {
  kit: {
    // The host serves 404.html, which renders +error.svelte, for an unknown address.
    adapter: adapter({ fallback: "404.html" }),
  },
};

export default config;
