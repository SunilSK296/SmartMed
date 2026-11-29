import type { Role } from '../types'

export interface NavItem { to: string; label: string; icon: string; roles: Role[]; end?: boolean }
export interface NavGroup { title: string; items: NavItem[] }

const ALL: Role[] = ['PHARMACY_STAFF', 'INVENTORY_MANAGER', 'PHARMACY_MANAGER']
const MGR: Role[] = ['INVENTORY_MANAGER', 'PHARMACY_MANAGER']

/** Single source of truth for navigation and route guards (the backend enforces the same rules independently). */
export const navGroups: NavGroup[] = [
  { title: 'Overview', items: [{ to: '/', label: 'Dashboard', icon: '▦', roles: ALL, end: true }] },
  {
    title: 'Stock',
    items: [
      { to: '/medicines', label: 'Medicines', icon: '💊', roles: ALL },
      { to: '/batches', label: 'Batches', icon: '📦', roles: ALL },
      { to: '/consumption/new', label: 'Record consumption', icon: '➕', roles: ['PHARMACY_STAFF'] },
      { to: '/consumption', label: 'Consumption history', icon: '🕘', roles: ALL, end: true },
      { to: '/inventory', label: 'Inventory dashboard', icon: '📊', roles: MGR },
      { to: '/alerts', label: 'Stock & expiry alerts', icon: '⚠️', roles: ALL },
    ],
  },
  {
    title: 'Restock',
    items: [
      { to: '/restock', label: 'Restock queue', icon: '🧮', roles: MGR, end: true },
      { to: '/restock/heap', label: 'Heap visualizer', icon: '🌳', roles: MGR },
      { to: '/restock/emergency', label: 'Emergency restock', icon: '🚨', roles: ['PHARMACY_MANAGER'] },
      { to: '/restock/approvals', label: 'Approvals', icon: '✅', roles: ['INVENTORY_MANAGER'] },
    ],
  },
  {
    title: 'Procurement',
    items: [
      { to: '/suppliers', label: 'Suppliers', icon: '🏭', roles: MGR },
      { to: '/purchase-orders', label: 'Purchase orders', icon: '🧾', roles: MGR },
      { to: '/receipts', label: 'Stock receipt', icon: '🚚', roles: ['INVENTORY_MANAGER'] },
    ],
  },
  {
    title: 'Insights',
    items: [
      { to: '/reports', label: 'Reports & analytics', icon: '📈', roles: MGR },
      { to: '/audit', label: 'Audit log', icon: '🔍', roles: MGR },
      { to: '/engines', label: 'Engine monitoring', icon: '⚙️', roles: MGR },
    ],
  },
  { title: 'Account', items: [{ to: '/profile', label: 'Profile & settings', icon: '👤', roles: ALL }] },
]
