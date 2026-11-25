const {defineConfig} = require("@playwright/test");
module.exports = defineConfig({
    testDir: "./e2e",
    testMatch: "**/*.spec.cjs",
    workers: 1,
    timeout: 90000,
    reporter: [
        ["list"],
        [
            "html",
            {
                open: "never",
                outputFolder:
                    process.env.PLAYWRIGHT_REPORT_DIR ||
                    (process.env.REFERENCE_CATALOG === "1"
                        ? "playwright-report-reference"
                        : "playwright-report"),
            },
        ],
    ],
    use: {
        baseURL: process.env.UI_BASE_URL || "http://localhost:18080",
        channel: process.env.CI ? undefined : "msedge",
        trace: "retain-on-failure",
    },
    projects: [
        {name: "desktop", use: {viewport: {width: 1440, height: 1000}}},
        {
            name: "mobile",
            use: {
                viewport: {width: 375, height: 812},
                isMobile: true,
                hasTouch: true,
            },
        },
    ],
});
