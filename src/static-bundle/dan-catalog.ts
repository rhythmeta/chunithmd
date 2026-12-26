import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import type { JsonObject, StaticBundlePayload } from "./types.js";

function object(value: unknown, context: string): asserts value is JsonObject {
	assert(value && typeof value === "object" && !Array.isArray(value), `Expected object at ${context}`);
}

function text(value: unknown, context: string): asserts value is string {
	assert(typeof value === "string" && value.trim(), `Expected text at ${context}`);
}

function list(value: unknown, context: string): asserts value is unknown[] {
	assert(Array.isArray(value) && value.length, `Expected nonempty list at ${context}`);
}

function positive(value: unknown, context: string) {
	assert(typeof value === "number" && Number.isInteger(value) && value > 0 && value <= 2147483647, `Invalid ${context}`);
}

function chart(value: unknown, context: string) {
	object(value, context);
	text(value.title, context);
	if (value.displayTitle !== undefined) text(value.displayTitle, context);
	text(value.difficulty, context);
	text(value.level, context);
	assert(value.poolId === undefined, `Nested pool in ${context}`);
	if (value.constant !== undefined) assert(typeof value.constant === "number", `Invalid constant in ${context}`);
}

export function validateDan(data: unknown): asserts data is JsonObject {
	object(data, "dan");
	object(data.pools, "dan.pools");
	for (const [id, pool] of Object.entries(data.pools)) {
		object(pool, id);
		text(pool.label, id);
		if (pool.status !== undefined) assert(pool.status === "estimated" || pool.status === "provisional", id);
		assert(pool.charts === undefined, `Use a rule instead of a chart snapshot in ${id}`);
		object(pool.rule, id);
		assert(("levels" in pool.rule) !== ("songIds" in pool.rule), `Expected levels or songIds in ${id}`);
		for (const [key, value] of Object.entries(pool.rule)) {
			if (key === "levelOverrides" || key === "constants") {
				object(value, id);
				for (const [title, entry] of Object.entries(value)) {
					assert(Array.isArray(pool.rule.songIds) && pool.rule.songIds.includes(title), id);
					if (key === "constants") assert(typeof entry === "number", id);
					else text(entry, id);
				}
			} else if (["levels", "songIds"].includes(key)) {
				list(value, id);
				for (const item of value) text(item, id);
			} else {
				assert(key === "difficulty", `Unknown filter ${key} in ${id}`);
				text(value, id);
			}
		}
	}
	list(data.versions, "dan.versions");
	const versions = new Set<string>();
	for (const version of data.versions) {
		object(version, "version");
		text(version.name, "version.name");
		assert(!versions.has(version.name), `Duplicate version ${version.name}`);
		versions.add(version.name);
		list(version.classes, version.name);
		const names = new Set<string>();
		for (const group of version.classes) {
			object(group, version.name);
			text(group.name, "class.name");
			assert(!names.has(group.name), `Duplicate class ${group.name} in ${version.name}`);
			names.add(group.name);
			list(group.courses, group.name);
			for (const course of group.courses) {
				object(course, group.name);
				text(course.name, "course.name");
				const context: string = `${version.name} / ${group.name} / ${course.name}`;
				positive(course.life, context);
				text(course.damage, context);
				if (course.note !== undefined) text(course.note, context);
				if (course.loss !== undefined) positive(course.loss, context);
				if (course.recovery != null) {
					object(course.recovery, context);
					text(course.recovery.trigger, context);
					positive(course.recovery.amount, context);
				}
				list(course.tracks, context);
				assert.equal(course.tracks.length, 3, context);
				for (const track of course.tracks) {
					object(track, context);
					if (track.poolId === undefined) chart(track, context);
					else {
						text(track.poolId, context);
						assert.deepEqual(Object.keys(track), ["poolId"], context);
						assert(Object.hasOwn(data.pools, track.poolId), `Missing pool ${track.poolId} in ${context}`);
					}
				}
			}
		}
	}
}

export async function loadDan() {
	const data: unknown = JSON.parse(await readFile(new URL("./dan.json", import.meta.url), "utf8"));
	validateDan(data);
	return data;
}

// Keep past eligibility on the chart, independent of any particular course or pool.
// An empty level ends an interval. Retired charts must not become playable catalog entries.
export async function attachDanHistory(catalog: StaticBundlePayload["catalog"]) {
	const history: unknown = JSON.parse(await readFile(new URL("./dan-history.json", import.meta.url), "utf8"));
	object(history, "dan-history");
	list(history.versions, "dan-history.versions");
	const versions = history.versions.map(value => {
		text(value, "dan-history.version");
		return value;
	});
	assert.equal(new Set(versions).size, versions.length);
	object(history.changes, "dan-history.changes");
	const songs = new Map(catalog.songs.map(song => [song.songId, song]));
	catalog.danVersions = versions;
	catalog.danArchive = [];
	for (const [title, sheets] of Object.entries(history.changes)) {
		object(sheets, title);
		const song = songs.get(title);
		for (const [difficulty, changes] of Object.entries(sheets)) {
			object(changes, title);
			const danLevels: Record<string, string> = {};
			for (const [version, level] of Object.entries(changes)) {
				assert(versions.includes(version), version);
				assert(typeof level === "string" && /^(?:\d+\+?)?$/u.test(level), title);
				danLevels[version] = level;
			}
			const sheet = song?.sheets.find(s => s.type === "std" && s.difficulty.toUpperCase() === difficulty);
			if (sheet && song?.title === title) sheet.danLevels = danLevels;
			else catalog.danArchive.push({ title, difficulty, danLevels });
		}
	}
}
