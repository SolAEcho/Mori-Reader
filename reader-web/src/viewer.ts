/** 图片和图表文稿的阅读位置：相对“适应屏幕”的倍数，以及屏幕中心对着内容的哪一点。 */
export interface ViewPosition {
  v: 1
  kind: 'view'
  zoom: number
  cx: number
  cy: number
  quarter: number
}

export function parseView(value: unknown): ViewPosition | null {
  const p = value as ViewPosition | null
  const ok = p?.v === 1 && p.kind === 'view' && [p.zoom, p.cx, p.cy, p.quarter].every(Number.isFinite) && p.zoom > 0
  return ok ? p : null
}

export interface ViewerOptions {
  /** fit：整张适应屏幕，用于图片和图表。read：保持能看清的大小，从左上角看起，用于表格和代码。 */
  start: 'fit' | 'read'
  /** 位图放大到原尺寸的几倍为止；矢量内容不限制。 */
  bitmap?: boolean
  /** 整篇文稿就是这张图：占满屏幕并记住位置，按钮在原生的标题栏里。 */
  page?: { position: ViewPosition | null; changed(p: ViewPosition): void; tapped(): void }
  closed?(): void
}

const ICONS = {
  close: 'M6 6l12 12M18 6L6 18',
  fit: 'M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5',
  rotate: 'M19 5v5h-5M19 10a7.5 7.5 0 1 0 .5 5',
}
/** 点开嵌入块时，查看器自己的按钮栏高度。 */
const TOP = 52
const EDGE = 12

const clamp = (v: number, min: number, max: number) => Math.min(max, Math.max(min, v))

/** 全屏查看器：双指缩放、拖动、双击放大、旋转。旋转的是内容，不是手机。 */
export class Viewer {
  private layer = document.createElement('div')
  private stage = document.createElement('div')
  private item: HTMLElement | null = null
  private options: ViewerOptions = { start: 'fit' }
  private w = 1
  private h = 1
  private scale = 1
  private x = 0
  private y = 0
  private quarter = 0
  private pointers = new Map<number, { x: number; y: number }>()
  private moved = false
  private lastTap = { time: 0, x: 0, y: 0 }
  private tapTimer = 0
  private saveTimer = 0
  private frame = 0
  private velocity = { x: 0, y: 0, time: 0 }

  constructor() {
    this.layer.className = 'viewer'
    this.layer.hidden = true
    this.stage.className = 'viewer-stage'
    this.layer.append(this.stage)
    document.body.append(this.layer)
    this.layer.addEventListener('click', (e) => e.stopPropagation())
    this.stage.addEventListener('pointerdown', (e) => this.down(e))
    this.stage.addEventListener('pointermove', (e) => this.move(e))
    for (const type of ['pointerup', 'pointercancel'] as const) this.stage.addEventListener(type, (e) => this.up(e, type === 'pointercancel'))
    this.stage.addEventListener('wheel', (e) => {
      e.preventDefault()
      this.stop()
      this.zoomAt(this.scale * Math.exp(-e.deltaY / 400), e.clientX, e.clientY - this.top)
      this.settle()
    }, { passive: false })
    addEventListener('resize', () => {
      if (!this.item) return
      const at = this.position()
      this.restore(at)
    })
    addEventListener('keydown', (e) => e.key === 'Escape' && this.isModal && this.close())
  }

  get isOpen() {
    return this.item !== null
  }
  get isModal() {
    return this.item !== null && !this.options.page
  }

  open(item: HTMLElement, options: ViewerOptions, size?: { width: number; height: number }) {
    this.stop()
    this.options = options
    this.item = item
    this.quarter = 0
    this.layer.hidden = false
    this.layer.classList.toggle('page', !!options.page)
    item.classList.add('viewer-item')
    this.stage.replaceChildren(item)
    this.layer.querySelector('.viewer-bar')?.remove()
    if (!options.page) this.layer.append(this.bar())
    this.w = Math.max(1, size?.width ?? item.offsetWidth)
    this.h = Math.max(1, size?.height ?? item.offsetHeight)
    if (options.page?.position) this.restore(options.page.position)
    else this.reset()
  }

  close() {
    if (!this.item) return
    this.stop()
    clearTimeout(this.tapTimer)
    clearTimeout(this.saveTimer)
    const { closed } = this.options
    this.item = null
    this.pointers.clear()
    this.stage.replaceChildren()
    this.layer.hidden = true
    closed?.()
  }

  position(): ViewPosition {
    const { width, height } = this.area()
    const round = (n: number) => Math.round(n * 1e4) / 1e4
    return {
      v: 1,
      kind: 'view',
      zoom: round(this.scale / this.fitScale()),
      cx: round((width / 2 - this.x) / (this.outerW * this.scale)),
      cy: round((height / 2 - this.y) / (this.outerH * this.scale)),
      quarter: this.quarter,
    }
  }

  private bar() {
    const bar = document.createElement('div')
    bar.className = 'viewer-bar'
    const button = (name: keyof typeof ICONS, label: string, act: () => void) => {
      const b = document.createElement('button')
      b.setAttribute('aria-label', label)
      b.innerHTML = `<svg viewBox="0 0 24 24" width="24" height="24"><path d="${ICONS[name]}"/></svg>`
      b.addEventListener('click', act)
      return b
    }
    bar.append(
      button('rotate', '旋转 90 度', () => this.rotate()),
      button('fit', '适应屏幕', () => this.fit()),
      button('close', '关闭', () => this.close()),
    )
    return bar
  }

  private get top() {
    return this.options.page ? 0 : TOP
  }
  private area() {
    return { width: innerWidth, height: Math.max(80, innerHeight - this.top) }
  }
  /** 上下留出的距离。竖屏看整页的图时，避开原生的标题栏和工具栏；横屏高度不够，让它们盖住图。 */
  private pads() {
    if (!this.options.page) return { top: EDGE, bottom: 40 }
    return innerHeight > innerWidth ? { top: 60, bottom: 90 } : { top: EDGE, bottom: EDGE }
  }
  private get outerW() {
    return this.quarter % 2 ? this.h : this.w
  }
  private get outerH() {
    return this.quarter % 2 ? this.w : this.h
  }
  private fitScale() {
    const { width, height } = this.area()
    const { top, bottom } = this.pads()
    const s = Math.min((width - EDGE * 2) / this.outerW, (height - top - bottom) / this.outerH)
    return this.options.bitmap ? Math.min(s, 2) : Math.min(s, 3)
  }
  private limits() {
    const fit = this.fitScale()
    return { min: Math.min(fit, 1) * 0.8, max: Math.max(fit * 8, 6) }
  }

  private fitAll() {
    this.scale = this.fitScale()
    this.bound()
  }

  private reset() {
    this.fitAll()
    if (this.options.start === 'read' && this.scale < 1) {
      // 宽度稍大时缩到刚好放下；差得太多就保持能看清的大小，让读者自己滑动。
      this.scale = clamp((this.area().width - EDGE * 2) / this.outerW, 0.8, 1)
      this.x = EDGE
      this.y = this.pads().top
      this.bound()
    }
    this.draw()
  }

  private restore(p: ViewPosition) {
    this.quarter = ((Math.round(p.quarter) % 4) + 4) % 4
    const { min, max } = this.limits()
    this.scale = clamp(p.zoom * this.fitScale(), min, max)
    const { width, height } = this.area()
    this.x = width / 2 - p.cx * this.outerW * this.scale
    this.y = height / 2 - p.cy * this.outerH * this.scale
    this.bound()
    this.draw()
  }

  fit() {
    this.animate(() => this.fitAll())
  }

  rotate() {
    this.quarter = (this.quarter + 1) % 4
    this.reset()
    this.save()
  }

  /** 内容比屏幕小时居中，大时不允许拖出边缘。 */
  private bound() {
    const { width, height } = this.area()
    const { top, bottom } = this.pads()
    const axis = (pos: number, size: number, room: number, start: number, end: number) =>
      size <= room - start - end ? start + (room - start - end - size) / 2 : clamp(pos, room - end - size, start)
    this.x = axis(this.x, this.outerW * this.scale, width, EDGE, EDGE)
    this.y = axis(this.y, this.outerH * this.scale, height, top, bottom)
  }

  private zoomAt(target: number, px: number, py: number) {
    const { min, max } = this.limits()
    const next = clamp(target, min, max)
    const k = next / this.scale
    this.x = px - (px - this.x) * k
    this.y = py - (py - this.y) * k
    this.scale = next
    this.draw()
  }

  private draw() {
    if (!this.item) return
    const { w, h } = this
    const turn = ['', `translate(${h}px,0) rotate(90deg)`, `translate(${w}px,${h}px) rotate(180deg)`, `translate(0,${w}px) rotate(270deg)`][this.quarter]
    this.item.style.transform = `translate(${this.x}px,${this.y}px) scale(${this.scale}) ${turn}`
  }

  private animate(change: () => void) {
    this.stop()
    this.item?.classList.add('gliding')
    change()
    this.draw()
    setTimeout(() => this.item?.classList.remove('gliding'), 220)
    this.save()
  }

  private stop() {
    cancelAnimationFrame(this.frame)
    this.frame = 0
    this.item?.classList.remove('gliding')
  }

  /** 手势结束：回到允许的范围，去掉合成层提示，让浏览器按新比例重新绘制清晰的画面。 */
  private settle() {
    const { x, y } = this
    this.bound()
    this.item?.classList.remove('moving')
    if (Math.abs(x - this.x) + Math.abs(y - this.y) > 1) {
      this.item?.classList.add('gliding')
      setTimeout(() => this.item?.classList.remove('gliding'), 220)
    }
    this.draw()
    this.save()
  }

  private save() {
    const page = this.options.page
    if (!page) return
    clearTimeout(this.saveTimer)
    this.saveTimer = window.setTimeout(() => this.item && page.changed(this.position()), 300)
  }

  private down(e: PointerEvent) {
    this.stop()
    this.stage.setPointerCapture(e.pointerId)
    this.pointers.set(e.pointerId, { x: e.clientX, y: e.clientY - this.top })
    this.velocity = { x: 0, y: 0, time: e.timeStamp }
    if (this.pointers.size === 1) this.moved = false
    else this.moved = true
  }

  private move(e: PointerEvent) {
    const last = this.pointers.get(e.pointerId)
    if (!last) return
    const now = { x: e.clientX, y: e.clientY - this.top }
    if (!this.moved && Math.hypot(now.x - last.x, now.y - last.y) < 8) return
    if (!this.moved) {
      this.moved = true
      this.item?.classList.add('moving')
      this.pointers.set(e.pointerId, now)
      return
    }
    this.item?.classList.add('moving')
    if (this.pointers.size === 1) {
      const dx = now.x - last.x
      const dy = now.y - last.y
      const dt = Math.max(1, e.timeStamp - this.velocity.time)
      this.velocity = { x: 0.6 * (dx / dt) + 0.4 * this.velocity.x, y: 0.6 * (dy / dt) + 0.4 * this.velocity.y, time: e.timeStamp }
      this.x += dx
      this.y += dy
      this.draw()
    } else {
      const [id, other] = [...this.pointers].find(([id]) => id !== e.pointerId)!
      void id
      const before = Math.hypot(last.x - other.x, last.y - other.y) || 1
      const after = Math.hypot(now.x - other.x, now.y - other.y) || 1
      const mid = { x: (last.x + other.x) / 2, y: (last.y + other.y) / 2 }
      this.x += (now.x - last.x) / 2
      this.y += (now.y - last.y) / 2
      this.zoomAt(this.scale * (after / before), mid.x + (now.x - last.x) / 2, mid.y + (now.y - last.y) / 2)
    }
    this.pointers.set(e.pointerId, now)
  }

  private up(e: PointerEvent, cancelled: boolean) {
    const at = this.pointers.get(e.pointerId)
    if (!at) return
    this.pointers.delete(e.pointerId)
    if (this.pointers.size) {
      this.velocity = { x: 0, y: 0, time: e.timeStamp }
      return
    }
    if (!this.moved) {
      if (!cancelled) this.tap(at.x, at.y, e.timeStamp)
      return
    }
    const idle = e.timeStamp - this.velocity.time > 60
    if (idle || Math.hypot(this.velocity.x, this.velocity.y) < 0.25) this.settle()
    else this.fling()
  }

  private fling() {
    let before = performance.now()
    const step = (time: number) => {
      const dt = Math.min(32, time - before)
      before = time
      const { x, y } = this
      this.x += this.velocity.x * dt
      this.y += this.velocity.y * dt
      const free = { x: this.x, y: this.y }
      this.bound()
      if (this.x !== free.x) this.velocity.x = 0
      if (this.y !== free.y) this.velocity.y = 0
      const slow = Math.exp(-dt / 260)
      this.velocity.x *= slow
      this.velocity.y *= slow
      this.draw()
      if (Math.hypot(this.velocity.x, this.velocity.y) < 0.03 || (x === this.x && y === this.y && dt > 0)) this.settle()
      else this.frame = requestAnimationFrame(step)
    }
    this.frame = requestAnimationFrame(step)
  }

  private tap(x: number, y: number, time: number) {
    const last = this.lastTap
    if (time - last.time < 320 && Math.hypot(x - last.x, y - last.y) < 40) {
      clearTimeout(this.tapTimer)
      this.lastTap = { time: 0, x: 0, y: 0 }
      const base = this.options.start === 'read' ? Math.max(1, this.fitScale()) : this.fitScale()
      const zoomed = this.scale > base * 1.3
      this.animate(() => {
        if (zoomed) this.options.start === 'read' ? this.zoomAt(base, x, y) : this.fitAll()
        else this.zoomAt(base * 2.5, x, y)
        this.bound()
      })
      return
    }
    this.lastTap = { time, x, y }
    if (this.options.page) this.tapTimer = window.setTimeout(() => this.options.page?.tapped(), 330)
  }
}
