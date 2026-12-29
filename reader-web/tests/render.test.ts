import { expect, it, describe, vi } from 'vitest'
import { readFileSync } from 'node:fs'
import { renderInto, resolveImage, splitFrontMatter } from '../src/render'

const FILES: Record<string, string> = {
  '另一篇.md': '# 另一篇\n\n开头\n\n## 甲\n\n甲的内容\n\n![[更深]]\n\n## 乙\n\n乙的内容 ^m1',
  '图/x y.png': '',
  '图.mmd': '```mermaid\nflowchart LR\nA --> B\n```\n',
  '更深.md': '更深的内容',
}
vi.stubGlobal('fetch', async (address: string) => {
  // 与安卓一致：查询参数里的 + 不当作空格。
  const url = new URL(address.replaceAll('+', '%2B'), 'https://x')
  if (url.pathname.startsWith('/resolve/')) {
    const find = (t: string) => Object.keys(FILES).find((f) => [t, t + '.md'].some((n) => f === n || f.endsWith('/' + n))) ?? null
    return Response.json(url.searchParams.getAll('t').map(find))
  }
  const text = FILES[decodeURIComponent(url.pathname).replace('/lib/3/', '')]
  return text === undefined ? new Response('', { status: 404 }) : new Response(text)
})
const render = async (source: string, allowRemote = true) => {
  const el = document.createElement('main')
  return { el, ...(await renderInto(el, source, { url: '/lib/3/%E8%AE%BE%E8%AE%A1/%E6%9C%AC%E6%96%87.md', allowRemote })) }
}

describe('安全过滤', () => {
  it('去掉脚本、事件、危险链接和覆盖样式，保留正文', async () => {
    const { el } = await render(readFileSync('samples/unsafe.md', 'utf8'))
    expect(el.querySelector('script,iframe,[onerror],[style]')).toBeNull()
    expect(el.innerHTML).not.toContain('javascript:')
    expect(el.textContent).toContain('正文应该照常显示')
  })
  it('保留表格对齐', async () => {
    const { el } = await render('|a|b|\n|--|-:|\n|1|2|')
    expect(el.querySelector('td:last-child')?.getAttribute('style')).toBe('text-align:right')
  })
})

describe('图片地址', () => {
  const base = '/lib/3/a/'
  it.each([
    ['x y.png', '/lib/3/a/x%20y.png'],
    ['../img/图.png', '/lib/3/img/%E5%9B%BE.png'],
    ['..\\img\\a.png', '/lib/3/img/a.png'],
    ['https://e.com/a.png?x=1', '/remote?u=https%3A%2F%2Fe.com%2Fa.png%3Fx%3D1'],
    ['file:///sdcard/a.png', null],
    ['C:/a.png', null],
  ])('%s', (src, want) => expect(resolveImage(src, base, true)).toBe(want))
  it('关闭联网图片后不加载', () => expect(resolveImage('https://e.com/a.png', base, false)).toBeNull())
})

describe('属性', () => {
  it('拆出 YAML', () => expect(splitFrontMatter('---\na: 1\n---\n正文')).toEqual({ meta: { a: 1 }, raw: 'a: 1', body: '正文' }))
  it('开头的分隔线不是属性', () => expect(splitFrontMatter('---\n普通文字\n---\n正文').body).toContain('普通文字'))
  it('YAML 有错时原样显示，不影响正文', async () => {
    const { el } = await render('---\na: [1\n---\n\n正文')
    expect(el.querySelector('.front-matter pre')?.textContent).toBe('a: [1')
    expect(el.textContent).toContain('正文')
  })
})

it('列表按条目分块，并记录标题路径', async () => {
  const { infos, toc } = await render('# 甲\n\n## 乙\n\n- 一\n- 二\n\n## 丙\n\n尾')
  expect(infos.map((i) => i.text)).toEqual(['甲', '乙', '一', '二', '丙', '尾'])
  expect(infos[3].headings).toEqual(['甲', '乙'])
  expect(infos[5].headings).toEqual(['甲', '丙'])
  expect(toc.map((t) => t.level)).toEqual([1, 2, 2])
})

it('只有图片的段落用原始写法作标记，文稿移动后仍能认出', async () => {
  expect((await render('![](img/a.png)')).infos[0].text).toBe('[图片]img/a.png')
})

describe('Obsidian 语法', () => {
  it('文件名带空格的图片能找到', async () => {
    const { el } = await render('![[x y.png]]')
    expect(el.querySelector('img')?.getAttribute('src')).toBe('/lib/3/%E5%9B%BE/x%20y.png')
  })
  it('双链指向书库里的文件，找不到的标为灰色', async () => {
    const { el } = await render('[[另一篇#甲|别名]] [[没有]] [[#本篇标题]]')
    const [a, b, c] = el.querySelectorAll('a')
    expect(a.textContent).toBe('别名')
    expect(a.getAttribute('href')).toBe('/lib/3/%E5%8F%A6%E4%B8%80%E7%AF%87.md#%E7%94%B2')
    expect(b.classList.contains('unresolved') && !b.hasAttribute('href')).toBe(true)
    expect(decodeURIComponent(c.getAttribute('href')!)).toBe('#本篇标题')
  })
  it('表格里用反斜杠转义的竖线', async () => {
    const { el } = await render('|a|\n|--|\n|[[另一篇\\|别名]]|')
    expect(el.querySelector('td a')?.textContent).toBe('别名')
  })
  it('嵌入图片、章节和图表，只展开一层', async () => {
    const { el, toc } = await render('![[x y.png|120]]\n\n![[另一篇#甲]]\n\n![[图.mmd]]\n\n![[没有]]')
    expect(el.querySelector('img')?.style.width).toBe('120px')
    expect(el.querySelector('img')?.getAttribute('src')).toBe('/lib/3/%E5%9B%BE/x%20y.png')
    const embed = el.querySelector('.embed')!
    expect(embed.textContent).toContain('甲的内容')
    expect(embed.textContent).not.toContain('乙的内容')
    expect(embed.textContent).not.toContain('更深的内容')
    expect(embed.querySelector('a.wikilink')?.textContent).toBe('更深')
    expect(el.querySelector('.diagram pre')?.textContent).toBe('flowchart LR\nA --> B')
    expect(el.textContent).toContain('书库里没有：没有')
    expect(toc).toEqual([])
  })
  it('按标记引用一段', async () => {
    const { el } = await render('![[另一篇#^m1]]')
    expect(el.querySelector('.embed')?.textContent).toContain('乙的内容')
    expect(el.querySelector('.embed')?.textContent).not.toContain('^m1')
    expect(el.querySelector('.embed')?.textContent).not.toContain('开头')
  })
  it('高亮、标签、注释', async () => {
    const { el } = await render('==重点== #标签 a#b #123 %%藏起来%% 尾\n\n%%\n整段\n\n藏起来\n%%\n\n`%%代码%%` 100%% 没有结尾')
    expect(el.querySelector('mark')?.textContent).toBe('重点')
    expect([...el.querySelectorAll('.tag')].map((t) => t.textContent)).toEqual(['#标签'])
    expect(el.textContent).not.toContain('藏起来')
    expect(el.textContent).toContain('%%代码%%')
    expect(el.textContent).toContain('100%% 没有结尾')
  })
  it('提示块', async () => {
    const { el } = await render('> [!warning]\n> 正文\n\n> [!TIP]- 折叠 **标题**\n> 里面\n\n> 普通引用')
    const [a, b] = el.querySelectorAll<HTMLElement>('.callout')
    expect(a.querySelector('.callout-title')?.textContent).toBe('注意')
    expect(a.textContent).toContain('正文')
    expect(b.tagName).toBe('DETAILS')
    expect(b.querySelector('summary strong')?.textContent).toBe('标题')
    expect(el.querySelectorAll('blockquote').length).toBe(1)
  })
  it('公式与价格', async () => {
    const { el } = await render('$a+b$ 要 $5 和 $10。\n\n$$\nx^2\n$$\n\n`$c$`')
    expect([...el.querySelectorAll<HTMLElement>('.math')].map((m) => m.dataset.source)).toEqual(['a+b', '\nx^2\n'])
    expect(el.querySelectorAll('.katex').length).toBeGreaterThan(1)
    expect(el.textContent).toContain('$5 和 $10')
  })
  it('含箭头的图表源码不会被过滤掉', async () => {
    const { el } = await render('```mermaid\nflowchart LR\nA --> B\n```')
    expect(el.querySelector('.diagram pre')?.textContent).toContain('A --> B')
  })
})
