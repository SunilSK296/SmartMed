export interface Positioned { index: number; parent: number; x: number; y: number; level: number }

/**
 * Tree layout of an array-backed binary heap: level = floor(log2(i+1)); within a level the nodes are spread evenly
 * over the width, so a node sits below the middle of its two children's slots.
 */
export function layoutHeap(size: number, width: number, levelGap = 86, top = 34): Positioned[] {
  const out: Positioned[] = []
  for (let i = 0; i < size; i++) {
    const level = Math.floor(Math.log2(i + 1))
    const posInLevel = i - (2 ** level - 1)
    const slots = 2 ** level
    out.push({ index: i, parent: i === 0 ? -1 : Math.floor((i - 1) / 2), level, x: ((posInLevel + 0.5) / slots) * width, y: top + level * levelGap })
  }
  return out
}

export const heapHeight = (size: number, levelGap = 86, top = 34) => (size === 0 ? 0 : top * 2 + Math.floor(Math.log2(size)) * levelGap)
