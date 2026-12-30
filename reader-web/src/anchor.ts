/** 阅读位置：记住"读到哪一段"，而不是滚动了多少像素。 */
export interface Position {
  v: 1
  block: number
  /** 视口顶端落在该块内的比例，0 到 1。 */
  ratio: number
  text: string
  /** 所在标题路径，由外到内。 */
  headings: string[]
  percent: number
}

export interface BlockInfo {
  text: string
  headings: string[]
}

export interface Located {
  block: number
  ratio: number
  by: 'exact' | 'text' | 'heading' | 'percent'
}

export const TEXT_LENGTH = 64

export const normalize = (text: string) => text.replace(/\s+/g, ' ').trim().slice(0, TEXT_LENGTH)

/** 依次尝试：原序号、相同文字、最近的标题、百分比。 */
export function locate(blocks: BlockInfo[], pos: Position): Located | null {
  if (blocks.length === 0) return null

  if (blocks[pos.block]?.text === pos.text) return { block: pos.block, ratio: pos.ratio, by: 'exact' }

  if (pos.text) {
    // 文字重复时，先选标题路径一致的，再选序号最近的。
    const key = pos.headings.join('\n')
    const cost = (i: number) => (blocks[i].headings.join('\n') === key ? 0 : blocks.length) + Math.abs(i - pos.block)
    let best = -1
    blocks.forEach((b, i) => {
      if (b.text === pos.text && (best < 0 || cost(i) < cost(best))) best = i
    })
    if (best >= 0) return { block: best, ratio: pos.ratio, by: 'text' }
  }

  // 从最内层标题往外找；先要求整条路径一致，再放宽到只看标题文字。
  for (let depth = pos.headings.length; depth > 0; depth--) {
    const path = pos.headings.slice(0, depth)
    const full = blocks.findIndex((b) => path.length === b.headings.length && path.every((h, i) => b.headings[i] === h))
    if (full >= 0) return { block: full, ratio: 0, by: 'heading' }
    const last = path[depth - 1]
    const loose = blocks.findIndex((b) => b.headings.at(-1) === last)
    if (loose >= 0) return { block: loose, ratio: 0, by: 'heading' }
  }

  return { block: Math.min(blocks.length - 1, Math.floor(pos.percent * blocks.length)), ratio: 0, by: 'percent' }
}

export function parsePosition(value: unknown): Position | null {
  const p = value as Position | null
  if (!p || p.v !== 1 || !Number.isInteger(p.block) || !Array.isArray(p.headings)) return null
  return p
}
