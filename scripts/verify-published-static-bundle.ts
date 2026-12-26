import { validateDan } from "../src/static-bundle/dan-catalog.js";
import { setTimeout as delay } from "node:timers/promises";
import { fetchRequired } from "../src/static-bundle/fetch.js";
import { createHash } from "node:crypto";

const baseUrl = (process.env.CHUNITHMD_STATIC_BASE_URL ?? "https://chunithmd-assets.rhythmeta.org").replace(/\/+$/u, "");
type Manifest = {
	schemaVersion: number;
	product: string;
	sha256: string;
	bundle: string;
	sizes?: { bundleBytes?: number; imageBytes?: number; totalBytes?: number };
};
async function loadManifest(expectedHash?: string): Promise<Manifest> {
	for (let attempt = 0; ; attempt++) {
		const response = await fetchRequired(`${baseUrl}/manifest.json`, "application/json");
		const manifest = await response.json() as Manifest;
		if (!expectedHash || manifest.sha256 === expectedHash) return manifest;
		if (attempt >= 12) throw new Error(`Published manifest still points to ${manifest.sha256}, expected ${expectedHash}`);
		console.warn(`[static-bundle] waiting for manifest update (${attempt + 1}/12)`);
		await delay(10_000);
	}
}

const manifest = await loadManifest(process.env.STATIC_BUNDLE_EXPECTED_SHA256);
if (manifest.schemaVersion !== 1 || manifest.product !== "chunithmd") throw new Error("Published manifest has an invalid product or schema.");
const bundleResponse = await fetchRequired(new URL(manifest.bundle, `${baseUrl}/`).toString(), "application/json");
const bundleBytes = new Uint8Array(await bundleResponse.arrayBuffer());
const bundleHash = createHash("sha256").update(bundleBytes).digest("hex");
if (bundleHash !== manifest.sha256) throw new Error(`Published bundle hash mismatch: ${bundleHash} != ${manifest.sha256}`);
// Clients state the first-run download size straight from the manifest, so a total that does not
// describe the published bytes is worse than no total at all.
if (manifest.sizes) {
	const { bundleBytes: sizeBundle, imageBytes, totalBytes } = manifest.sizes;
	if (sizeBundle !== bundleBytes.byteLength) throw new Error(`Manifest bundle size ${sizeBundle} does not match the published ${bundleBytes.byteLength} bytes.`);
	if (imageBytes === undefined || totalBytes !== sizeBundle + imageBytes) throw new Error("Manifest sizes do not add up.");
}
const bundle = JSON.parse(new TextDecoder().decode(bundleBytes)) as { schemaVersion: number; dan?: unknown; catalog?: { songs?: Array<{ imageName?: string }> } };
validateDan(bundle.dan);
if (bundle.schemaVersion !== 1 || !bundle.catalog?.songs?.length) throw new Error("Published bundle has an invalid catalog.");
const imageNames = Array.from(new Set(bundle.catalog.songs.map((song) => song.imageName).filter((name): name is string => Boolean(name))));
if (imageNames.length === 0) throw new Error("Published bundle has no jacket image names.");
let cursor = 0;
const verifyWorker = async () => {
	while (cursor < imageNames.length) {
		const imageName = imageNames[cursor++];
		if (!imageName) continue;
		const response = await fetchRequired(`${baseUrl}/jackets/${encodeURIComponent(imageName)}`, "image/*");
		await response.body?.cancel();
	}
};
await Promise.all(Array.from({ length: Math.min(16, imageNames.length) }, verifyWorker));
console.log(`[static-bundle] public manifest, bundle, and ${imageNames.length} jackets verified (${manifest.sha256})`);
