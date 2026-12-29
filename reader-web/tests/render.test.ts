import { expect, it, describe } from 'vitest'
import { readFileSync } from 'node:fs'
import { renderInto, resolveImage, splitFrontMatter } from '../src/render'

const render = (source: string, remote = true) => {
  const el = document.createElement('main')
  return { el, ...renderInto(el, source, '/lib/3/%E8%AE%BE%E8%AE%A1/', remote) }
}

describe('安全过滤', () => {
  it('去掉脚本、事件、危险链接和覆盖样式，保留正文', () => {
    const { el } = render(readFileSync('samples/unsafe.md', 'utf8'))
    expect(el.querySelector('script,iframe,[onerror],[style]')).toBeNull()
    expect(el.innerHTML).not.toContain('javascript:')
    expect(el.textContent).toContain('正文应该照常显示')
  })
  it('保留表格对齐', () => {
    const { el } = render('|a|b|\n|--|-:|\n|1|2|')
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
  it('YAML 有错时原样显示，不影响正文', () => {
    const { el } = render('---\na: [1\n---\n\n正文')
    expect(el.querySelector('.front-matter pre')?.textContent).toBe('a: [1')
    expect(el.textContent).toContain('正文')
  })
})

it('列表按条目分块，并记录标题路径', () => {
  const { infos, toc } = render('# 甲\n\n## 乙\n\n- 一\n- 二\n\n## 丙\n\n尾')
  expect(infos.map((i) => i.text)).toEqual(['甲', '乙', '一', '二', '丙', '尾'])
  expect(infos[3].headings).toEqual(['甲', '乙'])
  expect(infos[5].headings).toEqual(['甲', '丙'])
  expect(toc.map((t) => t.level)).toEqual([1, 2, 2])
})

it('只有图片的段落用原始写法作标记，文稿移动后仍能认出', () => {
  expect(render('![](img/a.png)').infos[0].text).toBe('[图片]img/a.png')
})
