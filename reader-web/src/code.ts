import { send } from './bridge'

/** 给代码块加上语言名、换行和复制按钮。 */
export function decorateCode(root: ParentNode) {
  for (const block of root.querySelectorAll<HTMLElement>('.code-block')) {
    const bar = document.createElement('div')
    bar.className = 'code-bar'
    const wrap = Object.assign(document.createElement('button'), { textContent: '换行' })
    wrap.addEventListener('click', () => (wrap.textContent = block.classList.toggle('wrapped') ? '不换行' : '换行'))
    const copy = Object.assign(document.createElement('button'), { textContent: '复制' })
    copy.addEventListener('click', () => {
      send({ t: 'copy', text: block.querySelector('code')?.textContent ?? '' })
      copy.textContent = '已复制'
      setTimeout(() => (copy.textContent = '复制'), 1500)
    })
    bar.append(Object.assign(document.createElement('span'), { textContent: block.dataset.lang ?? '' }), wrap, copy)
    block.prepend(bar)
  }
}

const pause = () => new Promise((done) => setTimeout(done))

/** 着色不改变排版，所以放在正文显示之后分批进行。 */
export async function highlightCode(root: ParentNode, stopped: () => boolean) {
  const blocks = [...root.querySelectorAll<HTMLElement>('.code-block[data-lang]')].filter((b) => b.dataset.lang)
  if (!blocks.length) return
  const { default: hljs } = await import('highlight.js/lib/common')
  for (const block of blocks) {
    if (stopped()) return
    const code = block.querySelector('code')!
    const text = code.textContent ?? ''
    if (!hljs.getLanguage(block.dataset.lang!) || text.length > 60_000) continue
    // 输出由 highlight.js 转义，只含带类名的 span。
    code.innerHTML = hljs.highlight(text, { language: block.dataset.lang!, ignoreIllegals: true }).value
    await pause()
  }
}
