let count = 0
let queue: Promise<unknown> = Promise.resolve()

const color = (name: string) => getComputedStyle(document.documentElement).getPropertyValue(`--${name}`).trim()

/** 按比例混合两个 #RRGGBB 颜色。 */
function mix(from: string, to: string, ratio: number) {
  const part = (hex: string, i: number) => parseInt(hex.slice(1 + i * 2, 3 + i * 2), 16)
  return '#' + [0, 1, 2].map((i) => Math.round(part(from, i) * (1 - ratio) + part(to, i) * ratio).toString(16).padStart(2, '0')).join('')
}

/** 饼图、思维导图等需要多种颜色的图：由主题里的几种颜色调淡得到。 */
function palette(bg: string, text: string, line: string) {
  const hues = ['accent', 'info', 'warn', 'danger'].map(color)
  const out: Record<string, string> = {}
  for (let i = 0; i < 12; i++) {
    const fill = mix(bg, hues[i % 4], [0.38, 0.22, 0.55][Math.floor(i / 4)])
    out[`pie${i + 1}`] = out[`cScale${i}`] = fill
    out[`cScaleLabel${i}`] = text
    out[`cScaleInv${i}`] = out[`cScalePeer${i}`] = line
  }
  return out
}

function config() {
  const [bg, surface, text, muted, line, accent, soft] = ['bg', 'surface', 'text', 'muted', 'line', 'accent', 'accent-soft'].map(color)
  return {
    theme: 'base' as const,
    securityLevel: 'strict' as const,
    // 直接输出算好的颜色：默认写法用到 color-mix，旧版 WebView（Chrome 111 之前）不认识。
    output: { cssVariables: false },
    fontFamily: getComputedStyle(document.body).fontFamily,
    gantt: { useWidth: 720, axisFormat: '%m-%d' },
    themeVariables: {
      darkMode: document.documentElement.dataset.theme === 'dark',
      background: bg, primaryColor: soft, primaryTextColor: text, primaryBorderColor: accent,
      secondaryColor: surface, secondaryTextColor: text, secondaryBorderColor: line,
      tertiaryColor: surface, tertiaryTextColor: text, tertiaryBorderColor: line,
      lineColor: muted, textColor: text, titleColor: text, edgeLabelBackground: bg,
      clusterBkg: surface, clusterBorder: line, noteBkgColor: surface, noteTextColor: text, noteBorderColor: line,
      signalColor: muted, signalTextColor: text, actorLineColor: line, sequenceNumberColor: bg, labelBoxBkgColor: soft, loopTextColor: text,
      pieStrokeColor: bg, pieOuterStrokeColor: line, pieOpacity: '1', erMarkerFill: bg, pieStrokeWidth: '1.5px', ...palette(bg, text, line),
    },
  }
}

export interface Drawn {
  svg: SVGSVGElement
  width: number
  height: number
}

/** 依次绘制，避免一次占满主线程。语法有错时抛出。 */
export function drawDiagram(source: string): Promise<Drawn> {
  const job = queue.then(async () => {
    const { default: mermaid } = await import('mermaid')
    const { svg, width, height } = await mermaid.render(`mori-diagram-${++count}`, source, { config: config() })
    const holder = document.createElement('div')
    holder.innerHTML = svg
    const el = holder.querySelector('svg')!
    el.setAttribute('width', String(width))
    el.setAttribute('height', String(height))
    el.style.maxWidth = ''
    return { svg: el, width, height }
  })
  queue = job.catch(() => undefined)
  return job
}

export const errorText = (error: unknown) => (error instanceof Error ? error.message : String(error)).split('\n').slice(0, 6).join('\n')

let observer: IntersectionObserver | undefined

async function fill(box: HTMLElement) {
  const source = box.querySelector(':scope > pre')?.textContent ?? ''
  try {
    const { svg } = await drawDiagram(source)
    box.querySelector(':scope > svg, :scope > .diagram-error')?.remove()
    box.append(svg)
    box.dataset.state = 'done'
  } catch (error) {
    box.querySelector(':scope > .diagram-error')?.remove()
    box.prepend(Object.assign(document.createElement('div'), { className: 'diagram-error', textContent: '图表有语法错误，下面是源码\n' + errorText(error) }))
    box.dataset.state = 'error'
  }
}

/** 滚动到附近才画；没画之前用预留的高度占位。 */
export function watchDiagrams(root: ParentNode) {
  observer?.disconnect()
  observer = new IntersectionObserver(
    (entries) => {
      for (const { isIntersecting, target } of entries) {
        if (!isIntersecting) continue
        observer!.unobserve(target)
        void fill(target as HTMLElement)
      }
    },
    { rootMargin: '900px 0px' },
  )
  root.querySelectorAll('.diagram').forEach((el) => observer!.observe(el))
}

/** 换主题后按新配色重画已经画好的图。 */
export function redrawDiagrams(root: ParentNode) {
  root.querySelectorAll<HTMLElement>('.diagram[data-state="done"]').forEach((el) => void fill(el))
}
