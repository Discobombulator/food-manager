const assert = require("node:assert/strict");
const {randomBytes} = require("node:crypto");
const {performance} = require("node:perf_hooks");
const [origin, clientsArg = "20", iterationsArg = "10"] = process.argv.slice(2);
const clients = Number(clientsArg);
const iterations = Number(iterationsArg);
if (!origin || !Number.isSafeInteger(clients) || clients < 1 || !Number.isSafeInteger(iterations) || iterations < 1) {
    throw Error("Usage: node measure-discovery.cjs ORIGIN [CLIENTS] [ITERATIONS]");
}
const endpoint = new URL("/api/v1/discovery/feed", origin);
const packedReactions = Array.from({length: 512}, (_, index) => (1073741312 + index) * 4 + 3);
const guestExpiresAt = Math.floor(Date.now() / 1000) + 3600;

async function measure() {
    const samples = [];
    const statuses = {};
    let invalidCacheHeaders = 0;
    let bytes = 0;
    const start = performance.now();
    await Promise.all(Array.from({length: clients}, async () => {
        const seed = randomBytes(16).toString("hex");
        for (let index = 0; index < iterations; index++) {
            const before = performance.now();
            try {
                const response = await fetch(endpoint, {
                    method: "POST",
                    headers: {"Content-Type": "application/json"},
                    body: JSON.stringify({seed, guestExpiresAt, packedReactions, limit: 20}),
                    signal: AbortSignal.timeout(15000)
                });
                const responseBody = await response.text();
                statuses[response.status] = (statuses[response.status] ?? 0) + 1;
                if (response.status !== 200) continue;
                samples.push(performance.now() - before);
                bytes += Buffer.byteLength(responseBody);
                assert.equal(JSON.parse(responseBody).items.length, 20);
                if (!response.headers.get("Cache-Control")?.includes("no-store")) invalidCacheHeaders++;
            } catch (error) {
                console.error(error.message);
                statuses.error = (statuses.error ?? 0) + 1;
            }
        }
    }));
    samples.sort((a, b) => a - b);
    const p95 = samples.length ? Math.round(samples[Math.ceil(samples.length * 0.95) - 1]) : null;
    console.log(JSON.stringify({
        clients, iterations, statuses, p95Ms: p95, durationMs: Math.round(performance.now() - start),
        invalidCacheHeaders, averageResponseBytes: samples.length ? Math.round(bytes / samples.length) : null
    }));
    if (statuses[200] !== clients * iterations || statuses.error || invalidCacheHeaders || p95 > 500) process.exitCode = 1;
}

measure().catch(error => {
    console.error(error.message);
    process.exitCode = 1;
});
