// Offline conversion of the supplied note and HUD resources. Stage lighting is baked separately.
import assert from 'node:assert/strict'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { gzipSync } from 'node:zlib'

const root = process.argv[2]
assert(root, 'Usage: node scripts/pack-chart-art.mjs <local-pack-directory>')
const output = new URL('../android/app/src/main/assets/chart/', import.meta.url)

function pack(file) {
  const data = readFileSync(join(root, file))
  assert.equal(data.toString('ascii', 0, 8), 'CHUNPACK')
  const index = JSON.parse(data.subarray(12, 12 + data.readUInt32LE(8)))
  const entries = new Map(index.entries.map(entry => [entry.name, entry]))
  return name => {
    const entry = entries.get(name)
    assert(entry, 'Missing entry ' + name)
    const { offset, length, meta } = entry
    assert(offset >= 0 && offset + length <= data.length)
    return { meta, bytes: data.subarray(offset, offset + length) }
  }
}

const { readUvAnimation, sampleUvTrack } = await import(resolve(process.env.LXNS_ENGINE, 'src/assets/uvAnimation.ts'))
const core = pack('chunithm.bin')
const tier = core('textures/manifest').meta.tiers.rgba8
assert.match(tier, /^textures\/notes\.rgba8\.[a-f0-9]+\.bin$/)
const texture = pack(tier)
const textures = new Map()
function use(name) {
  if (!textures.has(name)) textures.set(name, textures.size)
  return textures.get(name)
}

// AIR ladder glow has a one-dimensional colour ramp in UV0 and a
// two-dimensional falloff in UV1. Sample the ramp for each vertex so
// Canvas can interpolate its colour while the shader reads the falloff.
function ladderRamp(name) {
  const { bytes } = texture('tex/' + name + '/rgba8')
  const w = bytes.readUInt32LE(20), h = bytes.readUInt32LE(24)
  const offset = Number(bytes.readBigUInt64LE(80))
  return (u, channel) => {
    const x = u*w - .5, left = Math.floor(x), t = x-left
    const at = i => {
      const pos = offset + 4*((i+w)%w) + channel
      return (bytes[pos] + bytes[pos + 4*w*(h-1)]) * .5
    }
    return at(left)*(1-t) + at(left+1)*t
  }
}

function mesh(material, name, wall = false) {
  const ramp = material.textureNames?.[1] === 'ntt_airlad_add' ? ladderRamp(name) : null
  if (ramp) name = material.textureNames[1]
  const { meta, bytes } = core(material.mesh)
  const indices = wall ? material.indices : Array.from({ length: meta.indexCount }, (_, i) =>
    bytes.readUInt16LE((meta.indexOffset ?? meta.vertexCount * meta.stride) + i * 2))
  const used = [...new Set(indices)]
  const vertices = used.map(i => {
    if (meta?.attributes) {
      const read = key => {
        const { size, offset } = meta.attributes.find(a => a.name === key)
        return Array.from({ length: size }, (_, k) => bytes.readFloatLE(offset + (i * size + k) * 4))
      }
      return [...read('aPosition'), ...read('aUv0'), ...read('aColor').map(v => Math.round(v * 255))]
    }
    const stride = wall ? material.stride : meta.stride
    const start = i * stride
    const color = start + (wall ? 12 : stride - 4)
    if (ramp) {
      assert.equal(meta.layout, 'pos_uv0_uv1_color')
      assert.equal(bytes.readFloatLE(start+16), 1)
      const u = bytes.readFloatLE(start+12)
      return [...[0,4,8,20,24].map(k => bytes.readFloatLE(start+k)),
        ...[0,1,2,3].map(k => Math.round(bytes[color+k] * ramp(u,k) / 255))]
    }
    return [...(wall ? [0, 4, 8, 16, 20] : [0, 4, 8, 12, 16]).map(k => bytes.readFloatLE(start + k)),
      ...bytes.subarray(color, color + 4)]
  })
  const commands = material.renderState?.commands ?? material.commands
  // D3DRS_ALPHABLENDENABLE=0: the opaque ladder face must occlude
  // the simultaneous FLICK even though its vertex alpha is 0xb2.
  if (commands.find(([key]) => key === 27)?.[1] === 0) {
    for (const v of vertices) v[8] = 255
  }
  const additive = commands.find(([key]) => key === 20)?.[1] === 2
  return { animation: material.uvAnimation ? uvFrames(material.uvAnimation) : -1, texture: use(name), additive, vertices, indices: indices.map(i => used.indexOf(i)) }
}

const animations = new Map()
function uvFrames({ resource, tracks }) {
  const key = resource + '/' + tracks.join(',')
  if (!animations.has(key)) {
    const uv = readUvAnimation(core(resource).bytes)
    const samples = []
    for (let i = 0; i <= (uv.frameCount-1)*10; i++) {
      const out = new Float32Array([0,0,1,1])
      for (const index of tracks) sampleUvTrack(uv.tracks[index], i/10, out)
      samples.push(...out)
    }
    animations.set(key, { id: animations.size, samples })
  }
  return animations.get(key).id
}

const models = []
// The pack numbers variants in descending width order within each model family.
for (const base of [17, 33, 49, 65, 81, 97, 113, 129, 145, 161, 177, 193, 209, 289, 305, 323, 357, 373, 389, 407]) {
  for (let id = base; id > base - 16; --id) {
    const { units, materials } = core('note/model/' + id).meta
    // Opaque ladder bars precede their additive glow even when stored last.
    const ordered = base === 407 || base === 389 ? [...materials].sort((a,b) => a.pass-b.pass) : materials
    models.push({ id, units, parts: ordered.map(m => mesh(m, m.textureNames[0])) })
  }
}
for (const id of [306, 307]) {
  const { materials } = core('note/model/' + id).meta
  models.push({ id, units: 1, parts: materials.map(m => mesh(m, m.textureNames[0])) })
}
// Lane dividers are projected as antialiased strokes in ChartRenderer.
const bar = core('field/barline').meta
models.push({ id: -2, units: 1, parts: [mesh(bar, bar.byColor[8])] })
const goal = core('field/static/chu_goalline_v10').meta.meshes
models.push({ id: -3, units: 1, parts: goal.map(m => mesh(m, m.textures[0].id)) })
const wall = core('field/wall/meta').meta
models.push({ id: -4, units: 1, parts: [mesh({ ...wall, mesh: 'field/wall/template' }, wall.textureId, true)] })
const bands = ['hold', 'slide/4/1', 'slide/3/7', 'slide/3/9', 'slide/3/11', 'slide/2/13', 'slide/3/2',
  'slide/2/8', 'slide/2/10', 'slide/2/12', 'slide/3/4', 'slide/3/3']
  .map(key => use(core('note/band/' + key).meta.texture))

// Big-endian scalars for DataInputStream. Preserve straight RGBA texels and UVs.
const chunks = [Buffer.from('CHA5')]
function int(n) { const b = Buffer.alloc(4); b.writeInt32BE(n); chunks.push(b) }
function float(n) { assert(Number.isFinite(n)); const b = Buffer.alloc(4); b.writeFloatBE(n); chunks.push(b) }
int(textures.size)
for (const name of textures.keys()) {
  const { bytes } = texture('tex/' + name + '/rgba8')
  assert.equal(bytes.readUInt32LE(12), 37) // VK_FORMAT_R8G8B8A8_UNORM
  assert.equal(bytes.readUInt32LE(44), 0)
  const width = bytes.readUInt32LE(20), height = bytes.readUInt32LE(24)
  // Only the AIR HOLD belt materials keep the authored mip chain and their LOD/alpha-test
  // state (models 306-323: `uLodBias` -1.5 on the roof, AlphaTest GREATER 25/255 on both).
  // Every other asset stays at level zero with no bias or alpha test.
  const belt = /^chu_notes_airhold_belt_(roof|line)_v110$/.exec(name)
  const levels = belt ? 3 : 1
  const lodBias = belt?.[1] === 'roof' ? -1.5 : 0
  const alphaRef = belt ? 25 : 0
  assert(bytes.readUInt32LE(40) >= levels)
  int(width)
  int(height)
  int(levels)
  float(lodBias)
  int(alphaRef)
  for (let level = 0; level < levels; level++) {
    const offset = Number(bytes.readBigUInt64LE(80 + 24 * level))
    const length = Number(bytes.readBigUInt64LE(88 + 24 * level))
    assert.equal(length, (width >> level) * (height >> level) * 4)
    assert(offset + length <= bytes.length)
    chunks.push(bytes.subarray(offset, offset + length))
  }
}
int(animations.size)
for (const { samples } of animations.values()) {
  int(samples.length)
  samples.forEach(float)
}
int(models.length)
for (const { id, units, parts } of models) {
  int(id)
  float(units)
  int(parts.length)
  for (const part of parts) {
    int(part.animation)
    int(part.texture)
    int(Number(part.additive))
    int(part.vertices.length)
    for (const vertex of part.vertices) {
      vertex.slice(0, 5).forEach(float)
      chunks.push(Buffer.from(vertex.slice(5)))
    }
    int(part.indices.length)
    part.indices.forEach(int)
  }
}
int(bands.length)
bands.forEach(int)
// HUD primitive columns: xyz, uv0, uv1, multiply, add, material index.
const { meta: hud, bytes: scene } = pack('chunithm-hud.bin')('hud/scene')
const { offset, count } = hud.primitives
const atlases = [0, 8, 10, 12, 13, 14, 17, 18]
const hudArtwork = new Map([[10, 'scoreboard.png'], [18, 'avatar.png']])
int(atlases.length)
for (const index of atlases) {
  const artwork = hudArtwork.get(index)
  if (artwork) {
    const png = readFileSync(new URL('chart-art/' + artwork, import.meta.url))
    // The sprite UVs below depend on the original atlas dimensions.
    assert.equal(png.readUInt32BE(16), hud.textures[index].width)
    assert.equal(png.readUInt32BE(20), hud.textures[index].height)
    int(png.length)
    chunks.push(png)
    continue
  }
  const { source } = hud.textures[index]
  assert.equal(source.kind, 'encoded')
  int(source.length)
  chunks.push(scene.subarray(source.offset, source.offset + source.length))
}
function sprite(index, uv, x, y, right, bottom) {
  const { width, height } = hud.textures[index]
  assert(atlases.includes(index))
  int(atlases.indexOf(index))
  for (const v of [uv[0]*width, uv[1]*height, uv[4]*width, uv[3]*height]) int(Math.round(v))
  for (const v of [x, y, right, bottom]) float(v)
}
function group(ids) {
  int(ids.length)
  for (const i of ids) {
    const material = hud.materials[scene.readUInt16LE(offset + count * 216 + i * 2)]
    const at = j => scene.readFloatLE(offset + i * 72 + j * 4)
    const uv = Array.from({ length: 6 }, (_, j) => scene.readFloatLE(offset + count * 72 + i * 48 + j * 4))
    sprite(material.texture, uv, at(0), at(1), at(15), at(16))
  }
}
// 429 is the baked five-glyph rating placeholder; the rating value is drawn live from the
// active profile instead, while 430 keeps the baked RATING label.
group([19, 24, 297, 320, 324, 325, 327, ...Array.from({ length: 11 }, (_, i) => 335 + i * 4),
  404, 405, 406, 424, 425, 426, 427, 428, 430])
for (const key of ['difficulty', 'mirror', 'speed']) {
  const slots = hud.slots.filter(slot => slot.key === key)
  const choices = Object.keys(slots[0].variants).filter(k => k !== 'none')
  int(choices.length)
  for (const choice of choices) group(slots.flatMap(slot => {
    const [start, size] = slot.variants[choice]
    return Array.from({ length: size }, (_, i) => start + i)
  }))
}
group([319])
for (const value of ['level', 'combo', 'score', 'justiceCritical']) {
  const { references, matrix, profile } = hud.slots.find(slot => slot.value === value && slot.type === 'number')
  for (const v of [matrix[3], matrix[7], matrix[0], profile.spacing, profile.commaOffsetY]) float(v)
  assert.equal(profile.layoutFlags & 12, 4)
  assert.equal(profile.pivotX * 2, profile.width)
  assert.equal(profile.pivotY * 2, profile.digitHeight)
  int(profile.flags & 2 ? profile.groupSize : 0)
  for (const v of [profile.digitWidth, profile.digitHeight, profile.punctuationWidth, profile.punctuationHeight]) float(v)
  int(references.length)
  for (const { uvs } of references) sprite(0, uvs, 0, 0, 0, 0)
}
mkdirSync(output, { recursive: true })
const result = gzipSync(Buffer.concat(chunks), { level: 9 })
writeFileSync(new URL('play.cha', output), result)
console.log(models.length, 'models,', textures.size, 'textures,', result.length, 'bytes')

// Preserve the supplied FLAC cue samples in the APK. The app decodes them to
// persistent PCM on the first chart preview instead of shipping raw PCM assets.
const sounds = pack('chunithm-sfx.bin')
const sfxDir = new URL('sfx/', output)
mkdirSync(sfxDir, { recursive: true })
for (const id of [2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17]) {
  const { bytes } = sounds('sfx/pcm/' + id)
  assert.equal(bytes.toString('ascii', 0, 4), 'fLaC')
  writeFileSync(new URL(id + '.flac', sfxDir), bytes)
}
