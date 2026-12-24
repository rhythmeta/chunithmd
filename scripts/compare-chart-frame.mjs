// Compare an already open, paused LXNS viewport with a local Android render.
// Reference pixels never leave the browser session. Only metrics are returned.
import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmdirSync, unlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const [session, id, timestamp, png] = process.argv.slice(2);
if (!session || !/^\d+$/.test(id) || !/^\d+$/.test(timestamp) || !png)
    throw Error("Expected Playwright session, song ID, milliseconds and Android PNG path");

async function compare(page, songId, ms, android) {
    const canvas = page.locator('canvas[aria-label="CHUNITHM 谱面预览"]');
    await page.locator("canvas[data-autoplay-status=ready]").waitFor({ timeout: 90000 });
    const query = new URL(page.url()).searchParams;
    if (query.get("chart_id") !== songId || query.get("difficulty") !== "3" || query.get("speedRow") !== "28")
        throw Error("Expected matching song, MASTER and speed row 28");
    const position = page.locator('[aria-label="谱面时间"]');
    const checkTime = async () => {
        if (await position.getAttribute("aria-valuenow") !== ms) throw Error("Frame time mismatch");
    };
    await checkTime();
    const box = await canvas.boundingBox();
    const dimensions = await canvas.evaluate(c => [c.width, c.height]);
    if (!box || box.width !== dimensions[0] || box.height !== dimensions[1])
        throw Error("CSS-scaled canvas. Match the viewport to the backing resolution first.");
    const frame = await page.screenshot({ clip: box });
    await checkTime();
    // Use an isolated blank tab so local pixels are never supplied to the website.
    const scratch = await page.context().newPage();
    try {
        return await scratch.evaluate(async ([ref, local]) => {
            async function decode(data) {
                const image = new Image();
                image.src = "data:image/png;base64," + data;
                await image.decode();
                const surface = document.createElement("canvas");
                surface.width = image.width;
                surface.height = image.height;
                const context = surface.getContext("2d");
                context.drawImage(image, 0, 0);
                return context.getImageData(0, 0, surface.width, surface.height);
            }
            const a = await decode(ref);
            const b = await decode(local);
            if (a.width !== b.width || a.height !== b.height) throw Error("Pixel dimensions differ");
            let changed = 0, maxDelta = 0, totalError = 0;
            for (let i = 0; i < a.data.length; i += 4) {
                let delta = 0;
                for (let j = i; j < i + 4; j++) {
                    const diff = Math.abs(a.data[j] - b.data[j]);
                    if (j < i + 3) totalError += diff;
                    delta = Math.max(delta, diff);
                }
                if (delta !== 0) changed++;
                maxDelta = Math.max(maxDelta, delta);
            }
            const pixels = a.width * a.height;
            return { width: a.width, height: a.height, pixels, changed, maxDelta, meanRgbError: totalError / (3 * pixels) };
        }, [frame.toString("base64"), android]);
    } finally {
        await scratch.close();
    }
}

const dir = mkdtempSync(join(tmpdir(), "chart-compare-"));
const script = join(dir, "compare.js");
const data = readFileSync(png).toString("base64");
writeFileSync(script, `async page => (${compare})(page, "${id}", "${timestamp}", "${data}")`, { mode: 0o600 });
try {
    const output = execFileSync(process.env.PWCLI || "playwright-cli",
        ["--session", session, "--raw", "run-code", "--filename=" + script], { encoding: "utf8" });
    const metrics = JSON.parse(output);
    console.log({ id, timestamp, ...metrics });
    if (metrics.changed !== 0) process.exitCode = 1;
} finally {
    unlinkSync(script);
    rmdirSync(dir);
}
