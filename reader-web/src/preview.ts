import type { Incoming, Settings } from './bridge'

/** 只在电脑浏览器里出现的预览控制条。 */
export function start(receive: (m: Incoming) => void) {
  const params = new URLSearchParams(location.search)
  const samples = Object.keys(import.meta.glob(['../samples/*.md', '../samples/*.mmd', '../samples/*.csv', '../samples/*.txt', '../samples/img/*'], { query: '?url' })).map((p) => p.replace('../samples/', '').replace(/\.md$/, ''))
  const state = { sample: params.get('sample') ?? 'basic', theme: params.get('theme') ?? 'white', size: Number(params.get('size') ?? 16) }
  const key = () => `mori-preview:${state.sample}`
  const settings = (): Settings => ({
    theme: state.theme as Settings['theme'],
    font: params.get('font') === 'serif' ? 'serif' : 'system',
    fontSize: state.size,
    lineHeight: 1.85,
    margin: 22,
    remoteImages: true,
  })
  const save = () => {
    const mori = (window as unknown as { mori: { snapshot(): { position: unknown } } }).mori
    localStorage.setItem(key(), JSON.stringify(mori.snapshot().position))
  }
  let token = 0
  const open = () =>
    receive({
      t: 'open',
      token: ++token,
      url: `/lib/0/${state.sample.split('/').map(encodeURIComponent).join('/')}${/\.\w+$/.test(state.sample) ? '' : '.md'}`,
      position: JSON.parse(localStorage.getItem(key()) ?? 'null'),
      hash: null,
      find: params.has('find') ? { text: params.get('find')!, line: params.get('line') ?? '' } : null,
      next: '下一篇示例',
      settings: settings(),
    })
  addEventListener('scrollend', save)
  addEventListener('pagehide', save)

  if (!params.has('bare')) {
    const bar = document.createElement('div')
    bar.className = 'preview-bar'
    const select = (values: string[], current: string, change: (v: string) => void) => {
      const el = document.createElement('select')
      for (const v of values) el.add(new Option(v, v, false, v === current))
      el.onchange = () => {
        change(el.value)
        history.replaceState(null, '', '?' + new URLSearchParams({ sample: state.sample, theme: state.theme, size: String(state.size) }))
      }
      bar.append(el)
    }
    select(samples, state.sample, (v) => ((state.sample = v), open()))
    select(['white', 'paper', 'dark'], state.theme, (v) => ((state.theme = v), receive({ t: 'settings', settings: settings() })))
    select(['14', '16', '18', '20', '24'], String(state.size), (v) => ((state.size = Number(v)), receive({ t: 'settings', settings: settings() })))
    document.body.append(bar)
  }
  open()
}
