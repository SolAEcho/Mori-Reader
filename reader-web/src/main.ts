import { hasNative, listen, send, type Incoming, type OpenMessage, type Settings } from './bridge'
import { parsePosition } from './anchor'
import { highlightCode } from './code'
import { drawDiagram, errorText, redrawDiagrams, watchDiagrams } from './diagrams'
import { findText, markFound } from './find'
import { diagramSource, findMark, renderInto, slug } from './render'
import { isDiagram, isImage } from './resolve'
import { BAR, Scroller } from './scroller'
import { layoutMath, layoutTables } from './tables'
import { parseView, Viewer, type ViewerOptions, type ViewPosition } from './viewer'

const article = document.getElementById('article')!
const footer = document.getElementById('footer')!
let token = 0
let currentUrl = '/'
let theme = ''

const viewer = new Viewer()
const scroller = new Scroller(article, {
  position: (p) => send({ t: 'position', token, position: p, percent: p.percent }),
  finished: () => send({ t: 'finished', token }),
})
/** 当前文稿整篇就是一张图时，换主题后用它重画。 */
let redrawPage: (() => void) | null = null

function applySettings(s: Settings) {
  if (!viewer.isOpen || viewer.isModal) scroller.hold()
  const root = document.documentElement
  root.style.setProperty('--font-size', `${s.fontSize}px`)
  root.style.setProperty('--line-height', String(s.lineHeight))
  root.style.setProperty('--bar', `${BAR}px`)
  root.style.setProperty('--margin', `${s.margin}px`)
  const changed = theme !== '' && theme !== s.theme
  root.dataset.theme = theme = s.theme
  // 字体文件按字分成一百多份，浏览器只取用到的。
  if (s.font === 'serif') void import('@fontsource-variable/noto-serif-sc/index.css')
  root.dataset.font = s.font
  layoutTables(article)
  layoutMath(article)
  if (changed) {
    redrawDiagrams(article)
    redrawPage?.()
  }
}

function goto(target: string) {
  let id = target
  try {
    id = decodeURIComponent(target)
  } catch {
    // 不是编码过的文字，按原样查找。
  }
  const byId = document.getElementById(id)
  const el = id.startsWith('^')
    ? findMark(article, id)
    : byId && article.contains(byId)
      ? byId
      : [...article.querySelectorAll<HTMLElement>('h1,h2,h3,h4,h5,h6')].find((h) => slug(h.textContent ?? '') === slug(id))
  if (el) scroller.scrollToElement(el)
}

function showImage(src: string): Promise<{ item: HTMLImageElement; size: { width: number; height: number } }> {
  const item = new Image()
  item.src = src
  return item.decode().then(() => {
    // 没写尺寸的 SVG 量不出大小，按常见的 300 × 150 处理。
    const size = { width: item.naturalWidth || 300, height: item.naturalHeight || 150 }
    item.style.width = `${size.width}px`
    item.style.height = `${size.height}px`
    return { item, size }
  })
}

const bitmap = (src: string) => !/\.svg$/i.test(src.split('?')[0])

/** 图表和图片文稿：直接占满屏幕，记住缩放比例和位置。 */
async function openPage(message: OpenMessage) {
  const mine = message.token
  article.replaceChildren()
  let source = ''
  let at: ViewPosition | null = parseView(message.position)
  if (isDiagram(message.url)) source = diagramSource(await load(message.url))
  const show = async () => {
    if (viewer.isOpen) at = viewer.position()
    const page: ViewerOptions['page'] = {
      position: at,
      changed: (p) => send({ t: 'position', token, position: p, percent: 0 }),
      tapped: () => send({ t: 'tap' }),
    }
    if (source) {
      const { svg, width, height } = await drawDiagram(source)
      const item = document.createElement('div')
      item.style.width = `${width}px`
      item.style.height = `${height}px`
      item.append(svg)
      if (mine === token) viewer.open(item, { start: 'fit', page }, { width, height })
    } else {
      const { item, size } = await showImage(message.url)
      if (mine === token) viewer.open(item, { start: 'fit', bitmap: bitmap(message.url), page }, size)
    }
  }
  try {
    await show()
    if (source) redrawPage = () => void show().catch(() => undefined)
  } catch (error) {
    if (mine !== token) return
    if (!source) throw new Error('图片无法显示')
    const note = Object.assign(document.createElement('div'), { className: 'diagram-error', textContent: '图表有语法错误，下面是源码\n' + errorText(error) })
    const pre = Object.assign(document.createElement('pre'), { textContent: source })
    article.replaceChildren(note, pre)
    renderFooter(message.next)
  }
}

async function load(url: string): Promise<string> {
  const response = await fetch(url)
  if (response.ok) return response.text()
  throw new Error(response.status === 404 ? '文件不存在或已被移走' : response.status === 413 ? '文件太大，无法打开' : `读取失败（${response.status}）`)
}

async function open(message: OpenMessage) {
  const mine = (token = message.token)
  viewer.close()
  redrawPage = null
  currentUrl = message.url
  applySettings(message.settings)
  footer.hidden = true
  try {
    if (isDiagram(message.url) || isImage(message.url)) {
      await openPage(message)
      if (mine === token) send({ t: 'opened', token, percent: 0, toc: [], view: viewer.isOpen })
      return
    }
    const source = await load(message.url)
    if (mine !== token) return
    const { toc, blocks, infos } = await renderInto(article, source, { url: message.url, allowRemote: message.settings.remoteImages })
    if (mine !== token) return
    layoutTables(article)
    layoutMath(article)
    renderFooter(message.next)
    const { find } = message
    const reveal = () => {
      const range = find && findText(article, find.text, find.line)
      return range ? markFound(range) : null
    }
    const found = reveal()
    scroller.load(blocks, infos, message.hash || found ? null : parsePosition(message.position))
    if (message.hash) goto(message.hash)
    if (found) scroller.scrollToElement(found, innerHeight * 0.3)
    watchDiagrams(article)
    send({ t: 'opened', token, percent: scroller.percent(), toc, view: false })
    void highlightCode(article, () => mine !== token).then(() => {
      // 代码着色会重建节点，标记要补回来。
      if (found && !found.isConnected && mine === token) reveal()
    })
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

function openModal(item: HTMLElement, options: ViewerOptions, size?: { width: number; height: number }) {
  viewer.open(item, { ...options, closed: () => send({ t: 'viewer', open: false }) }, size)
  send({ t: 'viewer', open: true })
}

/** 点了正文里的嵌入块：放进查看器。返回 false 表示点的不是嵌入块。 */
function openEmbedded(el: Element): boolean {
  const image = el.closest('img')
  if (image) {
    if (!image.complete || !image.currentSrc) return true
    void showImage(image.src).then(({ item, size }) => openModal(item, { start: 'fit', bitmap: bitmap(image.src) }, size), () => undefined)
    return true
  }
  const diagram = el.closest<HTMLElement>('.diagram[data-state="done"]')
  if (diagram) {
    const svg = diagram.querySelector(':scope > svg')!
    const item = document.createElement('div')
    const [width, height] = [Number(svg.getAttribute('width')), Number(svg.getAttribute('height'))]
    item.style.width = `${width}px`
    item.style.height = `${height}px`
    item.append(svg.cloneNode(true))
    openModal(item, { start: 'fit' }, { width, height })
    return true
  }
  const block = el.closest('.table-wrap table, .code-block pre, .math-display')
  if (!block || !article.contains(block)) return false
  const item = document.createElement('div')
  item.className = 'viewer-text'
  item.append(block.cloneNode(true))
  openModal(item, { start: 'read' })
  return true
}

document.addEventListener('click', (event) => {
  const el = event.target as Element
  const link = el.closest('a')
  if (link) {
    event.preventDefault()
    const href = link.getAttribute('href')
    if (href === null) return
    if (href.startsWith('#')) return goto(href.slice(1))
    const url = new URL(href, new URL(currentUrl, location.origin))
    if (url.origin === location.origin) {
      if (isImage(url.pathname)) {
        void showImage(url.pathname).then(({ item, size }) => openModal(item, { start: 'fit', bitmap: bitmap(url.pathname) }, size), () => undefined)
      } else send({ t: 'doc', path: decodeURIComponent(url.pathname), hash: decodeURIComponent(url.hash.slice(1)) })
    } else if (/^(https?|mailto|tel):$/.test(url.protocol)) send({ t: 'external', url: url.href })
    return
  }
  if (el.closest('button,summary,input') || getSelection()?.toString()) return
  if (openEmbedded(el)) return
  send({ t: 'tap' })
})

let width = innerWidth
addEventListener('resize', () => {
  if (innerWidth === width) return
  width = innerWidth
  layoutTables(article)
  layoutMath(article)
})

function receive(message: Incoming) {
  if (message.t === 'open') void open(message)
  else if (message.t === 'settings') applySettings(message.settings)
  else if (message.t === 'closeViewer') viewer.isModal && viewer.close()
  else if (message.t === 'view') viewer.isOpen && viewer[message.act]()
  else if (message.t === 'page') viewer.isOpen || scroller.turn(message.direction)
  else goto(message.id)
}

listen(receive)
// 原生在离开页面前调用，取走还没来得及上报的位置。
const snapshot = () => ({ token, position: viewer.isOpen && !viewer.isModal ? viewer.position() : scroller.snapshot() })
Object.assign(window, { mori: { receive, snapshot } })

if (import.meta.env.DEV && !hasNative) void import('./preview').then((m) => m.start(receive))
else send({ t: 'ready' })
