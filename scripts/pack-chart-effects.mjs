// Offline sampling of CHUNPACK effect animations at 120 Hz.
// LXNS_ENGINE points to the same checkout as chart-projection-reference.mjs.
// Only the supplied resource textures and sampled world geometry go into the APK.
import { readFileSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { gzipSync } from 'node:zlib'
import assert from 'node:assert/strict'

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || 'playwright')
const load = name => import(resolve(process.env.LXNS_ENGINE, 'src/effects', name + '.ts'))
const { readEffectResource } = await load('afb')
const { createEffectInstance, createEffectPlayer, stepInstance } = await load('instance')
const { effectPlayerLayer } = await load('players')
const { createEffectPublisher } = await load('publish')
const { effectShaders } = await load('shaders')
const { NOTE_CAMERA, cameraViewProjection } = await load('../notes/camera')
const read = file => readFileSync(resolve(process.argv[2], file))
const manifest = JSON.parse(read('effects/resources.json'))
const cache = new Map()
function entry(name) {
  const file = 'remote' + new URL(manifest.bundles[name]).pathname
  if (!cache.has(file)) {
    const b = read(file)
    const entries = JSON.parse(b.subarray(12, 12 + b.readUInt32LE(8))).entries
    cache.set(file, new Map(entries.map(e => [e.name, b.subarray(e.offset, e.offset + e.length)])))
  }
  return cache.get(file).get(name)
}

const textures = new Map()
function texture(level) {
  const path = 'textures/' + level.asset.url
  if (!textures.has(path)) textures.set(path, textures.size)
  return textures.get(path)
}
const camera = { position: [0, 57, 44], up: [0, .96209365, -.27271944] }
function sample(id) {
  const info = manifest.effects.find(e => e.id === id)
  const images = JSON.parse(entry(info.textures.url)).textures
  const resource = readEffectResource(entry(info.runtimeGraph.url))
  const player = createEffectPlayer(resource, { layerParameter: effectPlayerLayer(id) })
  const instance = createEffectInstance(player, {
    instanceId: 1, animation: id === 44 ? 1000 : id === 48 ? 400 : 100,
    displayState: id <= 8 || id === 48 ? -1 : id === 22 || id === 44 ? 1 : 0,
    position: [0, 0, id >= 14 && id <= 21 ? 0 : id === 26 ? -95 : -65], scale: [1, 1, 1], mirror: false,
  })
  const publisher = createEffectPublisher({ maximumParticles: 4096 })
  const streams = { low: 1, high: 0, crt: 1 }
  const frames = []
  // Slide keep has a blank initial step and repeats after 324 steps.
  const duration = id === 44 ? 325 : 120
  for (let step = 0; step < duration; step++) {
    publisher.reset()
    stepInstance(instance, streams, .5, camera, publisher.sink)
    const frame = []
    for (const packet of publisher.packets) {
      const { mesh, material, bindings, worldMatrix } = packet
      const image = texture(images.find(tex => tex.resourceIndex === bindings[0].resourceIndex).levels[0])
      const m = Array.from(worldMatrix)
      if (packet.kind === 'particle') {
        const first = packet.range.firstIndex / 6
        const count = packet.range.count / 6
        assert(!packet.births)
        frame.push({ image, m, parameters: Array.from(packet.parameters),
          tangents: Array.from(mesh.attributes.aTangent.values.slice(first*16, (first+count)*16)) })
      } else {
        const { aPosition, aColor, aTexCoord } = mesh.attributes
        const params = new Float32Array(Uint8Array.from(material.context).buffer)
        const vertices = []
        for (const i of mesh.indices) {
          const [x,y,z] = aPosition.values.slice(i*3, i*3+3)
          for (const k of [0,4,8]) vertices.push(x*m[k]+y*m[k+1]+z*m[k+2]+m[k+3])
          vertices.push(aTexCoord.values[i*2]+params[15], aTexCoord.values[i*2+1]+params[16],
            ...aColor.values.slice(i*4, i*4+4))
        }
        let mask = -1
        if (bindings.length > 1) {
          assert.equal((material.materialKey[0] >>> 26) & 15, 6)
          mask = texture(images.find(tex => tex.resourceIndex === bindings[1].resourceIndex).levels[0])
        }
        frame.push({ image, mask, vertices, additive: material.context[0] !== 3 })
      }
    }
    frames.push(frame)
  }
  while (frames.length && !frames.at(-1).length) frames.pop()
  return frames
}

// Capture world-space vertices before projection. No screenshots, backgrounds or song data.
function feedback({ vertex, matrix, eye }) {
  const gl = document.createElement('canvas').getContext('webgl2')
  const program = gl.createProgram()
  function compile(type, source) {
    const shader = gl.createShader(type)
    gl.shaderSource(shader, source)
    gl.compileShader(shader)
    if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(shader))
    gl.attachShader(program, shader)
  }
  compile(gl.VERTEX_SHADER, vertex.replace('void main()', 'out vec3 point; void main()')
    .replace('vColor = v.color;', 'point = position; vColor = v.color;'))
  compile(gl.FRAGMENT_SHADER, '#version 300 es\nprecision highp float; out vec4 f; void main(){f=vec4(1.0);}')
  gl.transformFeedbackVaryings(program, ['point','vUv','vColor'], gl.INTERLEAVED_ATTRIBS)
  gl.linkProgram(program)
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(program))
  gl.useProgram(program)
  const uniform = n => gl.getUniformLocation(program,n)
  const transpose = a => a.map((_,i) => a[i%4*4+(i>>2)])
  gl.uniformMatrix4fv(uniform('uViewProjection'), false, transpose(matrix))
  gl.uniform3fv(uniform('uEyePosition'), eye)
  gl.uniform4fv(uniform('uCornerAlpha'), [0,1/3,2/3,1])
  gl.enable(gl.RASTERIZER_DISCARD)
  gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
  gl.enableVertexAttribArray(0)
  gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 0, 0)
  const out = gl.createBuffer()
  gl.bindBufferBase(gl.TRANSFORM_FEEDBACK_BUFFER, 0, out)
  window.measure = packets => packets.map(({ m, parameters, tangents }) => {
    const n = tangents.length / 4
    if (!n) return []
    gl.uniformMatrix4fv(uniform('uWorld'), false, transpose(m))
    gl.uniform4fv(uniform('uParticles[0]'), parameters)
    // Tangents are instanced: only the first vec4 of each 16-float slot is populated.
    const attrs = new Float32Array(tangents)
    for (let i=0; i<attrs.length; i+=16) {
      for (let j=4; j<16; j+=4) attrs.copyWithin(i+j, i, i+4)
    }
    gl.bufferData(gl.ARRAY_BUFFER, attrs, gl.STREAM_DRAW)
    const values = new Float32Array(n * 9)
    gl.bufferData(gl.TRANSFORM_FEEDBACK_BUFFER, values.byteLength, gl.STREAM_READ)
    gl.beginTransformFeedback(gl.POINTS)
    gl.drawArrays(gl.POINTS, 0, n)
    gl.endTransformFeedback()
    gl.getBufferSubData(gl.TRANSFORM_FEEDBACK_BUFFER, 0, values)
    if (gl.getError()) throw Error('Particle capture failed')
    const vertices = []
    for (let i=0; i<values.length; i+=36) {
      if (values[i] < -10000 || !(values[i+8] > .001)) continue
      for (const j of [0,1,2,2,1,3]) vertices.push(...values.subarray(i+j*9,i+j*9+9))
    }
    return vertices
  })
}

const chunks = [Buffer.from('HIT3')]
function int(n) { const b = Buffer.alloc(4); b.writeInt32BE(n); chunks.push(b) }
const browser = await chromium.launch({ channel: 'chrome', args: ['--enable-unsafe-swiftshader'] })
try {
  const page = await browser.newPage()
  const { vertex } = effectShaders({particle:true, textures:1, parallelLights:0})
  await page.evaluate(feedback, { vertex, matrix: Array.from(cameraViewProjection(NOTE_CAMERA,1920,1080)), eye: camera.position })
  const ids = [14,15,16,17,18,19,20,21,44,22,23,24,25,26,27,28,45,60, ...Array.from({length:14},(_,i)=>i+29), 2,3,4,5,6,7,8,48]
  int(ids.length)
  for (const id of ids) {
    const frames = sample(id)
    // Resource 48's beam spans world z -235..165; 256 would overflow int16 and clamp
    // the strip to ±128, so it needs the same coarse precision as the EX planes.
    const precision = id === 48 || (id >= 14 && id <= 21) ? 32 : 256
    const particles = frames.flat().filter(p=>p.parameters)
    for (let i=0; i<particles.length; i+=16) {
      const batch = particles.slice(i,i+16)
      const result = await page.evaluate(p=>window.measure(p), batch)
      batch.forEach((p,j)=>{ p.vertices=result[j]; p.additive=true })
    }
    int(id)
    int(precision)
    int(frames.length)
    let total = 0
    for (const frame of frames) {
      const parts = frame.filter(p=>p.vertices.length)
      int(parts.length)
      for (const { image, mask, vertices, additive } of parts) {
        int(image)
        int(mask ?? -1)
        int(+additive)
        int(vertices.length / 9)
        const b = Buffer.alloc(vertices.length / 9 * 14)
        let offset = 0
        for (let i=0; i<vertices.length; i+=9) {
          for (let j=0; j<5; j++) {
            const v = vertices[i+j] * (j < 3 ? precision : 1024)
            b.writeInt16BE(Math.max(-32768, Math.min(32767, Math.round(v))), offset)
            offset += 2
          }
          for (let j=5; j<9; j++) b[offset++] = Math.round(Math.max(0, Math.min(1,vertices[i+j])) * 255)
        }
        chunks.push(b)
        total += vertices.length/9
      }
    }
    console.log(id, frames.length, total)
  }
} finally {
  await browser.close()
}
int(textures.size)
for (const path of textures.keys()) {
  const png = entry(path)
  int(png.length)
  chunks.push(png)
}
const result = gzipSync(Buffer.concat(chunks))
writeFileSync(new URL('../android/app/src/main/assets/chart/hit.cha',import.meta.url), result)
console.log('Hit effects', textures.size, result.length)
