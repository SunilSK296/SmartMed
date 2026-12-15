import { describe, expect, it } from 'vitest'
import { heapHeight, layoutHeap } from './heapLayout'

describe('layoutHeap', () => {
  it('places the root centred on top and children on the next level', () => {
    const l = layoutHeap(7, 800)
    expect(l[0]).toMatchObject({ index: 0, parent: -1, level: 0, x: 400 })
    expect(l[1].level).toBe(1)
    expect(l[2].level).toBe(1)
    expect(l[3].level).toBe(2)
    expect(l[6].level).toBe(2)
  })
  it('keeps parents horizontally centred over their children', () => {
    const l = layoutHeap(7, 800)
    expect((l[1].x + l[2].x) / 2).toBeCloseTo(l[0].x)
    expect((l[3].x + l[4].x) / 2).toBeCloseTo(l[1].x)
    expect((l[5].x + l[6].x) / 2).toBeCloseTo(l[2].x)
  })
  it('assigns the array-index parent', () => {
    const l = layoutHeap(10, 800)
    expect(l.map((n) => n.parent)).toEqual([-1, 0, 0, 1, 1, 2, 2, 3, 3, 4])
  })
  it('computes a height that grows with the number of levels', () => {
    expect(heapHeight(0)).toBe(0)
    expect(heapHeight(15)).toBeGreaterThan(heapHeight(3))
  })
})
