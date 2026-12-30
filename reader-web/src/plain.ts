import Papa from 'papaparse'

const LINES_PER_BLOCK = 30
const MAX_ROWS = 5000

const note = (text: string) => Object.assign(document.createElement('p'), { className: 'file-note', textContent: text })

/** 纯文本：保留原来的换行，按空行分段；太长的段再切开，方便记住位置。 */
export function buildPlain(source: string): HTMLElement[] {
  const out: HTMLElement[] = []
  const add = (lines: string[]) => {
    for (let i = 0; i < lines.length; i += LINES_PER_BLOCK) {
      const p = document.createElement('p')
      p.className = 'plain'
      p.textContent = lines.slice(i, i + LINES_PER_BLOCK).join('\n')
      // 从中间切开的段落之间不留空。
      if (i + LINES_PER_BLOCK < lines.length) p.classList.add('continued')
      out.push(p)
    }
  }
  let lines: string[] = []
  for (const line of source.replace(/^\uFEFF/, '').split(/\r\n?|\n/)) {
    if (line.trim()) lines.push(line)
    else {
      add(lines)
      lines = []
    }
  }
  add(lines)
  return out.length ? out : [note('这个文件是空的')]
}

/** CSV 和 TSV：第一行当作表头。返回要插入的元素，以及用来定位的各行。 */
export function buildSheet(source: string, tabs: boolean): { nodes: HTMLElement[]; rows: HTMLElement[] } {
  const { data } = Papa.parse<string[]>(source.replace(/^\uFEFF/, ''), { delimiter: tabs ? '\t' : '', skipEmptyLines: 'greedy' })
  if (!data.length) return { nodes: [note('这个文件是空的')], rows: [] }
  const columns = data.reduce((n, row) => Math.max(n, row.length), 0)
  const table = document.createElement('table')
  const rows = data.slice(0, MAX_ROWS + 1).map((cells, i) => {
    const tr = document.createElement('tr')
    for (let k = 0; k < columns; k++) tr.append(Object.assign(document.createElement(i ? 'td' : 'th'), { textContent: cells[k] ?? '' }))
    return tr
  })
  table.createTHead().append(rows[0])
  table.createTBody().append(...rows.slice(1))
  const wrap = document.createElement('div')
  wrap.className = 'table-wrap'
  wrap.append(table)
  const hidden = data.length - 1 - MAX_ROWS
  return { nodes: hidden > 0 ? [note(`表格太长，只显示前 ${MAX_ROWS} 行，还有 ${hidden} 行没有显示`), wrap] : [wrap], rows }
}
