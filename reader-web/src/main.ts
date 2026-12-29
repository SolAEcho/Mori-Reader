import { hasNative, listen, send, type Incoming, type OpenMessage, type Settings } from './bridge'
import { parsePosition } from './anchor'
import { renderInto, slug } from './render'
import { Scroller } from './scroller'

const article = document.getElementById('article')!
const footer = document.getElementById('footer')!
let token = 0

const scroller = new Scroller(article, {
  position: (p) => send({ t: 'position', token, position: p, percent: p.percent }),
  finished: () => send({ t: 'finished', token }),
})

function applySettings(s: Settings) {
  scroller.hold()
  const root = document.documentElement
  root.dataset.theme = s.theme
  root.style.setProperty('--font-size', `${s.fontSize}px`)
  root.style.setProperty('--line-height', String(s.lineHeight))
  root.style.setProperty('--margin', `${s.margin}px`)
}

function goto(target: string) {
  const id = decodeURIComponent(target)
  const byId = document.getElementById(id)
  const el =
    byId && article.contains(byId)
      ? byId
      : [...article.querySelectorAll<HTMLElement>('h1,h2,h3,h4,h5,h6')].find((h) => slug(h.textContent ?? '') === slug(id))
  if (el) scroller.scrollToElement(el)
}

async function open(message: OpenMessage) {
  const mine = (token = message.token)
  applySettings(message.settings)
  footer.hidden = true
  try {
    const response = await fetch(message.url)
    if (!response.ok) throw new Error(response.status === 404 ? '文件不存在或已被移走' : `读取失败（${response.status}）`)
    let source = await response.text()
    // 图表渲染在第 2 步加入，目前先显示源码。
    if (/\.(mmd|mermaid)$/i.test(message.url)) source = '````mermaid\n' + source + '\n````'
    if (mine !== token) return
    const base = message.url.slice(0, message.url.lastIndexOf('/') + 1)
    const { toc, blocks, infos } = renderInto(article, source, base, message.settings.remoteImages)
    renderFooter(message.next)
    scroller.load(blocks, infos, message.hash ? null : parsePosition(message.position))
    if (message.hash) goto(message.hash)
    send({ t: 'opened', token, percent: scroller.percent(), toc })
    const images = [...article.querySelectorAll('img')]
    await Promise.allSettled(images.map((i) => i.decode()))
    if (mine === token) scroller.imagesSettled()
  } catch (error) {
    if (mine !== token) return
    const text = error instanceof Error ? error.message : String(error)
    article.replaceChildren(Object.assign(document.createElement('p'), { className: 'load-error', textContent: text }))
    send({ t: 'error', token, message: text })
  }
}

function renderFooter(next: string | null) {
  footer.replaceChildren()
  footer.hidden = false
  if (!next) {
    footer.append(Object.assign(document.createElement('p'), { textContent: '已经是最后一篇' }))
    return
  }
  const button = document.createElement('button')
  button.append(
    Object.assign(document.createElement('small'), { textContent: '下一篇' }),
    Object.assign(document.createElement('span'), { textContent: next }),
  )
  button.addEventListener('click', () => send({ t: 'next' }))
  footer.append(button)
}

document.addEventListener('click', (event) => {
  const el = event.target as Element
  const link = el.closest('a')
  if (link) {
    event.preventDefault()
    const href = link.getAttribute('href') ?? ''
    if (href.startsWith('#')) return goto(href.slice(1))
    const url = new URL(href, new URL(currentUrl, location.origin))
    if (url.origin === location.origin) send({ t: 'doc', path: decodeURIComponent(url.pathname), hash: decodeURIComponent(url.hash.slice(1)) })
    else if (/^(https?|mailto|tel):$/.test(url.protocol)) send({ t: 'external', url: url.href })
    return
  }
  if (el.closest('button,summary,input') || getSelection()?.toString()) return
  send({ t: 'tap' })
})

let currentUrl = '/'
function receive(message: Incoming) {
  if (message.t === 'open') {
    currentUrl = message.url
    void open(message)
  } else if (message.t === 'settings') applySettings(message.settings)
  else goto(message.id)
}

listen(receive)
// 原生在离开页面前调用，取走还没来得及上报的位置。
Object.assign(window, { mori: { receive, snapshot: () => ({ token, position: scroller.snapshot() }) } })

if (import.meta.env.DEV && !hasNative) void import('./preview').then((m) => m.start(receive))
else send({ t: 'ready' })
