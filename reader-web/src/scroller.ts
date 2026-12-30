import { locate, type BlockInfo, type Position } from './anchor'

/** 标题栏的高度。它盖在正文上，所以阅读位置从它的下沿算起，重新打开时第一行不会被挡住。 */
export const BAR = 52

/**
 * 维护阅读位置。恢复位置后处于"钉住"状态：图片加载、字号变化、横竖屏切换
 * 引起的高度变化都会重新对齐，直到用户自己开始滚动。
 */
export class Scroller {
  private blocks: HTMLElement[] = []
  private infos: BlockInfo[] = []
  private pinned: Position | null = null
  private last: Position | null = null
  private timer = 0
  private finished = false
  private userMoved = false
  private article: HTMLElement
  private events: { position: (p: Position) => void; finished: () => void }

  constructor(article: HTMLElement, events: { position: (p: Position) => void; finished: () => void }) {
    this.article = article
    this.events = events
    new ResizeObserver(() => this.realign()).observe(article)
    addEventListener('resize', () => this.realign())
    addEventListener('scroll', () => this.onScroll(), { passive: true })
    for (const type of ['touchmove', 'wheel', 'keydown', 'mousedown']) {
      addEventListener(type, () => this.unpin(), { passive: true })
    }
  }

  load(blocks: HTMLElement[], infos: BlockInfo[], position: Position | null) {
    this.blocks = blocks
    this.infos = infos
    this.finished = false
    this.userMoved = false
    this.last = position
    this.pinned = position
    if (position) this.realign()
    else scrollTo(0, 0)
    this.checkFinished()
  }

  /** 排版即将改变（字号、主题）时调用，改变后仍停在同一段。 */
  hold() {
    this.pinned ??= this.last ?? this.measure()
  }

  /** [above] 是元素上方留出的距离。 */
  scrollToElement(el: HTMLElement, above = BAR + 8) {
    this.pinned = null
    this.userMoved = true
    scrollTo(0, el.getBoundingClientRect().top + scrollY - above)
  }

  /** 翻一屏，留两三行重叠，方便接着读。 */
  turn(direction: 1 | -1) {
    this.unpin()
    const line = parseFloat(getComputedStyle(document.body).lineHeight) || 30
    const smooth = !matchMedia('(prefers-reduced-motion: reduce)').matches
    scrollBy({ top: direction * Math.max(line, innerHeight - line * 2.5), behavior: smooth ? 'smooth' : 'auto' })
  }

  snapshot(): Position | null {
    return this.pinned ?? this.measure()
  }

  imagesSettled() {
    this.realign()
    this.checkFinished()
  }

  private unpin() {
    this.pinned = null
    this.userMoved = true
  }

  private realign() {
    if (!this.pinned) {
      // 用户滚动过之后又改变了宽度（例如旋转屏幕），重新钉住最后的位置。
      if (this.last && this.widthChanged()) this.pinned = this.last
      else return
    }
    this.widthChanged()
    const found = locate(this.infos, this.pinned)
    if (!found) return
    if (found.block === 0 && found.ratio === 0) return scrollTo(0, 0)
    const rect = this.blocks[found.block].getBoundingClientRect()
    scrollTo(0, rect.top + scrollY + rect.height * found.ratio - BAR)
  }

  private width = innerWidth
  private widthChanged() {
    const changed = innerWidth !== this.width
    this.width = innerWidth
    return changed
  }

  private onScroll() {
    if (!this.pinned && innerWidth === this.width) this.last = this.measure()
    clearTimeout(this.timer)
    this.timer = window.setTimeout(() => {
      const p = this.snapshot()
      if (p) this.events.position(p)
      this.checkFinished()
    }, 300)
  }

  private measure(): Position | null {
    if (this.blocks.length === 0) return null
    // 二分查找最后一个顶端不低于标题栏下沿的块。
    let lo = 0
    let hi = this.blocks.length - 1
    while (lo < hi) {
      const mid = (lo + hi + 1) >> 1
      if (this.blocks[mid].getBoundingClientRect().top <= BAR + 1) lo = mid
      else hi = mid - 1
    }
    const rect = this.blocks[lo].getBoundingClientRect()
    const ratio = rect.height > 0 ? Math.min(1, Math.max(0, (BAR - rect.top) / rect.height)) : 0
    return { v: 1, block: lo, ratio, text: this.infos[lo].text, headings: this.infos[lo].headings, percent: this.percent() }
  }

  percent() {
    const range = this.article.getBoundingClientRect().bottom + scrollY - innerHeight
    return range <= 0 ? 1 : Math.min(1, Math.max(0, scrollY / range))
  }

  private checkFinished() {
    if (this.finished || this.blocks.length === 0) return
    // 图片没加载完时页面偏短，不能据此判断读完。
    const loading = [...this.article.querySelectorAll('img')].some((i) => !i.complete)
    if (loading && !this.userMoved) return
    if (this.article.getBoundingClientRect().bottom <= innerHeight + 8) {
      this.finished = true
      this.events.finished()
    }
  }
}
