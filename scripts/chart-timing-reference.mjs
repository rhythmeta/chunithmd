// Offline comparison of judgment ticks with the same reference build and supplied timing table.
import { readFileSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { execFileSync } from 'node:child_process'

const engine = process.env.LXNS_ENGINE
if (!engine || !process.argv[2]) throw Error('Set LXNS_ENGINE and supply the local pack directory')
if (execFileSync('git', ['-C', engine, 'rev-parse', 'HEAD'], {encoding:'utf8'}).trim() !==
    'c51d089593d211e877a6deaa283f2fc13ae2f739') throw Error('Unexpected reference version')
const load = name => import(resolve(engine, 'src/chart', name + '.ts'))
const { parseC2s } = await load('parse/parseChart')
const { bindScore } = await load('bind/bindScore')
const { nativeChart } = await load('lifecycle/nativeChart')
const config = readFileSync(resolve(process.argv[2], 'judge-timing.bin'))
const fixture = file => new URL('../android/app/src/test/resources/chart/' + file, import.meta.url)
const input = process.argv[3] ? resolve(process.argv[3]) : fixture('timing.c2s')
const options = { difficulty: Number(process.argv[4] ?? 3), mirror: false }
const score = parseC2s(Buffer.from(readFileSync(input,"utf8").replace(/\r?\n/g, "\r\n")), options)
const bound = bindScore(score, new DataView(config.buffer, config.byteOffset, config.length),
  { ...options, difficulty: Math.min(options.difficulty, 3) })
const { runs, effects } = nativeChart(bound, 28)
if (process.argv[5] === '--effects') {
  // Slide keep is a continuous player driven by its own moving anchor.
  const events = effects.rows.filter(row => row.resource !== 44)
    .map(row => [Math.round(row.time * 120), row.resource])
    .sort(([a, x], [b, y]) => a - b || x - y)
  process.stdout.write(events.map(pair => pair.join(' ') + '\n').join(''))
} else {
  const rows = runs.flatMap(run => run.judges.map(j => {
    const name = run.object.className.replace('CharaTap', 'Tap').replace('AirLadder', 'Crush').replace(/Note$/, '')
    return [j.step, name].join(' ')
  }))
  rows.sort((a,b) => parseInt(a)-parseInt(b) || a.localeCompare(b, 'en'))
  const output = rows.join('\n') + '\n'
  if (process.argv[3]) process.stdout.write(output)
  else writeFileSync(fixture('timing.txt'), output)
}
