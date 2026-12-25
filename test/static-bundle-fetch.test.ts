import assert from "node:assert/strict";
import test from "node:test";
import { fetchRequired } from "../src/static-bundle/fetch.js";

test("retries a temporary catalog outage", async (t) => {
	let calls = 0;
	t.mock.method(globalThis, "fetch", () => ++calls === 1
		? new Response(null, { status: 503 })
		: new Response("[]"));
	const result = await fetchRequired("https://example.org/catalog", "application/json");
	assert.deepEqual(await result.json(), []);
	assert.equal(calls, 2);
});

test("fails immediately on a missing catalog", async (t) => {
	const request = t.mock.method(globalThis, "fetch", () => new Response(null, { status: 404 }));
	await assert.rejects(fetchRequired("https://example.org/catalog", "application/json"), /HTTP 404/);
	assert.equal(request.mock.callCount(), 1);
});
