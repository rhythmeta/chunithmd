import assert from "node:assert/strict";
import { test } from "node:test";
import { loadDan, validateDan } from "../src/static-bundle/dan-catalog.js";

test("the checked-in dan catalog is valid without importing Markdown", async () => {
	await loadDan();
});

test("an invalid course fails the static build before publication", () => {
	const chart = { title: "Test", difficulty: "MASTER", level: "12" };
	const course = { name: "Course", life: 50, damage: "miss", tracks: [chart, chart, { poolId: "random" }] };
	const versions = [{ name: "Mate", classes: [{ name: "CLASS Ⅰ", courses: [course] }] }];
	assert.throws(() => validateDan({ versions, pools: {} }), /Missing pool random/);
	const pools = { random: { label: "Lv 12", rule: { levels: ["12"] } } };
	validateDan({ versions, pools });
	assert.throws(() => validateDan({ versions, pools: { random: { label: "Lv 12", charts: [chart] } } }), /snapshot/);
	assert.throws(() => validateDan({ versions, pools: { random: { label: "Lv 12", rule: { levels: [] } } } }), /nonempty/);
	course.tracks.pop();
	assert.throws(() => validateDan({ versions, pools }), /Mate/);
});
