import type { MarkdownIt } from 'markdown-it'

type InlineRule = Parameters<MarkdownIt['inline']['ruler']['push']>[1]
type BlockRule = Parameters<MarkdownIt['block']['ruler']['before']>[2]

/** `[[目标#标题|别名]]` 与 `![[目标|300]]`。先输出占位元素，解析出真实路径后再替换。 */
const wikilink: InlineRule = (state, silent) => {
  const embed = state.src[state.pos] === '!'
  const m = /^!?\[\[([^[\]\n]+)\]\]/.exec(state.src.slice(state.pos, state.pos + 2000))
  if (!m) return false
  if (!silent) {
    const [target, ...rest] = m[1].split('|')
    const token = state.push('wikilink', embed ? 'span' : 'a', 0)
    token.meta = { embed, target: target.trim(), label: rest.join('|').trim() }
  }
  state.pos += m[0].length
  return true
}

/** `#标签`：前面必须是空白或行首，且不能全是数字。 */
const tag: InlineRule = (state, silent) => {
  if (state.src[state.pos] !== '#') return false
  if (state.pos > 0 && !/[\s(（，。、；：]/.test(state.src[state.pos - 1])) return false
  const m = /^#([\p{L}\p{N}_/-]+)/u.exec(state.src.slice(state.pos, state.pos + 200))
  if (!m || /^\d+$/.test(m[1])) return false
  if (!silent) state.push('tag', 'span', 0).content = m[0]
  state.pos += m[0].length
  return true
}

/** `%%注释%%` 不显示。没有写结尾时按普通文字处理，避免吞掉正文。 */
const comment: InlineRule = (state, silent) => {
  if (!state.src.startsWith('%%', state.pos)) return false
  const end = state.src.indexOf('%%', state.pos + 2)
  if (end < 0) return false
  if (!silent) state.push('comment', '', 0)
  state.pos = end + 2
  return true
}

const commentBlock: BlockRule = (state, start, endLine, silent) => {
  const text = (line: number) => state.src.slice(state.bMarks[line] + state.tShift[line], state.eMarks[line])
  const first = text(start)
  // 同一行内就结束的交给行内规则。
  if (!first.startsWith('%%') || first.indexOf('%%', 2) >= 0) return false
  for (let line = start + 1; line < endLine; line++) {
    if (!text(line).trimEnd().endsWith('%%')) continue
    if (!silent) state.line = line + 1
    return true
  }
  return false
}

/** `${name}` 是代码里的占位符，不是公式。`${}^{14}C$` 这种写法仍算公式。 */
const PLACEHOLDER = /\$\{[A-Za-z_][^{}\\^$]*\}(?![\^_])/y
const isPlaceholder = (src: string, at: number) => {
  PLACEHOLDER.lastIndex = at
  return PLACEHOLDER.test(src)
}

/** `$行内$`：开头后、结尾前不能是空白，结尾后不能紧跟数字，避免把价格当成公式。 */
const mathInline: InlineRule = (state, silent) => {
  if (state.src[state.pos] !== '$') return false
  const display = state.src[state.pos + 1] === '$'
  const open = state.pos + (display ? 2 : 1)
  const mark = display ? '$$' : '$'
  if (!display && (/^\s?$/.test(state.src[open] ?? '') || isPlaceholder(state.src, state.pos))) return false
  let close = open
  while ((close = state.src.indexOf(mark, close)) >= 0) {
    let slashes = 0
    while (state.src[close - 1 - slashes] === '\\') slashes++
    if (slashes % 2 === 0 && (display || !isPlaceholder(state.src, close))) break
    close++
  }
  if (close < 0 || close === open) return false
  if (!display && (/\s/.test(state.src[close - 1]) || /\d/.test(state.src[close + 1] ?? ''))) return false
  if (!silent) {
    const token = state.push(display ? 'math_display' : 'math_inline', 'span', 0)
    token.content = state.src.slice(open, close)
  }
  state.pos = close + mark.length
  return true
}

const mathBlock: BlockRule = (state, start, endLine, silent) => {
  const text = (line: number) => state.src.slice(state.bMarks[line] + state.tShift[line], state.eMarks[line])
  const first = text(start)
  if (!first.startsWith('$$')) return false
  let line = start
  let content: string
  const inline = first.slice(2).trimEnd()
  if (inline.length > 2 && inline.endsWith('$$')) content = inline.slice(0, -2)
  else {
    if (inline.includes('$$')) return false
    const lines = [inline]
    for (line = start + 1; ; line++) {
      if (line >= endLine) return false
      const s = text(line).trimEnd()
      if (s.endsWith('$$')) {
        lines.push(s.slice(0, -2))
        break
      }
      lines.push(s)
    }
    content = lines.join('\n')
  }
  if (silent) return true
  const token = state.push('math_block', 'div', 0)
  token.block = true
  token.content = content
  token.map = [start, line + 1]
  state.line = line + 1
  return true
}

/** 双链没有别名时显示的文字。段落标记对读者没有意义，不显示。 */
export const targetText = (target: string) => target.replace(/(.)#\^.*$/, '$1').replace(/^#\^?/, '').replace(/#/g, ' › ')

export function obsidian(md: MarkdownIt) {
  const escape = md.utils.escapeHtml
  const before = { alt: ['paragraph', 'reference', 'blockquote', 'list'] }
  md.inline.ruler.before('link', 'wikilink', wikilink)
  md.inline.ruler.before('emphasis', 'tag', tag)
  md.inline.ruler.before('emphasis', 'comment', comment)
  md.inline.ruler.before('escape', 'math', mathInline)
  md.block.ruler.before('fence', 'comment', commentBlock, before)
  md.block.ruler.before('fence', 'math', mathBlock, before)

  const r = md.renderer.rules
  r.wikilink = (tokens, i) => {
    const { embed, target, label } = tokens[i].meta as { embed: boolean; target: string; label: string }
    const data = `data-target="${escape(target)}" data-label="${escape(label)}"`
    return embed
      ? `<span class="embed-slot" ${data}></span>`
      : `<a class="wikilink" ${data}>${escape(label || targetText(target))}</a>`
  }
  r.tag = (tokens, i) => `<span class="tag">${escape(tokens[i].content)}</span>`
  r.comment = () => ''
  // 源码放在文字里而不是属性里：过滤器会删掉含有 --> 之类内容的属性。
  r.math_inline = (tokens, i) => `<span class="math">${escape(tokens[i].content)}</span>`
  r.math_display = (tokens, i) => `<span class="math math-display">${escape(tokens[i].content)}</span>`
  r.math_block = (tokens, i) => `<div class="math math-display">${escape(tokens[i].content)}</div>\n`
  r.fence = (tokens, i) => {
    const lang = md.utils.unescapeAll(tokens[i].info).trim().split(/\s+/)[0]
    const code = escape(tokens[i].content)
    if (/^mermaid$/i.test(lang)) return `<div class="diagram"><pre>${code}</pre></div>\n`
    return `<div class="code-block" data-lang="${escape(lang)}"><pre><code>${code}</code></pre></div>\n`
  }
  r.code_block = (tokens, i) => `<div class="code-block" data-lang=""><pre><code>${escape(tokens[i].content)}</code></pre></div>\n`
}

const CALLOUTS: Record<string, [title: string, tone: string]> = {
  note: ['备注', 'info'], info: ['信息', 'info'], todo: ['待办', 'info'],
  abstract: ['摘要', 'accent'], summary: ['摘要', 'accent'], tldr: ['摘要', 'accent'],
  tip: ['提示', 'accent'], hint: ['提示', 'accent'], important: ['重要', 'accent'],
  success: ['完成', 'accent'], check: ['完成', 'accent'], done: ['完成', 'accent'],
  question: ['问题', 'warn'], help: ['问题', 'warn'], faq: ['问题', 'warn'],
  warning: ['注意', 'warn'], caution: ['注意', 'warn'], attention: ['注意', 'warn'],
  failure: ['失败', 'danger'], fail: ['失败', 'danger'], missing: ['缺失', 'danger'],
  danger: ['危险', 'danger'], error: ['错误', 'danger'], bug: ['缺陷', 'danger'],
  example: ['示例', 'muted'], quote: ['引用', 'muted'], cite: ['引用', 'muted'],
}

/** 把 `> [!note]- 标题` 形式的引用变成提示块；带 + 或 - 的可以折叠。 */
export function buildCallouts(root: ParentNode) {
  for (const quote of [...root.querySelectorAll('blockquote')]) {
    const p = quote.firstElementChild
    const head = p?.tagName === 'P' ? p.firstChild : null
    const m = head?.nodeType === Node.TEXT_NODE ? /^\s*\[!([\w-]+)\]([+-]?)[ \t]*/.exec(head.nodeValue ?? '') : null
    if (!p || !head || !m) continue
    const kind = m[1].toLowerCase()
    const [name, tone] = CALLOUTS[kind] ?? [m[1], 'info']
    head.nodeValue = head.nodeValue!.slice(m[0].length)

    const title = document.createElement(m[2] ? 'summary' : 'div')
    title.className = 'callout-title'
    while (p.firstChild && p.firstChild.nodeName !== 'BR') title.append(p.firstChild)
    p.firstChild?.remove()
    if (!title.textContent?.trim() && !title.children.length) title.textContent = name
    if (!p.textContent?.trim() && !p.children.length) p.remove()

    const box = document.createElement(m[2] ? 'details' : 'div')
    if (m[2] === '+') box.setAttribute('open', '')
    box.className = 'callout'
    box.dataset.tone = tone
    box.append(title, ...quote.childNodes)
    quote.replaceWith(box)
  }
}

/** 段落末尾的 `^标记` 是给双链用的，不显示。 */
export function buildBlockIds(root: ParentNode) {
  for (const el of root.querySelectorAll<HTMLElement>('p,li')) {
    const last = el.lastChild
    if (last?.nodeType !== Node.TEXT_NODE) continue
    const m = /(?:^|\s)\^([\w-]+)\s*$/.exec(last.nodeValue ?? '')
    if (!m) continue
    last.nodeValue = last.nodeValue!.slice(0, m.index)
    el.dataset.mark = m[1]
  }
}
