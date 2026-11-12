import { defineConfig } from "vite";
export default defineConfig({
  base: "/",
  build: { outDir: "../src/main/resources/static", emptyOutDir: false },
  server: {
    proxy: {
      "/api": "http://localhost:8080",
      "/images": "http://localhost:8080",
    },
  },
});
