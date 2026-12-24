// node --import tsx scripts/chart-projection-reference.mjs /path/to/packages/chunithm-chart-engine
// Only the measurements of the synthetic chart are test inputs. No reference runtime is bundled.
import { readFileSync, writeFileSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { resolve } from "node:path";

const root = process.argv[2];
const revision = "c51d089593d211e877a6deaa283f2fc13ae2f739";
if (!root || execFileSync("git", ["-C", root, "rev-parse", "HEAD"], {encoding:"utf8"}).trim() !== revision)
    throw new Error("Expected maimai-prober-frontend at " + revision);
const load = name => import(resolve(root, "src", name + ".ts"));
const { parseC2s } = await load("chart/parse/parseChart");
const { noteScoreOf } = await load("notes/score");
const { recordDepth } = await load("notes/evaluate");
const { computePlacement } = await load("notes/placement");
const { cameraViewProjection, NOTE_CAMERA } = await load("notes/camera");
const { speedForRowIndex, NOTE_FIELDS } = await load("notes/tables");
const { DEPTH_SCALE } = await load("notes/recordPlans");
const { createBarlinePositions } = await load("field/barlines");
const file = name => new URL("../android/app/src/test/resources/chart/" + name, import.meta.url);
const input = readFileSync(file("projection.c2s"));
const f = Math.fround;
const lines = ["# row ms tickIndex timeMs layer worldX worldZ screenX screenY (1920x1080)"];
const m = cameraViewProjection(NOTE_CAMERA, 1920, 1080);
const parsed = parseC2s(Buffer.from(input.toString().replace(/\r?\n/g, "\r\n")), {difficulty: 3, mirror: false});
const records = parsed.run.notes.items.map(item => item.view);
const score = noteScoreOf({parsed, records, mirror: false});
const notes = records.filter(r => r.getInt32(16, true) !== 12).sort((a,b)=>a.getFloat32(8,true)-b.getFloat32(8,true));
const state = new DataView(new ArrayBuffer(1024));
state.setFloat32(NOTE_FIELDS.depthScale, DEPTH_SCALE, true);
const bars = createBarlinePositions();
for (const row of [0, 28, 56, 59, 61]) {
    state.setFloat32(NOTE_FIELDS.speed, speedForRowIndex(row), true);
    const times = new Set([0, 1399, 2073, 2384, 2675, 3456, 4001, 6000]);
    for (const r of notes) times.add(Math.floor(r.getFloat32(8,true)) - 37);
    for (const ms of times) {
        const now = f(Math.max(1, ms/1000*60));
        state.setFloat32(NOTE_FIELDS.now, now, true);
        for (const [i, record] of notes.entries()) {
            const t = record.getFloat32(8, true);
            if (t < ms || t > ms + 1700) continue;
            const placement = computePlacement(record, null);
            const z = recordDepth(state, score, placement, now, record.getInt32(16,true));
            const w = f(f(m[14]*z)+m[15]);
            const x = f(960 * f(1 + f(f(m[0]*placement.x)/w)));
            const y = f(540 * f(1 - f(f(f(m[6]*z)+m[7])/w)));
            lines.push([row, ms, i, t, placement.timelineKey, placement.x, z, x, y].join(" "));
        }
        const active = Array.from(bars(score, ms/1000, row, 1));
        if (active.length) lines.push([row, ms, "bar", ...active].join(" "));
    }
}
writeFileSync(file("projection.txt"), lines.join("\n")+"\n");
