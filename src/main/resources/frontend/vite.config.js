import {defineConfig} from "vite";

export default defineConfig({
    base: "/",
    build: {outDir: "../static", emptyOutDir: false},
    server: {
        proxy: {
            "/api": "http://localhost:8080",
            "/images": "http://localhost:8080",
        },
    },
});
