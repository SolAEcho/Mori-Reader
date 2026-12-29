import MarkdownIt from 'markdown-it'
import footnote from 'markdown-it-footnote'
import taskLists from 'markdown-it-task-lists'
import DOMPurify from 'dompurify'
import { load as parseYaml } from 'js-yaml'
import { normalize, type BlockInfo } from './anchor'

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
md.use(footnote).use(taskLists)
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

export function renderInto(target: HTMLElement, source: string, base: string, allowRemote: boolean): Rendered {
  const { meta, raw, body } = splitFrontMatter(source)
  target.innerHTML = sanitize(md.render(body))
  if (meta ? Object.keys(meta).length : raw) target.prepend(frontMatterNode(meta, raw))

  for (const img of target.querySelectorAll('img')) {
    const src = img.getAttribute('src') ?? ''
    const resolved = resolveImage(src, base, allowRemote)
    img.removeAttribute('src')
    img.dataset.source = src
    const fail = () => {
      const box = document.createElement('span')
      box.className = 'image-missing'
      box.textContent = `图片无法显示：${img.alt || src.split('/').pop() || '未知'}`
      img.replaceWith(box)
    }
    if (resolved === null) fail()
    else {
      img.addEventListener('error', fail, { once: true })
      img.src = resolved
    }
  }

  const toc: TocItem[] = []
  target.querySelectorAll<HTMLElement>('h1,h2,h3,h4,h5,h6').forEach((h, i) => {
    h.id = `h-${i}`
    toc.push({ id: h.id, level: Number(h.tagName[1]), text: h.textContent?.trim() ?? '' })
  })

  const { blocks, infos } = collectBlocks(target)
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
