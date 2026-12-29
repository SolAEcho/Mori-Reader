import MarkdownIt from 'markdown-it'
import footnote from 'markdown-it-footnote'
import taskLists from 'markdown-it-task-lists'
import DOMPurify from 'dompurify'
import { load as parseYaml } from 'js-yaml'
import mark from 'markdown-it-mark'
import { normalize, type BlockInfo } from './anchor'
import { decorateCode } from './code'
import { buildBlockIds, buildCallouts, obsidian, targetText } from './obsidian'
import { buildPlain, buildSheet } from './plain'
import { extensionOf, isDiagram, isImage, isPlain, isSheet, resolveTargets } from './resolve'

export interface TocItem {
  id: string
  level: number
  text: string
}

export interface Rendered {
  toc: TocItem[]
  blocks: HTMLElement[]
  infos: BlockInfo[]
}

// breaks：与 Obsidian 的默认行为一致，单个换行也换行。
const md = new MarkdownIt({ html: true, linkify: true, breaks: true })
md.use(footnote).use(taskLists).use(mark).use(obsidian)
md.renderer.rules.table_open = () => '<div class="table-wrap"><table>\n'
md.renderer.rules.table_close = () => '</table></div>\n'

const purifier = DOMPurify(window)
purifier.addHook('uponSanitizeAttribute', (_node, data) => {
  // 只保留表格的对齐方式，其余内联样式会破坏主题。
  if (data.attrName === 'style') {
    const align = /^\s*text-align:\s*(left|center|right)\s*;?\s*$/.exec(data.attrValue)
    if (align) data.attrValue = `text-align:${align[1]}`
    else data.keepAttr = false
  }
})
purifier.addHook('afterSanitizeAttributes', (node) => {
  if (node.nodeName === 'INPUT') {
    if (node.getAttribute('type') !== 'checkbox') node.remove()
    else node.setAttribute('disabled', '')
  }
})

export function sanitize(html: string): string {
  return purifier.sanitize(html, {
    USE_PROFILES: { html: true, svg: true, svgFilters: true },
    FORBID_TAGS: ['style', 'form', 'button', 'select', 'textarea', 'video', 'audio', 'source', 'picture'],
    FORBID_ATTR: ['srcset', 'autofocus', 'background'],
  })
}

export function splitFrontMatter(source: string): { meta: Record<string, unknown> | null; raw: string; body: string } {
  const m = /^\uFEFF?---[ \t]*\r?\n([\s\S]*?)\r?\n---[ \t]*(?:\r?\n|$)/.exec(source)
  if (!m) return { meta: null, raw: '', body: source }
  const body = source.slice(m[0].length)
  try {
    const meta = parseYaml(m[1])
    if (meta && typeof meta === 'object' && !Array.isArray(meta)) {
      return { meta: meta as Record<string, unknown>, raw: m[1], body }
    }
    // 两条分隔线之间不是属性，按正文处理。
    return { meta: null, raw: '', body: source }
  } catch {
    return { meta: null, raw: m[1], body }
  }
}

/** 把文稿里的图片地址换成应用能提供的地址；返回 null 表示不加载。 */
export function resolveImage(src: string, base: string, allowRemote: boolean): string | null {
  if (/^data:image\//i.test(src)) return src
  if (/^(https?:)?\/\//i.test(src)) {
    const url = src.startsWith('//') ? 'https:' + src : src
    return allowRemote ? '/remote?u=' + encodeURIComponent(url) : null
  }
  if (/^[a-z][a-z0-9+.-]*:/i.test(src)) return null
  const path = src.replace(/\\/g, '/')
  try {
    return new URL(path, 'https://x' + base).pathname
  } catch {
    return null
  }
}

function frontMatterNode(meta: Record<string, unknown> | null, raw: string): HTMLElement {
  const details = document.createElement('details')
  details.className = 'front-matter'
  const summary = document.createElement('summary')
  summary.textContent = '属性'
  details.append(summary)
  if (!meta) {
    const pre = document.createElement('pre')
    pre.textContent = raw
    details.append(pre)
    return details
  }
  const list = document.createElement('dl')
  for (const [key, value] of Object.entries(meta)) {
    const dt = document.createElement('dt')
    const dd = document.createElement('dd')
    dt.textContent = key
    dd.textContent =
      value instanceof Date
        ? value.toISOString().slice(0, 10)
        : Array.isArray(value)
          ? value.map((v) => (typeof v === 'object' ? JSON.stringify(v) : String(v))).join('、')
          : value && typeof value === 'object'
            ? JSON.stringify(value)
            : String(value ?? '')
    list.append(dt, dd)
  }
  details.append(list)
  return details
}

export const slug = (text: string) => text.trim().toLowerCase().replace(/\s+/g, '-')

export interface RenderContext {
  /** 文稿自己的地址，相对路径和双链都以它为准。 */
  url: string
  allowRemote: boolean
}

const folderOf = (url: string) => url.slice(0, url.lastIndexOf('/') + 1)

function missing(text: string): HTMLElement {
  return Object.assign(document.createElement('span'), { className: 'image-missing', textContent: text })
}

/** 换成应用能提供的地址；`![说明|300](a.png)` 里的数字是显示宽度。 */
function prepareImages(root: ParentNode, base: string, allowRemote: boolean) {
  for (const img of root.querySelectorAll('img')) {
    if (img.dataset.source !== undefined) continue
    const src = img.getAttribute('src') ?? ''
    const size = /^(.*?)\|?(\d{2,4})(?:x\d{1,4})?$/.exec(img.alt)
    if (size && (img.alt.includes('|') || size[1] === '')) {
      img.alt = size[1]
      img.style.width = `${size[2]}px`
    }
    const remote = /^(https?:)?\/\//i.test(src)
    const resolved = resolveImage(src, base, allowRemote)
    img.removeAttribute('src')
    img.dataset.source = src
    const name = img.alt || src.split('/').pop() || '未知'
    const fail = () => img.replaceWith(missing(remote && !allowRemote ? `已关闭联网图片：${name}` : `图片无法显示：${name}`))
    if (resolved === null) fail()
    else {
      img.addEventListener('error', fail, { once: true })
      img.src = resolved
    }
  }
}

/** `文稿#一级#二级` 里只有最后一级用来定位。 */
const splitTarget = (target: string) => {
  const at = target.indexOf('#')
  return at < 0 ? { file: target, hash: '' } : { file: target.slice(0, at).trim(), hash: target.slice(at + 1).split('#').pop()!.trim() }
}

async function fetchText(url: string): Promise<string | null> {
  const response = await fetch(url)
  return response.ok ? response.text() : null
}

/** 按 `^标记` 找到段落。 */
export const findMark = (root: ParentNode, hash: string) =>
  [...root.querySelectorAll<HTMLElement>('[data-mark]')].find((el) => el.dataset.mark === hash.slice(1))

/** 只取某个标题下面的内容，用于 `![[文稿#标题]]`。 */
function keepSection(root: HTMLElement, hash: string) {
  if (hash.startsWith('^')) {
    const el = findMark(root, hash)
    if (el) root.replaceChildren(el)
    return
  }
  const children = [...root.children]
  const start = children.findIndex((el) => /^H[1-6]$/.test(el.tagName) && slug(el.textContent ?? '') === slug(hash))
  if (start < 0) return
  const level = children[start].tagName
  const end = children.findIndex((el, i) => i > start && /^H[1-6]$/.test(el.tagName) && el.tagName <= level)
  root.replaceChildren(...children.slice(start, end < 0 ? undefined : end))
}

async function buildEmbed(slot: HTMLElement, url: string | null, hash: string, context: RenderContext): Promise<HTMLElement> {
  const target = slot.dataset.target!
  const label = slot.dataset.label!
  if (!url) return missing(`书库里没有：${target}`)
  if (isImage(url)) {
    const img = document.createElement('img')
    const size = /^(\d{1,4})(?:x\d{1,4})?$/.exec(label)
    img.alt = size ? '' : label
    if (size) img.style.width = `${size[1]}px`
    img.dataset.source = target
    img.addEventListener('error', () => img.replaceWith(missing(`图片无法显示：${target}`)), { once: true })
    img.src = url
    return img
  }
  if (!isDiagram(url) && !/^(md|markdown)$/.test(extensionOf(url))) return missing(`不支持嵌入：${target}`)
  const source = await fetchText(url)
  if (source === null) return missing(`无法读取：${target}`)
  const box = document.createElement('div')
  if (isDiagram(url)) {
    box.className = 'diagram'
    box.append(Object.assign(document.createElement('pre'), { textContent: diagramSource(source) }))
    return box
  }
  box.className = 'embed'
  const title = Object.assign(document.createElement('a'), { className: 'embed-title', textContent: label || targetText(target), href: url + (hash ? '#' + encodeURIComponent(hash) : '') })
  const body = document.createElement('div')
  await buildContent(body, splitFrontMatter(source).body, { ...context, url }, false)
  body.querySelectorAll('.footnotes, .footnotes-sep').forEach((el) => el.remove())
  if (hash) keepSection(body, hash)
  box.append(title, body)
  return box
}

/** 有些 .mmd 文件把内容包在代码围栏里。 */
export const diagramSource = (source: string) => /^\s*```+\s*mermaid[^\n]*\n([\s\S]*?)\n```+\s*$/.exec(source)?.[1] ?? source.replace(/^\uFEFF/, '')

async function buildLinks(root: HTMLElement, context: RenderContext, expand: boolean) {
  const slots = [...root.querySelectorAll<HTMLElement>('.embed-slot[data-target]')]
  const links = [...root.querySelectorAll<HTMLElement>('a.wikilink[data-target]')]
  if (!slots.length && !links.length) return
  const found = await resolveTargets(context.url, [...slots, ...links].map((el) => splitTarget(el.dataset.target!).file))
  for (const link of links) {
    const { file, hash } = splitTarget(link.dataset.target!)
    const url = file ? found.get(file) : ''
    if (url == null) link.classList.add('unresolved')
    else link.setAttribute('href', url + (hash ? '#' + encodeURIComponent(hash) : ''))
  }
  await Promise.all(
    slots.map(async (slot) => {
      const { file, hash } = splitTarget(slot.dataset.target!)
      const url = found.get(file) ?? null
      let el: HTMLElement
      if (url && (isPlain(url) || isSheet(url) || (!expand && !isImage(url)))) {
        // 嵌入只展开一层，更深的显示为链接；纯文本和表格文件也只给链接。
        el = Object.assign(document.createElement('a'), { className: 'wikilink', textContent: slot.dataset.label || targetText(slot.dataset.target!), href: url })
      } else el = await buildEmbed(slot, url, hash, context)
      const parent = slot.parentElement!
      // div 不能放在 p 里；独占一段时直接替换整段。
      if (el.tagName === 'DIV' && parent.tagName === 'P' && parent.childNodes.length === 1) parent.replaceWith(el)
      else slot.replaceWith(el)
    }),
  )
}

async function buildMath(root: ParentNode) {
  const nodes = [...root.querySelectorAll<HTMLElement>('.math')]
  if (!nodes.length) return
  const [{ default: katex }] = await Promise.all([import('katex'), import('katex/dist/katex.min.css')])
  for (const el of nodes) {
    const tex = el.textContent ?? ''
    el.dataset.source = tex
    katex.render(tex, el, { displayMode: el.classList.contains('math-display'), throwOnError: false, errorColor: 'var(--danger)', trust: false, strict: 'ignore' })
  }
}

async function buildContent(root: HTMLElement, body: string, context: RenderContext, expand: boolean) {
  root.innerHTML = sanitize(md.render(body))
  buildCallouts(root)
  buildBlockIds(root)
  prepareImages(root, folderOf(context.url), context.allowRemote)
  await buildLinks(root, context, expand)
}

/** 纯文本和表格文件：没有目录，也不解析任何标记。 */
function renderFile(target: HTMLElement, source: string, url: string): Rendered {
  if (isSheet(url)) {
    const { nodes, rows } = buildSheet(source, extensionOf(url) === 'tsv')
    target.replaceChildren(...nodes)
    // 按行定位；整张表算一块的话，长表格的位置不够准。
    const blocks = rows.length ? rows : nodes
    blocks.forEach((el, i) => (el.dataset.block = String(i)))
    return { toc: [], blocks, infos: blocks.map((el) => ({ text: normalize([...el.children].map((c) => c.textContent).join(' ')), headings: [] })) }
  }
  target.replaceChildren(...buildPlain(source))
  return { toc: [], ...collectBlocks(target) }
}

export async function renderInto(target: HTMLElement, source: string, context: RenderContext): Promise<Rendered> {
  if (isSheet(context.url) || isPlain(context.url)) return renderFile(target, source, context.url)
  const { meta, raw, body } = splitFrontMatter(source)
  // 先在页面外准备好，避免读者看到半成品。
  const draft = document.createElement('div')
  await buildContent(draft, body, context, true)
  await buildMath(draft)
  if (meta ? Object.keys(meta).length : raw) draft.prepend(frontMatterNode(meta, raw))

  const toc: TocItem[] = []
  draft.querySelectorAll<HTMLElement>('h1,h2,h3,h4,h5,h6').forEach((h, i) => {
    if (h.closest('.embed')) return
    h.id = `h-${i}`
    toc.push({ id: h.id, level: Number(h.tagName[1]), text: h.textContent?.trim() ?? '' })
  })

  const { blocks, infos } = collectBlocks(draft)
  // 工具按钮在记下段落文字之后再加，不影响定位。
  decorateCode(draft)
  target.replaceChildren(...draft.childNodes)
  return { toc, blocks, infos }
}

/** 顶层元素各算一块；列表按条目拆开，长列表也能准确定位。 */
export function collectBlocks(target: HTMLElement): { blocks: HTMLElement[]; infos: BlockInfo[] } {
  const blocks: HTMLElement[] = []
  const infos: BlockInfo[] = []
  let path: { level: number; text: string }[] = []
  const add = (el: HTMLElement) => {
    const h = /^H([1-6])$/.exec(el.tagName)
    if (h) {
      const level = Number(h[1])
      path = [...path.filter((p) => p.level < level), { level, text: normalize(el.textContent ?? '') }]
    }
    const text = normalize(el.textContent ?? '')
    const img = text ? null : el.querySelector('img')
    el.dataset.block = String(blocks.length)
    blocks.push(el)
    infos.push({ text: text || (img ? '[图片]' + normalize(img.dataset.source ?? '') : ''), headings: path.map((p) => p.text) })
  }
  for (const child of target.children) {
    if (child.tagName === 'UL' || child.tagName === 'OL') for (const li of child.children) add(li as HTMLElement)
    else add(child as HTMLElement)
  }
  return { blocks, infos }
}
