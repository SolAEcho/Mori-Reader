import { describe, expect, it } from 'vitest'
import { locate, parsePosition, type BlockInfo, type Position } from '../src/anchor'

const b = (text: string, ...headings: string[]): BlockInfo => ({ text, headings })
const doc = [b('甲', '甲'), b('一段', '甲'), b('乙', '甲', '乙'), b('二段', '甲', '乙'), b('重复', '甲', '乙'), b('丙', '甲', '丙'), b('重复', '甲', '丙')]
const at = (block: number, patch: Partial<Position> = {}): Position => ({
  v: 1, block, ratio: 0.4, text: doc[block].text, headings: doc[block].headings, percent: block / doc.length, ...patch,
})

describe('locate', () => {
  it('文稿没变时回到原处', () => expect(locate(doc, at(3))).toEqual({ block: 3, ratio: 0.4, by: 'exact' }))
  it('前面插入内容后，按文字找到新位置', () =>
    expect(locate([b('新增', '甲'), b('新增二', '甲'), ...doc], at(3))).toEqual({ block: 5, ratio: 0.4, by: 'text' }))
  it('文字重复时取最近的一处', () => {
    expect(locate([b('新增'), ...doc], at(6))?.block).toBe(7)
    expect(locate([b('新增'), ...doc], at(4))?.block).toBe(5)
  })
  it('该段被改写时退到所在标题', () =>
    expect(locate(doc, at(3, { text: '已经不存在' }))).toEqual({ block: 2, ratio: 0, by: 'heading' }))
  it('内层标题被删时退到外层标题', () =>
    expect(locate(doc, at(3, { text: '没有', headings: ['甲', '没有'] }))).toEqual({ block: 0, ratio: 0, by: 'heading' }))
  it('标题也没有时按百分比', () =>
    expect(locate(doc, at(3, { text: '没有', headings: ['没有'], percent: 0.5 }))).toEqual({ block: 3, ratio: 0, by: 'percent' }))
  it('空文稿不报错', () => expect(locate([], at(3))).toBeNull())
})

it('拒绝无法识别的位置数据', () => {
  expect(parsePosition(null)).toBeNull()
  expect(parsePosition({ v: 2 })).toBeNull()
  expect(parsePosition(at(1))).not.toBeNull()
})
