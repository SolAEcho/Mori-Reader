import { expect, test, type Page } from '@playwright/test'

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
  expect(Math.abs(top.top + top.height * before.ratio)).toBeLessThan(3)
})

test('改字号、转横屏后仍停在同一段', async ({ page }) => {
  await serve(page, () => longDoc())
  await page.goto(url)
  await readTo(page, 5000)
  const before = await snapshot(page)
  const settings = { theme: 'paper', fontSize: 22, lineHeight: 1.85, margin: 22, remoteImages: true }
  await page.evaluate((s) => (window as any).mori.receive({ t: 'settings', settings: s }), settings)
  await page.waitForTimeout(300)
  expect((await snapshot(page)).block).toBe(before.block)
  await page.setViewportSize({ width: 915, height: 412 })
  await page.waitForTimeout(500)
  const top = await page.evaluate((b) => document.querySelector(`[data-block="${b}"]`)!.getBoundingClientRect().toJSON(), before.block)
  expect(top.top).toBeLessThanOrEqual(2)
  expect(top.bottom).toBeGreaterThanOrEqual(-2)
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
  expect(Math.abs(top.top + top.height * before.ratio)).toBeLessThan(3)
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
  expect(top).toBeLessThanOrEqual(2)
})

test('宽表格和长代码不会撑宽页面', async ({ page }) => {
  for (const sample of ['basic', 'wide-table']) {
    await page.goto(`/?bare&sample=${sample}`)
    await page.waitForTimeout(400)
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(412)
  }
  expect(await page.evaluate(() => { const w = document.querySelector('.table-wrap')!; return w.scrollWidth > w.clientWidth })).toBe(true)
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
