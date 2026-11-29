import { describe, expect, it } from 'vitest'
import { pct, relativeDays, roleLabel, titleCase } from './format'

describe('format helpers', () => {
  it('formats roles and enums', () => {
    expect(roleLabel('INVENTORY_MANAGER')).toBe('Inventory Manager')
    expect(titleCase('LOW_STOCK')).toBe('Low Stock')
  })
  it('formats percentages and relative expiry', () => {
    expect(pct(0.456)).toBe('46%')
    expect(relativeDays(-3)).toBe('expired 3d ago')
    expect(relativeDays(0)).toBe('expires today')
    expect(relativeDays(12)).toBe('in 12d')
  })
})
