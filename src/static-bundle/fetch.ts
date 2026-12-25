import { setTimeout as delay } from "node:timers/promises";

export async function fetchRequired(url: string, accept: string, timeoutMs = 60_000): Promise<Response> {
	for (let attempt = 0; ; attempt++) {
		let response: Response | undefined;
		try {
			response = await fetch(url, {
				headers: { accept, "user-agent": "chunithmd-static-bundle-builder/1" },
				signal: AbortSignal.timeout(timeoutMs),
			});
		} catch (error) {
			if (attempt >= 3) throw new Error(`Failed to fetch ${url}`, { cause: error });
		}
		if (response?.ok) return response;
		if (response) {
			await response.body?.cancel();
			const status = response.status;
			if (attempt >= 3 || (status < 500 && status !== 408 && status !== 429)) {
				throw new Error(`${url} returned HTTP ${status}`);
			}
		}
		console.warn(`[static-bundle] ${url} returned ${response?.status ?? "a network error"}, retrying (${attempt + 1}/3)`);
		await delay(1000 * 2 ** attempt);
	}
}
