export type JsonObject = { [key: string]: JsonValue };
export type JsonValue = null | boolean | number | string | JsonValue[] | JsonObject;

export type PrimarySheet = {
	multiverInternalLevelValue?: Record<string, number>;
	danLevels?: Record<string, string>;
	type: string;
	difficulty: string;
	level: string;
	levelValue: number;
	internalLevel?: string | null;
	internalLevelValue?: number | null;
	noteDesigner?: string | null;
	noteCounts?: JsonObject | null;
	regions?: Record<string, boolean> | null;
	isSpecial?: boolean;
};

export type PrimarySong = {
	songId: string;
	title: string;
	artist: string;
	category: string;
	bpm: number | null;
	imageName: string;
	isNew?: boolean;
	version: string | null;
	releaseDate: string | null;
	sheets: PrimarySheet[];
};

export type PrimaryData = {
	categories: Array<Record<string, JsonValue>>;
	difficulties: Array<Record<string, JsonValue>>;
	regions: Array<Record<string, JsonValue>>;
	types: Array<Record<string, JsonValue>>;
	versions: Array<Record<string, JsonValue>>;
	songs: PrimarySong[];
	updateTime?: string;
};

export type LxnsDifficulty = {
	difficulty: number;
	level: string;
	level_value: number;
	note_designer?: string | null;
	version?: number;
	release_date?: string;
	origin_id?: number;
	kanji?: string;
	star?: number;
	notes?: JsonObject | null;
};

export type LxnsSong = {
	id: number;
	title: string;
	/** LXNS keeps removed CN songs in the list and marks them disabled instead of dropping them. */
	disabled?: boolean;
	/** Unlock-required song; still playable in CN, unlike disabled. */
	locked?: boolean;
	artist?: string;
	genre?: string;
	bpm?: number;
	version?: number;
	release_date?: string;
	difficulties: LxnsDifficulty[];
};

export type LxnsSongList = {
	songs: LxnsSong[];
	genres: Array<Record<string, JsonValue>>;
	versions: Array<Record<string, JsonValue>>;
};

export type LxnsAlias = { song_id: number; aliases: string[] };
export type LxnsAliasList = { aliases: LxnsAlias[] };

export type RegionOverrideChart = {
	version?: string;
	releaseDate?: string;
	available: boolean;
	level?: string;
	levelValue?: number;
};

export type RegionOverride = {
	version?: string;
	releaseDate?: string;
	available: boolean;
	charts: Record<string, RegionOverrideChart>;
};

export type BundleSong = PrimarySong & {
	regionOverrides: { cn: RegionOverride };
};

export type StaticBundlePayload = {
	dan?: JsonObject;
	schemaVersion: 1;
	catalog: {
		collectibles?: JsonObject[];
	danVersions?: string[];
	danArchive?: Array<{ title: string; difficulty: string; danLevels: Record<string, string> }>;
	regions: string[];
		categories: Array<Record<string, JsonValue>>;
		difficulties: Array<Record<string, JsonValue>>;
		types: Array<Record<string, JsonValue>>;
		versions: Array<Record<string, JsonValue>>;
		songs: BundleSong[];
	};
	aliases: Record<string, string[]>;
};

export type MappingReport = {
	primarySongCount: number;
	lxnsSongCount: number;
	matchedSongCount: number;
	unmatchedSongCount: number;
	ambiguousSongCount: number;
	unmatchedPrimarySongs: Array<{ songId: string; title: string }>;
	ambiguousPrimarySongs: Array<{ songId: string; title: string; lxnsIds: number[] }>;
	unmatchedAliases: number;
	unmatchedAliasEntries: Array<{ songId: number; aliases: string[] }>;
	matchedAliasSongCount: number;
	cnChartMatchCount: number;
	cnChartMissingCount: number;
};

/**
 * Everything a first-run client has to download, measured from the bytes actually stored in the
 * published tree. Clients fetch jackets straight from the Worker, so these totals describe the
 * whole first-run download instead of whatever a single response happens to advertise.
 */
export type StaticBundleSizes = {
	bundleBytes: number;
	imageBytes: number;
	totalBytes: number;
};

export type BuildManifest = {
	schemaVersion: 1;
	product: "chunithmd";
	version: string;
	sha256: string;
	bundle: string;
	createdAt: string;
	/** Omitted when the jacket tree could not be measured, so clients never show an understated total. */
	sizes?: StaticBundleSizes;
	sources: Record<string, {
		url: string;
		contentSha256: string;
		revision?: string;
		updateTime?: string;
	}>;
	mapping: Omit<MappingReport, "unmatchedPrimarySongs" | "ambiguousPrimarySongs" | "unmatchedAliasEntries">;
	assets: { jacketBaseUrl: string };
};
