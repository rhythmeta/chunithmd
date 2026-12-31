import { fetchRequired } from "./fetch.js";
import { chartConstant, matchKey, standardPrefixes, validateOtogeSongs, type OtogeRow } from "./otoge.js";
import type { PrimarySheet, StaticBundlePayload } from "./types.js";

// Last JP music-ex.json commit before each release (midnight JST). Pin the
// outgoing version here on rollover: upstream "final" files can change later.
const snapshots = new Map([
	["LUMINOUS", "090d1b655642fe2b7fc0de77e1addd8da5adbbac"],
	["LUMINOUS PLUS", "4d0b18b24f518b91605c8691b81195d6d8e1e928"],
	["VERSE", "332fa4eb3d4037fbc40634cb1b0d834cd2baf1ac"],
	["X-VERSE", "f21b26273152709da16a1d2de069d0a16edad497"],
	["X-VERSE-X", "083027af84f345963c9cd22322a438c3ac88c0ba"],
	["Mate", "257be6bc631b09e2d89cd51a1445af95ccd756d8"],
]);

function uniqueSongs<T extends { title: string; artist: string }>(songs: T[]) {
	const index = new Map<string, T | null>();
	for (const song of songs) {
		const key = matchKey(song);
		index.set(key, index.has(key) ? null : song);
	}
	return index;
}

async function loadSnapshot(revision: string) {
	const url = `https://raw.githubusercontent.com/zvuc/otoge-db/${revision}/chunithm/data/music-ex.json`;
	const response = await fetchRequired(url, "application/json", 12_000);
	return validateOtogeSongs(await response.json());
}

export async function attachConstantHistory(catalog: StaticBundlePayload["catalog"], jp: OtogeRow[]) {
	const songs = uniqueSongs(catalog.songs.filter(song => song.sheets.some(sheet => sheet.type === "std")));
	const versions = catalog.versions.map(row => row.version).filter((v): v is string => typeof v === "string");
	const current = versions.at(-1);
	const sources = [...snapshots.keys()].filter(version => versions.includes(version));
	if (current && !snapshots.has(current)) sources.push(current);

	const history = new Map<PrimarySheet, Record<string, number>>();
	const results = await Promise.allSettled(sources.map(async version => {
		const revision = snapshots.get(version);
		const rows = revision ? await loadSnapshot(revision) : jp;
		const matches = uniqueSongs(rows.filter(row => !row.we_kanji && !row.we_star));
		const values = new Map<PrimarySheet, number>();
		for (const [key, song] of songs) {
			const row = matches.get(key);
			if (!song || !row) continue;
			for (const sheet of song.sheets) {
				const prefix = standardPrefixes[sheet.difficulty];
				if (sheet.type !== "std" || !prefix) continue;
				const notes = Number(row[prefix + "_notes"]);
				if (notes > 0 && sheet.noteCounts?.total && notes !== sheet.noteCounts.total) continue;
				const value = chartConstant(row[prefix + "_i"], row[prefix] ?? "");
				if (value !== null) values.set(sheet, value);
			}
		}
		if (!values.size) throw new Error("No matching constants");
		return values;
	}));

	const counts: Record<string, number> = {};
	for (const [index, result] of results.entries()) {
		const version = sources[index]!;
		if (result.status === "rejected") {
			console.warn(`[static-bundle] Skipping constant history for ${version}:`, result.reason);
			counts[version] = 0;
			continue;
		}
		counts[version] = result.value.size;
		for (const [sheet, value] of result.value) {
			const entries = history.get(sheet) ?? {};
			entries[version] = value;
			history.set(sheet, entries);
		}
	}
	let changed = 0;
	for (const [sheet, entries] of history) {
		if (Object.keys(entries).length < 2) continue;
		sheet.multiverInternalLevelValue = entries;
		if (new Set(Object.values(entries)).size > 1) changed++;
	}
	console.log(`[static-bundle] Constant history: ${changed} changed charts`, counts);
	return { counts, changed };
}
