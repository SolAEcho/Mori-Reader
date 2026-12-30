import { expect, test, type Page } from '@playwright/test'

/** 标题栏盖住的高度，阅读位置从它的下沿算起。 */
const BAR = 52
type Pos = { block: number; ratio: number; text: string }
const longDoc = (inserted = 0) =>
  [
    '# 长文',
    ...Array.from({ length: inserted }, (_, i) => `新插入的第 ${i} 段。`),
    ...Array.from({ length: 80 }, (_, i) => (i % 10 === 0 ? `## 第 ${i / 10} 节\n\n` : '') + `第 ${i} 段。` + '这里是一些用来撑开高度的文字。'.repeat(6) + (i % 7 === 3 ? '\n\n![图](img/hill.svg)' : '')),
  ].join('\n\n')

async function serve(page: Page, body: () => string, imageDelay = 0) {
  await page.route('**/lib/0/long.md', (r) => r.fulfill({ body: body(), contentType: 'text/plain; charset=utf-8' }))
  await page.route('**/img/hill.svg', async (r) => {
    await new Promise((done) => setTimeout(done, imageDelay))
    await r.continue()
  })
}
const snapshot = (page: Page) => page.evaluate(() => (window as any).mori.snapshot().position as Pos)
const url = '/?bare&sample=long'

async function readTo(page: Page, y: number) {
  await page.mouse.move(200, 400)
  await page.mouse.wheel(0, y)
  await page.waitForTimeout(600)
}

test('重新打开后回到同一段，图片加载慢也不跑偏', async ({ page }) => {
  await serve(page, () => longDoc(), 400)
  await page.goto(url)
  await page.waitForTimeout(700)
  await readTo(page, 6000)
  const before = await snapshot(page)
  expect(before.block).toBeGreaterThan(10)
  await page.reload()
  await page.waitForTimeout(1200)
  const top = await page.evaluate((b) => document.querySelector(`[data-block="${b}"]`)!.getBoundingClientRect().toJSON(), before.block)
  expect(Math.abs(top.top + top.height * before.ratio - BAR)).toBeLessThan(3)
})

test('改字号、转横屏后仍停在同一段', async ({ page }) => {
  await serve(page, () => longDoc())
  await page.goto(url)
  await readTo(page, 5000)
  const before = await snapshot(page)
  const settings = { theme: 'paper', font: 'system', fontSize: 22, lineHeight: 1.85, margin: 22, remoteImages: true }
  await page.evaluate((s) => (window as any).mori.receive({ t: 'settings', settings: s }), settings)
  await page.waitForTimeout(300)
  expect((await snapshot(page)).block).toBe(before.block)
  await page.setViewportSize({ width: 915, height: 412 })
  await page.waitForTimeout(500)
  const top = await page.evaluate((b) => document.querySelector(`[data-block="${b}"]`)!.getBoundingClientRect().toJSON(), before.block)
  expect(top.top).toBeLessThanOrEqual(BAR + 2)
  expect(top.bottom).toBeGreaterThanOrEqual(BAR - 2)
})

test('滚动后直接转屏也停在同一段', async ({ page }) => {
  await serve(page, () => longDoc())
  await page.goto(url)
  await readTo(page, 5000)
  const before = await snapshot(page)
  await page.setViewportSize({ width: 915, height: 412 })
  await page.waitForTimeout(500)
  // snapshot() 在恢复后返回的是记录，所以这里量页面上真实的位置。
  const top = await page.evaluate((b) => document.querySelector(`[data-block="${b}"]`)!.getBoundingClientRect().toJSON(), before.block)
  expect(Math.abs(top.top + top.height * before.ratio - BAR)).toBeLessThan(3)
})

test('文稿前面新增内容后，按文字找回原位', async ({ page }) => {
  let inserted = 0
  await serve(page, () => longDoc(inserted))
  await page.goto(url)
  await readTo(page, 5000)
  const before = await snapshot(page)
  inserted = 6
  await page.reload()
  await page.waitForTimeout(600)
  const after = await snapshot(page)
  expect(after.text).toBe(before.text)
  const top = await page.evaluate((b) => document.querySelector(`[data-block="${b}"]`)!.getBoundingClientRect().top, before.block + 6)
  expect(top).toBeLessThanOrEqual(BAR + 2)
})

test('宽表格和长代码不会撑宽页面', async ({ page }) => {
  for (const sample of ['basic', 'wide-table']) {
    await page.goto(`/?bare&sample=${sample}`)
    await page.waitForTimeout(400)
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(412)
  }
  expect(await page.evaluate(() => { const w = document.querySelector('.table-wrap')!; return w.scrollWidth > w.clientWidth })).toBe(true)
})

test('代码里的占位符不当成公式，长公式只在自己那一块里滑动', async ({ page }) => {
  const text = '超时无效：给 ${min} 到 ${max} 秒／工作目录不存在：${display} 被拦截。'.repeat(4)
  const long = '前面 $' + Array.from({ length: 30 }, (_, i) => `x_{${i}}`).join('{,}') + '$ 后面'
  await serve(page, () => `# 标题\n\n${text}\n\n短的 $a+b$ 不变。\n\n${long}`)
  await page.goto(url)
  await expect(page.locator('.math')).toHaveCount(2)
  await expect(page.locator('#article')).toContainText('${display} 被拦截')
  await expect(page.locator('.math').first()).not.toHaveClass(/wide/)
  await expect(page.locator('.math').last()).toHaveClass(/wide/)
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(412)
})

test('恶意内容不会执行', async ({ page }) => {
  await page.goto('/?bare&sample=unsafe')
  await page.waitForTimeout(500)
  expect(await page.evaluate(() => (window as any).__pwned)).toBeUndefined()
  await expect(page.getByText('正文应该照常显示')).toBeVisible()
})

for (const theme of ['white', 'paper', 'dark']) {
  test(`截图 ${theme}`, async ({ page }) => {
    await page.goto(`/?bare&sample=basic&theme=${theme}`)
    await page.waitForTimeout(500)
    await page.screenshot({ path: `test-results/basic-${theme}.png`, fullPage: true })
  })
}

const box = (page: Page) => page.evaluate(() => {
  const r = document.querySelector('.viewer-item')!.getBoundingClientRect()
  return { x: r.x, y: r.y, w: r.width, h: r.height }
})
/** 用真实的多点触摸事件模拟双指捏合。 */
async function pinch(page: Page, from: number, to: number, y = 450) {
  const cdp = await page.context().newCDPSession(page)
  const points = (d: number) => [{ x: 206 - d, y, id: 1 }, { x: 206 + d, y, id: 2 }]
  await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: points(from) })
  for (let i = 1; i <= 10; i++) await cdp.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: points(from + ((to - from) * i) / 10) })
  await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
  await page.waitForTimeout(350)
}

test('点图片打开查看器：缩放、双击、旋转、关闭', async ({ page }) => {
  await page.goto('/?bare&sample=basic')
  await page.locator('#article img').first().click()
  await expect(page.locator('.viewer')).toBeVisible()
  const first = await box(page)
  expect(first.w).toBeLessThanOrEqual(412)
  await pinch(page, 50, 150)
  const big = await box(page)
  expect(big.w / first.w).toBeGreaterThan(2.5)
  // 捏合中心是屏幕中央，放大后内容仍应围绕那里。
  expect(big.x).toBeLessThan(0)
  expect(big.x + big.w).toBeGreaterThan(412)
  await page.locator('.viewer-stage').dblclick({ position: { x: 200, y: 400 } })
  await page.waitForTimeout(350)
  expect((await box(page)).w).toBeCloseTo(first.w, 0)
  await page.getByLabel('旋转 90 度').click()
  const turned = await box(page)
  expect(turned.w < turned.h).toBe(first.w > first.h)
  await page.getByLabel('关闭').click()
  await expect(page.locator('.viewer')).toBeHidden()
})

test('宽表格整表左右滑动，点开后可以横过来看', async ({ page }) => {
  await page.goto('/?bare&sample=wide-table')
  const wrap = page.locator('.table-wrap')
  await expect(wrap).toHaveClass(/wide/)
  await expect(wrap).toHaveClass(/more/)
  await wrap.evaluate((w) => (w.scrollLeft = 9999))
  await expect(wrap).not.toHaveClass(/more/)
  // 第一列跟着一起滑走，不固定。
  expect(await page.locator('td').first().evaluate((c) => c.getBoundingClientRect().right)).toBeLessThan(0)
  await wrap.evaluate((w) => (w.scrollLeft = 0))
  await page.locator('td').first().click()
  await page.getByLabel('旋转 90 度').click()
  const r = await box(page)
  expect(r.h).toBeGreaterThan(r.w)
  await page.screenshot({ path: 'test-results/viewer-table.png' })
})

test('窄表格排进屏幕，不需要滑动', async ({ page }) => {
  await page.goto('/?bare&sample=basic')
  await expect(page.locator('.table-wrap')).not.toHaveClass(/wide/)
})

test('图表滚动到附近才画，换主题后重画，出错时显示源码', async ({ page }) => {
  await page.goto('/?bare&sample=obsidian')
  await expect(page.locator('.diagram').first()).not.toHaveAttribute('data-state', /.*/)
  await page.locator('.diagram').first().scrollIntoViewIfNeeded()
  await expect(page.locator('.diagram > svg')).toHaveCount(2)
  await page.locator('.diagram').last().scrollIntoViewIfNeeded()
  await expect(page.locator('.diagram[data-state=error]')).toContainText(']]')
  const before = await page.locator('.diagram > svg').first().evaluate((e) => e.outerHTML)
  await page.evaluate(() => (window as any).mori.receive({ t: 'settings', settings: { theme: 'dark', font: 'system', fontSize: 16, lineHeight: 1.85, margin: 22, remoteImages: true } }))
  await expect.poll(() => page.locator('.diagram > svg').first().evaluate((e) => e.outerHTML)).not.toBe(before)
})

test('图表文稿直接全屏显示，并记住缩放和位置', async ({ page }) => {
  await page.goto('/?bare&sample=flow.mmd')
  await expect(page.locator('.viewer-item svg')).toBeVisible()
  await pinch(page, 60, 140)
  await page.mouse.move(200, 500)
  const before = await box(page)
  await page.reload()
  await expect(page.locator('.viewer-item svg')).toBeVisible()
  const after = await box(page)
  for (const k of ['x', 'y', 'w', 'h'] as const) expect(Math.abs(after[k] - before[k])).toBeLessThan(2)
})

test('图表文稿避开上下栏，由原生按钮旋转和适应屏幕，没有网页按钮', async ({ page }) => {
  await page.goto('/?bare&sample=flow.mmd')
  await expect(page.locator('.viewer-item svg')).toBeVisible()
  await expect(page.locator('.viewer button')).toHaveCount(0)
  const first = await box(page)
  expect(first.y).toBeGreaterThanOrEqual(BAR)
  expect(first.y + first.h).toBeLessThanOrEqual(915 - 82)
  const act = async (name: string) => {
    await page.evaluate((a) => (window as any).mori.receive({ t: 'view', act: a }), name)
    await page.waitForTimeout(350)
  }
  await act('rotate')
  const turned = await box(page)
  expect(turned.w / turned.h).toBeCloseTo(first.h / first.w, 1)
  await pinch(page, 60, 140)
  await act('fit')
  expect((await box(page)).w).toBeCloseTo(turned.w, 0)
})

for (const theme of ['white', 'paper', 'dark']) {
  test(`语法与图表截图 ${theme}`, async ({ page }) => {
    await page.goto(`/?bare&sample=obsidian&theme=${theme}`)
    await page.locator('.diagram').last().scrollIntoViewIfNeeded()
    await expect(page.locator('.diagram[data-state]')).toHaveCount(3)
    await page.waitForTimeout(400)
    await page.screenshot({ path: `test-results/obsidian-${theme}.png`, fullPage: true })
    await page.goto(`/?bare&sample=flow.mmd&theme=${theme}`)
    await expect(page.locator('.viewer-item svg')).toBeVisible()
    await page.screenshot({ path: `test-results/flow-${theme}.png` })
  })
}

test('图表不使用旧版 WebView 不认识的颜色写法', async ({ page }) => {
  await page.setViewportSize({ width: 412, height: 6000 })
  await page.goto('/?bare&sample=diagrams&theme=dark')
  await expect(page.locator('.diagram[data-state="done"]')).toHaveCount(7)
  const drawn = await page.locator('.diagram > svg').evaluateAll((all) => all.map((svg) => svg.outerHTML).join(''))
  expect(drawn).not.toMatch(/color-mix|\(from |var\(|#ffffff/)
})

test('CSV 显示成表格，纯文本原样显示', async ({ page }) => {
  await page.goto('/?bare&sample=sheet.csv')
  await expect(page.locator('th').first()).toHaveText('型号')
  await expect(page.locator('tbody tr')).toHaveCount(3)
  await expect(page.locator('tbody tr').last().locator('td').last()).toHaveText('通用小信号管, 开关速度快')
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(412)
  await page.screenshot({ path: 'test-results/sheet.png' })
  await page.goto('/?bare&sample=plain.txt')
  await expect(page.locator('.plain').nth(1)).toContainText('*这里的星号* 和 <b>尖括号</b>')
  await expect(page.locator('#article b')).toHaveCount(0)
})

test('长表格重新打开后回到同一行', async ({ page }) => {
  const rows = Array.from({ length: 6000 }, (_, i) => `${i},第 ${i} 行,一些说明文字`)
  await page.route('**/lib/0/long.csv', (r) => r.fulfill({ body: ['编号,名称,说明', ...rows].join('\n'), contentType: 'text/plain; charset=utf-8' }))
  await page.goto('/?bare&sample=long.csv')
  await expect(page.locator('.file-note')).toContainText('还有 1000 行')
  await readTo(page, 60000)
  const before = await snapshot(page)
  expect(before.block).toBeGreaterThan(500)
  await page.reload()
  await page.waitForTimeout(800)
  expect((await snapshot(page)).block).toBe(before.block)
})

test('从搜索结果打开时停在对应的那一处，并标出来', async ({ page }) => {
  await serve(page, () => longDoc() + '\n\n> [!note]- 折叠\n> 藏在**折叠块**里的蓝鲸\n\n```js\nconst whale = 1\n```')
  await page.goto(`${url}&find=${encodeURIComponent('用来撑开')}&line=${encodeURIComponent('第 43 段。这里是一些用来撑开高度的文字。')}`)
  const found = page.locator('.found')
  await expect(found).toHaveText('用来撑开')
  await expect(found).toBeInViewport()
  await expect(page.locator('p:has(.found)')).toContainText('第 43 段')
  await page.goto(`${url}&find=${encodeURIComponent('蓝鲸')}&line=${encodeURIComponent('> 藏在**折叠块**里的蓝鲸')}`)
  await expect(found).toBeInViewport()
  // 代码着色之后标记仍在。
  await page.goto(`${url}&find=WHALE&line=${encodeURIComponent('const whale = 1')}`)
  await expect(page.locator('.hljs-keyword')).toBeVisible()
  await expect(found).toHaveText('whale')
})

test('音量键翻页：一次将近一屏，能翻回来', async ({ page }) => {
  await serve(page, () => longDoc())
  await page.goto(url)
  await page.waitForTimeout(400)
  const turn = async (direction: number) => {
    await page.evaluate((d) => (window as any).mori.receive({ t: 'page', direction: d }), direction)
    await page.waitForTimeout(700)
    return page.evaluate(() => scrollY)
  }
  const y = await turn(1)
  expect(y).toBeGreaterThan(915 * 0.8)
  expect(y).toBeLessThan(915)
  expect(await turn(-1)).toBe(0)
})

test('换成思源宋体后仍停在同一段', async ({ page }) => {
  await serve(page, () => longDoc())
  await page.goto(url)
  await readTo(page, 5000)
  const before = await snapshot(page)
  await page.evaluate((s) => (window as any).mori.receive({ t: 'settings', settings: s }), { theme: 'white', font: 'serif', fontSize: 16, lineHeight: 1.85, margin: 22, remoteImages: true })
  await expect.poll(() => page.evaluate(() => [...document.fonts].filter((f) => f.family.includes('Noto Serif SC') && f.status === 'loaded').length)).toBeGreaterThan(0)
  await page.waitForTimeout(500)
  const top = await page.evaluate((b) => document.querySelector(`[data-block="${b}"]`)!.getBoundingClientRect().toJSON(), before.block)
  expect(Math.abs(top.top + top.height * before.ratio - BAR)).toBeLessThan(3)
  await page.screenshot({ path: 'test-results/serif.png' })
})

test('收到主题之前页面透明，不会闪白', async ({ page }) => {
  await page.route('**/main.ts', (route) => route.abort())
  await page.goto('/')
  const backgrounds = await page.evaluate(() => [document.documentElement, document.body].map((e) => getComputedStyle(e).backgroundColor))
  expect(backgrounds).toEqual(['rgba(0, 0, 0, 0)', 'rgba(0, 0, 0, 0)'])
})
