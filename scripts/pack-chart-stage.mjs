// Offline lighting pass for the supplied Hakurei Shrine model and textures.
// No chart, audio, HUD or gameplay renderer is loaded.
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { readFileSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'

const root = process.argv[2]
const engine = process.env.LXNS_ENGINE
assert(root && engine, 'Set LXNS_ENGINE and supply the local resource pack')
const require = createRequire(import.meta.url)
const { build } = createRequire(require.resolve('tsx'))('esbuild')
const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || 'playwright')
const id = 1001
const index = JSON.parse(readFileSync(resolve(root, 'stages.json')))
const record = index.stages[id]
const core = readFileSync(resolve(root, 'chunithm.bin'))
const entries = JSON.parse(core.subarray(12, 12 + core.readUInt32LE(8))).entries
const camera = entries.find(e => e.name === 'field/camera/inputs').meta
const sample = entries.find(e => e.name === 'field/camera/sample')
const base = 'https://stage.invalid/'
const resources = new Map([[base + 'stages.json', Buffer.from(JSON.stringify({
  ...index, stages: { [id]: { ...record, tiers: { rgba8: record.tiers.rgba8 } } },
}))]])
for (const url of [record.core, record.tiers.rgba8]) {
  const path = new URL(url).pathname
  assert.match(path, /^\/chunithm\/engine\/stage-objects\/[a-f0-9]{64}\.bin$/)
  resources.set(url, readFileSync(resolve(root, 'remote' + path)))
}
const bundle = await build({
  stdin: { resolveDir: engine, contents: `
    import { prepareStagePresentation } from '../../src/pages/public/Chart/chunithm/rendering/stage'
    import { createFrameHost } from './src/render/frameHost'
    import { readCameraSample } from './src/field/cameraSample'
    import { evaluatePlayCamera } from './src/scene/camera'
    window.bake = async ({base, id, camera, bytes}) => {
      const canvas = document.createElement('canvas')
      canvas.width = 1920
      canvas.height = 1080
      const resource = readCameraSample(Uint8Array.from(bytes), 1000)
      const input = { ...camera.camera, resource, environment: camera.environment }
      const scene = createFrameHost({ canvas, speedOptions: [{value: 28}],
        evaluateCamera: (w,h) => evaluatePlayCamera(input,w,h) })
      let error
      const dispose = await prepareStagePresentation({
        base, stage: Promise.resolve(id), scene, signal: new AbortController().signal,
        readFieldValue: () => '0', readShowBackground: () => true,
        setStatus() {}, setError(e) { error = e }, setFieldOptions() {},
        setDividerColor(value) { if (value !== 8) throw Error('Expected white field lines') },
      })
      if (error) throw Error(error)
      const result = scene.render(0, 28)
      if (!result.backgroundDrawn || error) throw Error(error || 'Empty stage')
      if (canvas.dataset.stageMissing) throw Error(canvas.dataset.stageMissing)
      const jpeg = canvas.toDataURL('image/jpeg', 0.92).split(',')[1]
      dispose()
      scene.dispose()
      return jpeg
    }
  ` },
  alias: { '@lxns-network/chunithm-chart-engine': resolve(engine,'src') },
  bundle: true, write: false, define: { 'import.meta.env.DEV': 'true' }
})
const browser = await chromium.launch({ channel: 'chrome', args: ['--enable-unsafe-swiftshader'] })
try {
  const page = await browser.newPage()
  await page.route('**/*', route => {
    const body = resources.get(route.request().url())
    return body ? route.fulfill({ body, headers: { 'access-control-allow-origin': '*' } }) : route.abort()
  })
  await page.addScriptTag({ content: bundle.outputFiles[0].text })
  const jpeg = await page.evaluate(args => window.bake(args), {
    base, id, camera, bytes: Array.from(core.subarray(sample.offset, sample.offset + sample.length)),
  })
  writeFileSync(new URL('../android/app/src/main/assets/chart/1001.jpg', import.meta.url), Buffer.from(jpeg,'base64'))
} finally {
  await browser.close()
}
