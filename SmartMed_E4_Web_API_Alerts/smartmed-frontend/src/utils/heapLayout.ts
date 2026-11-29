export interface Positioned { index: number; parent: number; x: number; y: number; level: number }

/**
 * Tree layout of an array-backed 4-ary heap:
 * Level L starts at index (4^L - 1) / 3 and contains 4^L nodes.
 * Level = floor(log4(3*i + 1)). Parent = floor((i - 1) / 4).
 */
export function layoutHeap(size: number, width: number, levelGap = 86, top = 34): Positioned[] {
  const out: Positioned[] = []
  for (let i = 0; i < size; i++) {
    const level = i === 0 ? 0 : Math.floor(Math.log(3 * i + 1) / Math.log(4))
    const firstInLevel = Math.round((4 ** level - 1) / 3)
    const posInLevel = i - firstInLevel
    const slots = 4 ** level
    out.push({
      index: i,
      parent: i === 0 ? -1 : Math.floor((i - 1) / 4),
      level,
      x: ((posInLevel + 0.5) / slots) * width,
      y: top + level * levelGap
    })
  }
  return out
}

export const heapHeight = (size: number, levelGap = 86, top = 34) =>
  size === 0 ? 0 : top * 2 + (size === 1 ? 0 : Math.floor(Math.log(3 * (size - 1) + 1) / Math.log(4))) * levelGap
