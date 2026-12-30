/** 一列少于这么多个字宽时，认为已经窄到难以阅读。 */
const MIN_EM = 4

function updateFade(wrap: HTMLElement) {
  wrap.classList.toggle('more', wrap.scrollLeft + wrap.clientWidth < wrap.scrollWidth - 2)
}

/**
 * 先让表格挤进屏幕宽度；只要有一列被压得太窄，或仍放不下，就改成保持字号、左右滑动。
 * 读写分批进行，避免每张表都触发一次重新排版。
 */
export function layoutTables(root: ParentNode) {
  const wraps = [...root.querySelectorAll<HTMLElement>('.table-wrap')]
  const widths = (wrap: HTMLElement) => [...(wrap.querySelector('tr')?.cells ?? [])].map((c) => c.getBoundingClientRect().width)
  wraps.forEach((w) => w.classList.add('wide'))
  const natural = wraps.map(widths)
  wraps.forEach((w) => w.classList.remove('wide'))
  const fitted = wraps.map((wrap, i) => {
    const table = wrap.querySelector('table')
    if (!table) return true
    const min = MIN_EM * parseFloat(getComputedStyle(table).fontSize)
    if (table.getBoundingClientRect().width > wrap.getBoundingClientRect().width + 1) return false
    return widths(wrap).every((w, k) => w >= Math.min(natural[i][k], min) - 1)
  })
  wraps.forEach((wrap, i) => {
    wrap.classList.toggle('wide', !fitted[i])
    if (!wrap.dataset.watched) {
      wrap.dataset.watched = '1'
      wrap.addEventListener('scroll', () => updateFade(wrap), { passive: true })
    }
  })
  wraps.forEach(updateFade)
}

/** 行内公式排不进一行时，改成单独一块、左右滑动，不撑宽页面。 */
export function layoutMath(root: ParentNode) {
  const all = [...root.querySelectorAll<HTMLElement>('.math:not(.math-display)')].filter((el) => !el.closest('table'))
  all.forEach((el) => el.classList.remove('wide'))
  const over = all.map((el) => {
    const block = el.closest('p, li, blockquote, h1, h2, h3, h4, h5, h6')
    return !!block && el.getBoundingClientRect().right > block.getBoundingClientRect().right + 1
  })
  all.forEach((el, i) => el.classList.toggle('wide', over[i]))
}
