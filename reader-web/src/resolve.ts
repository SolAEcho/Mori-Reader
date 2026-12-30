/** 书库里的地址：`/lib/{书库}/{相对路径}`，路径已编码。 */
export const extensionOf = (path: string) => /\.([a-z0-9]+)$/i.exec(path)?.[1].toLowerCase() ?? ''
export const isImage = (path: string) => /^(png|jpe?g|webp|gif|svg)$/.test(extensionOf(path))
export const isSheet = (path: string) => /^(csv|tsv)$/.test(extensionOf(path))
export const isPlain = (path: string) => extensionOf(path) === 'txt'
export const isDiagram = (path: string) => /^(mmd|mermaid)$/.test(extensionOf(path))

/**
 * 在整个书库里查找双链指向的文件。查找由原生端完成，这里只负责分批询问。
 * 返回的地址为 null 表示没有找到。
 */
export async function resolveTargets(documentUrl: string, targets: string[]): Promise<Map<string, string | null>> {
  const result = new Map<string, string | null>()
  const [, , library, ...path] = documentUrl.split('/')
  const names = [...new Set(targets)].filter(Boolean)
  for (let i = 0; i < names.length; i += 40) {
    const batch = names.slice(i, i + 40)
    // 不用 URLSearchParams：它把空格写成 +，安卓读取多个同名参数时不会还原。
    const query = ['from=' + encodeURIComponent(decodeURIComponent(path.join('/'))), ...batch.map((n) => 't=' + encodeURIComponent(n))].join('&')
    try {
      const response = await fetch(`/resolve/${library}?${query}`)
      const found = response.ok ? ((await response.json()) as (string | null)[]) : []
      batch.forEach((n, k) => result.set(n, found[k] == null ? null : `/lib/${library}/` + found[k].split('/').map(encodeURIComponent).join('/')))
    } catch {
      batch.forEach((n) => result.set(n, null))
    }
  }
  return result
}
