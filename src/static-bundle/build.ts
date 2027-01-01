import { attachConstantHistory } from "./constant-history.js";
import { attachDanHistory, loadDan, validateDan } from "./dan-catalog.js";
import { fetchRequired } from "./fetch.js";
import { execFile } from "node:child_process";
import { createHash } from "node:crypto";
import { mkdir, readFile, rm, stat, writeFile } from "node:fs/promises";
import path from "node:path";
import { promisify } from "node:util";
import { canonicalJson } from "./canonical-json.js";
import { mergeSources, validateLxnsAliasList, validateLxnsSongList, validatePrimaryData } from "./merge.js";
import { enrichFromOtoge, validateOtogeSongs } from "./otoge.js";
import type { BuildManifest, JsonValue, StaticBundlePayload } from "./types.js";

export const DEFAULT_PRIMARY_URL = "https://dp4p6x0xfi5o9.cloudfront.net/chunithm/data.json";
export const DEFAULT_LXNS_CATALOG_URL = "https://maimai.lxns.net/api/v0/chunithm/song/list?notes=true";
export const DEFAULT_LXNS_ALIAS_URL = "https://maimai.lxns.net/api/v0/chunithm/alias/list";
export const DEFAULT_IMAGE_BASE_URL = "https://dp4p6x0xfi5o9.cloudfront.net/chunithm/img/cover/";
export const DEFAULT_STATIC_BASE_URL = "https://chunithmd-assets.rhythmeta.org";

const sha256 = (bytes: Uint8Array) => createHash("sha256").update(bytes).digest("hex");

export const STATIC_BUNDLE_HEADERS = `/*
  Access-Control-Allow-Origin: *
/manifest.json
  Cache-Control: public, max-age=60, must-revalidate
/community-index.json
  Cache-Control: public, max-age=300
/bundles/*
  Cache-Control: public, max-age=31536000, immutable
/jackets/*
  Cache-Control: public, max-age=31536000, immutable
`;

export const fetchJson = async (url: string, timeoutMs = 60_000): Promise<{ value: unknown; bytes: Uint8Array; hash: string }> => {
	const response = await fetchRequired(url, "application/json", timeoutMs);
	const bytes = new Uint8Array(await response.arrayBuffer());
	if (bytes.byteLength === 0) throw new Error(`${url} returned an empty response`);
	let value: unknown;
	try {
		value = JSON.parse(new TextDecoder().decode(bytes));
	} catch {
		throw new Error(`${url} returned invalid JSON`);
	}
	return { value, bytes, hash: sha256(bytes) };
};

async function fetchOtogeSongs(pinnedRevision?: string) {
	const revision = pinnedRevision ?? (await promisify(execFile)("git", [
		"ls-remote", "--exit-code", "https://github.com/zvuc/otoge-db.git", "refs/heads/main",
	], { timeout: 60_000 })).stdout.split("\t")[0];
	if (!revision || !/^[a-f0-9]{40}$/u.test(revision)) throw new Error("Expected a full OTOGE DB commit SHA.");
	const base = `https://raw.githubusercontent.com/zvuc/otoge-db/${revision}/chunithm/data`;
	const load = async (file: string) => {
		const url = `${base}/${file}`;
		const { value, hash } = await fetchJson(url);
		return { songs: validateOtogeSongs(value), source: { url, revision, contentSha256: hash } };
	};
	const [jp, intl, deleted] = await Promise.all([load("music-ex.json"), load("music-ex-intl.json"), load("music-ex-deleted.json")]);
	return { jp, intl, deleted };
}

const downloadImage = async (url: string, timeoutMs = 60_000): Promise<Uint8Array> => {
	const response = await fetchRequired(url, "image/*", timeoutMs);
	const contentType = response.headers.get("content-type")?.toLocaleLowerCase() ?? "";
	if (!contentType.startsWith("image/")) throw new Error(`${url} returned non-image content type ${contentType || "unknown"}`);
	const bytes = new Uint8Array(await response.arrayBuffer());
	if (bytes.byteLength === 0) throw new Error(`${url} returned an empty image`);
	return bytes;
};

const readCachedImage = async (cachePath: string): Promise<Uint8Array | null> => {
	try {
		const metadata = await stat(cachePath);
		if (!metadata.isFile() || metadata.size <= 0) return null;
		return new Uint8Array(await readFile(cachePath));
	} catch {
		return null;
	}
};

/**
 * Sums the on-disk size of every jacket that the published tree stores. Returns `null` as soon as
 * one file is missing, so callers omit `sizes` rather than publish a total that understates what a
 * first-run client has to download.
 */
export const measureJacketBytes = async (outputDirectory: string, imageNames: string[]): Promise<number | null> => {
	let total = 0;
	for (const imageName of imageNames) {
		try {
			const metadata = await stat(path.join(outputDirectory, "jackets", imageName));
			if (!metadata.isFile() || metadata.size <= 0) return null;
			total += metadata.size;
		} catch {
			return null;
		}
	}
	return total;
};

/** Human-readable size for build logs only; not part of the wire format. */
const formatByteSize = (bytes: number): string => {
	const units = ["B", "KB", "MB", "GB"];
	let value = bytes;
	let unitIndex = 0;
	while (value >= 1024 && unitIndex < units.length - 1) {
		value /= 1024;
		unitIndex += 1;
	}
	return `${unitIndex === 0 ? value : value.toFixed(1)}${units[unitIndex]}`;
};

export type BuildOptions = {
	outputDirectory: string;
	artifactDirectory: string;
	primaryUrl?: string;
	lxnsCatalogUrl?: string;
	lxnsAliasUrl?: string;
	otogeRevision?: string;
	imageBaseUrl?: string;
	staticBaseUrl?: string;
	createdAt?: string;
	downloadImages?: boolean;
	imageCacheDirectory?: string;
};

export const buildStaticBundle = async (options: BuildOptions) => {
	const primaryUrl = options.primaryUrl ?? DEFAULT_PRIMARY_URL;
	const lxnsCatalogUrl = options.lxnsCatalogUrl ?? DEFAULT_LXNS_CATALOG_URL;
	const lxnsAliasUrl = options.lxnsAliasUrl ?? DEFAULT_LXNS_ALIAS_URL;
	const imageBaseUrl = (options.imageBaseUrl ?? DEFAULT_IMAGE_BASE_URL).replace(/\/+$/u, "/");
	const staticBaseUrl = (options.staticBaseUrl ?? DEFAULT_STATIC_BASE_URL).replace(/\/+$/u, "");
	const [dan, primary, lxnsCatalog, lxnsAliases, otoge] = await Promise.all([
		loadDan(),
		fetchJson(primaryUrl),
		fetchJson(lxnsCatalogUrl),
		fetchJson(lxnsAliasUrl),
		fetchOtogeSongs(options.otogeRevision),
	]);
	const primaryValue = validatePrimaryData(primary.value);
	const lxnsCatalogValue = validateLxnsSongList(lxnsCatalog.value);
	const lxnsAliasesValue = validateLxnsAliasList(lxnsAliases.value);
	const enriched = enrichFromOtoge(primaryValue, otoge.jp.songs, otoge.intl.songs, otoge.deleted.songs);
	const { payload: songsPayload, report: mapping } = mergeSources(enriched.primary, lxnsCatalogValue, lxnsAliasesValue);
	const payload: StaticBundlePayload = { ...songsPayload, dan };
	const collectibles: unknown = JSON.parse(await readFile(new URL("../../data/collectibles.json", import.meta.url), "utf8"));
	if (!Array.isArray(collectibles) || !collectibles.length) throw new Error("Missing CHUNITHM collectibles");
	payload.catalog.collectibles = collectibles;
	await attachDanHistory(payload.catalog);
	const constantHistory = await attachConstantHistory(payload.catalog, otoge.jp.songs).catch(error => {
		console.warn("[static-bundle] Skipping optional constant history:", error);
		return null;
	});
	const report = { ...mapping, otoge: enriched.report, constantHistory };
	if (report.ambiguousSongCount > 0) throw new Error("Bundle contains ambiguous song matches.");

	const bundleBytes = new TextEncoder().encode(canonicalJson(payload as unknown as JsonValue));
	const bundleHash = sha256(bundleBytes);
	const bundleVersion = `bundle-${bundleHash.slice(0, 16)}`;
	const bundlePath = `/bundles/${bundleHash}.json`;
	const createdAt = options.createdAt ?? new Date().toISOString();
	const imageNames = Array.from(new Set(primaryValue.songs.map((song) => song.imageName))).filter(Boolean);
	const manifestBase: Omit<BuildManifest, "sizes"> = {
		schemaVersion: 1,
		product: "chunithmd",
		version: bundleVersion,
		sha256: bundleHash,
		bundle: bundlePath,
		createdAt,
		sources: {
			primary: { url: primaryUrl, contentSha256: primary.hash, ...(primaryValue.updateTime ? { updateTime: primaryValue.updateTime } : {}) },
			lxnsCatalog: { url: lxnsCatalogUrl, contentSha256: lxnsCatalog.hash },
			lxnsAliases: { url: lxnsAliasUrl, contentSha256: lxnsAliases.hash },
			otogeJp: otoge.jp.source,
			otogeIntl: otoge.intl.source,
			otogeDeleted: otoge.deleted.source,
		},
		mapping: {
			primarySongCount: report.primarySongCount,
			lxnsSongCount: report.lxnsSongCount,
			matchedSongCount: report.matchedSongCount,
			unmatchedSongCount: report.unmatchedSongCount,
			ambiguousSongCount: report.ambiguousSongCount,
			unmatchedAliases: report.unmatchedAliases,
			matchedAliasSongCount: report.matchedAliasSongCount,
			cnChartMatchCount: report.cnChartMatchCount,
			cnChartMissingCount: report.cnChartMissingCount,
		},
		assets: { jacketBaseUrl: `${staticBaseUrl}/jackets/` },
	};

	await rm(options.outputDirectory, { recursive: true, force: true });
	await mkdir(path.join(options.outputDirectory, "bundles"), { recursive: true });
	await mkdir(path.join(options.outputDirectory, "jackets"), { recursive: true });
	if (options.imageCacheDirectory) await mkdir(options.imageCacheDirectory, { recursive: true });
	await writeFile(path.join(options.outputDirectory, bundlePath.slice(1)), bundleBytes);
 await writeFile(path.join(options.outputDirectory, "community-index.json"), JSON.stringify({
  schemaVersion: 1, game: "chunithmd",
  songs: Object.fromEntries(payload.catalog.songs.map(song => [song.songId, payload.aliases[song.songId] ?? []])),
  catalog: payload.catalog.songs.map(song => ({songIdentifier: song.songId, title: song.title, artist: song.artist, coverUrl: `${staticBaseUrl}/jackets/${encodeURIComponent(song.imageName)}`})),
 }));
 await writeFile(path.join(options.outputDirectory, "_headers"), STATIC_BUNDLE_HEADERS);

	if (options.downloadImages !== false) {
		let cursor = 0;
		let cachedImageCount = 0;
		let downloadedImageCount = 0;
		const worker = async () => {
			while (cursor < imageNames.length) {
				const imageName = imageNames[cursor++];
				if (!imageName) continue;
				const cachePath = options.imageCacheDirectory ? path.join(options.imageCacheDirectory, imageName) : null;
				const cached = cachePath ? await readCachedImage(cachePath) : null;
				const bytes = cached ?? await downloadImage(`${imageBaseUrl}${encodeURIComponent(imageName)}`);
				if (cached) cachedImageCount += 1;
				else {
					downloadedImageCount += 1;
					if (cachePath) await writeFile(cachePath, bytes);
				}
				await writeFile(path.join(options.outputDirectory, "jackets", imageName), bytes);
			}
		};
		await Promise.all(Array.from({ length: Math.min(12, imageNames.length) }, worker));
		if (options.imageCacheDirectory) {
			console.log(`[static-bundle] jackets cached=${cachedImageCount} downloaded=${downloadedImageCount}`);
		}
	}

	// The manifest is written last so it can carry the measured sizes. `wrangler deploy` only runs
	// after this script succeeds and publishes the directory as one version, so a client never sees
	// a manifest that points at jackets which have not landed yet.
	const imageBytes = await measureJacketBytes(options.outputDirectory, imageNames);
	const manifest: BuildManifest = imageBytes === null
		? manifestBase
		: { ...manifestBase, sizes: { bundleBytes: bundleBytes.byteLength, imageBytes, totalBytes: bundleBytes.byteLength + imageBytes } };
	await writeFile(path.join(options.outputDirectory, "manifest.json"), `${JSON.stringify(manifest)}\n`);
	if (manifest.sizes) {
		console.log(`[static-bundle] sizes bundle=${formatByteSize(manifest.sizes.bundleBytes)} jackets=${formatByteSize(manifest.sizes.imageBytes)} total=${formatByteSize(manifest.sizes.totalBytes)}`);
	} else {
		console.log("[static-bundle] sizes unavailable (jacket tree incomplete), omitted from manifest");
	}

	const fullReport = {
		...report,
		bundle: { version: bundleVersion, sha256: bundleHash, byteLength: bundleBytes.byteLength },
		manifest,
		generatedAt: createdAt,
	};
	await mkdir(options.artifactDirectory, { recursive: true });
	await writeFile(path.join(options.artifactDirectory, "static-bundle-report.json"), `${JSON.stringify(fullReport, null, 2)}\n`);
	return { manifest, report, bundleBytes };
};

export const verifyOutput = async (outputDirectory: string) => {
	const manifest = JSON.parse(await readFile(path.join(outputDirectory, "manifest.json"), "utf8")) as BuildManifest;
	const bundle = await readFile(path.join(outputDirectory, manifest.bundle.slice(1)));
	if (sha256(bundle) !== manifest.sha256) throw new Error("Published bundle hash does not match manifest.");
	if (manifest.sizes) {
		if (manifest.sizes.bundleBytes !== bundle.byteLength) throw new Error("Manifest bundle size does not match the published bundle.");
		if (manifest.sizes.totalBytes !== manifest.sizes.bundleBytes + manifest.sizes.imageBytes) throw new Error("Manifest total size does not add up.");
	}
	const imageBasePath = path.join(outputDirectory, "jackets");
	const imageDirectory = await stat(imageBasePath);
	if (!imageDirectory.isDirectory()) throw new Error("Jacket asset directory is missing.");
	const payload = JSON.parse(new TextDecoder().decode(bundle)) as { dan?: unknown; catalog?: { songs?: Array<{ imageName?: string }> } };
	validateDan(payload.dan);
	const imageNames = Array.from(new Set(
		(payload.catalog?.songs?.map((song) => song.imageName) ?? []).filter((imageName): imageName is string => Boolean(imageName)),
	));
	let imageBytes = 0;
	for (const imageName of imageNames) {
		const image = await stat(path.join(imageBasePath, imageName));
		if (!image.isFile() || image.size === 0) throw new Error(`Jacket asset is missing or empty: ${imageName}`);
		imageBytes += image.size;
	}
	if (manifest.sizes && manifest.sizes.imageBytes !== imageBytes) throw new Error("Manifest jacket size does not match the published jackets.");
	return manifest;
};
