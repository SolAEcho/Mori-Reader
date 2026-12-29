const BLOCK = 'p,li,td,th,h1,h2,h3,h4,h5,h6,pre,dt,dd,summary,blockquote,div'

const clean = (text: string) => text.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '')

/** 两段文字的相近程度：前者的相邻两字有多少出现在后者里。原文带有标记符号，所以不能直接比较。 */
export function likeness(wanted: string, text: string): number {
  const a = clean(wanted)
  const b = clean(text)
  if (a.length < 2) return b.includes(a) ? 1 : 0
  let hit = 0
  for (let i = 0; i < a.length - 1; i++) if (b.includes(a.slice(i, i + 2))) hit++
  return hit / (a.length - 1)
}

/**
 * 在正文里找搜索结果对应的那一处。[text] 是搜索词，[line] 是它在原文里所在的一行，
 * 搜索词出现多次时靠这一行分辨。
 */
export function findText(root: HTMLElement, text: string, line: string): Range | null {
  const nodes: { node: Text; start: number }[] = []
  let all = ''
  let block: Element | null = null
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
  while (walker.nextNode()) {
    const node = walker.currentNode as Text
    if (node.parentElement!.closest('svg,.katex,.code-bar')) continue
    const own = node.parentElement!.closest(BLOCK)
    if (own !== block) all += '\n'
    block = own
    nodes.push({ node, start: all.length })
    all += node.data
  }
  // 少数字符转小写后长度会变，那时位置对不上，只好区分大小写。
  const lower = all.toLowerCase()
  const [where, what] = lower.length === all.length ? [lower, text.toLowerCase()] : [all, text]
  let best = -1
  let score = -1
  for (let at = where.indexOf(what), n = 0; at >= 0 && n < 3000; at = where.indexOf(what, at + what.length), n++) {
    const from = Math.max(all.lastIndexOf('\n', at) + 1, at - line.length)
    const end = all.indexOf('\n', at + what.length)
    const s = likeness(line, all.slice(from, Math.min(end < 0 ? all.length : end, at + what.length + line.length)))
    if (s > score) [best, score] = [at, s]
    if (s === 1) break
  }
  if (best < 0 || !what) return null
  const point = (at: number) => {
    let i = nodes.length - 1
    while (nodes[i].start > at) i--
    return [nodes[i].node, Math.min(at - nodes[i].start, nodes[i].node.length)] as const
  }
  const range = document.createRange()
  range.setStart(...point(best))
  range.setEnd(...point(best + what.length - 1))
  range.setEnd(range.endContainer, range.endOffset + 1)
  return range
}

/** 标出找到的文字，并展开它所在的折叠块。跨越多个节点时只标第一段。 */
export function markFound(range: Range): HTMLElement {
  const node = range.startContainer as Text
  for (let el = node.parentElement?.closest('details'); el; el = el.parentElement?.closest('details')) el.open = true
  if (range.endContainer !== node) range.setEnd(node, node.length)
  const mark = document.createElement('span')
  mark.className = 'found'
  range.surroundContents(mark)
  return mark
}
