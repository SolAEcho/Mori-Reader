import { defineConfig, type Plugin } from 'vite'
import { createReadStream, existsSync, readdirSync, statSync } from 'node:fs'
import { resolve, sep } from 'node:path'

const csp =
  "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'none'"

// 只在正式构建时加入安全策略；开发服务器的热更新需要更宽的权限。
const cspPlugin: Plugin = {
  name: 'mori-csp',
  apply: 'build',
  transformIndexHtml: () => [
    { tag: 'meta', attrs: { 'http-equiv': 'Content-Security-Policy', content: csp }, injectTo: 'head-prepend' },
  ],
}

// 浏览器预览时，用 samples/ 冒充一个书库。
const samplesPlugin: Plugin = {
  name: 'mori-samples',
  configureServer(server) {
    const root = resolve(import.meta.dirname, 'samples')
    // 双链查找的简化版；正式规则在原生端的 LinkIndex。
    server.middlewares.use('/resolve/0', (req, res) => {
      const files = readdirSync(root, { recursive: true, encoding: 'utf8' }).map((f) => f.split(sep).join('/'))
      const targets = new URL(req.url ?? '', 'http://x').searchParams.getAll('t')
      const find = (t: string) => files.find((f) => [t, t + '.md'].some((n) => f === n || f.endsWith('/' + n))) ?? null
      res.setHeader('Content-Type', 'application/json')
      res.end(JSON.stringify(targets.map(find)))
    })
    server.middlewares.use('/lib/0/', (req, res) => {
      const file = resolve(root, '.' + decodeURIComponent((req.url ?? '/').split('?')[0]))
      if (!file.startsWith(root + sep) || !existsSync(file) || !statSync(file).isFile()) {
        res.statusCode = 404
        return res.end()
      }
      const type = file.endsWith('.svg') ? 'image/svg+xml' : file.endsWith('.png') ? 'image/png' : 'text/plain; charset=utf-8'
      res.setHeader('Content-Type', type)
      createReadStream(file).pipe(res)
    })
  },
}

export default defineConfig({
  base: './',
  plugins: [cspPlugin, samplesPlugin],
  server: { host: '127.0.0.1', port: 5173, strictPort: true },
  build: { target: 'chrome90', outDir: 'dist', assetsInlineLimit: 0, license: { fileName: 'licenses.md' } },
  test: { environment: 'jsdom', include: ['tests/**/*.test.ts'] },
} as Parameters<typeof defineConfig>[0])
