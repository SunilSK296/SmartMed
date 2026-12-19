import type { Role } from '../types'

export interface NavItem { to: string; label: string; icon: string; roles: Role[]; end?: boolean }
export interface NavGroup { title: string; items: NavItem[] }

const ALL: Role[] = ['PHARMACY_STAFF', 'INVENTORY_MANAGER', 'PHARMACY_MANAGER']
const MGR: Role[] = ['INVENTORY_MANAGER', 'PHARMACY_MANAGER']

export const navGroups: NavGroup[] = [
  { title: 'Overview', items: [{ to: '/', label: 'Dashboard', icon: 'DB', roles: ALL, end: true }] },
  {
    title: 'Stock',
    items: [
      { to: '/medicines', label: 'Medicines', icon: 'MD', roles: ALL },
      { to: '/batches', label: 'Batches', icon: 'BT', roles: ALL },
      { to: '/consumption/new', label: 'Record consumption', icon: 'RC', roles: ['PHARMACY_STAFF'] },
      { to: '/consumption', label: 'Consumption history', icon: 'CH', roles: ALL, end: true },
      { to: '/inventory', label: 'Inventory dashboard', icon: 'IV', roles: MGR },
      { to: '/alerts', label: 'Stock & expiry alerts', icon: 'AL', roles: ALL },
    ],
  },
  {
    title: 'Restock',
    items: [
      { to: '/restock', label: 'Restock queue', icon: 'RQ', roles: MGR, end: true },
      { to: '/restock/heap', label: 'Heap visualizer', icon: 'HV', roles: MGR },
      { to: '/restock/emergency', label: 'Emergency restock', icon: 'EM', roles: ['PHARMACY_MANAGER'] },
      { to: '/restock/approvals', label: 'Approvals', icon: 'AP', roles: ['INVENTORY_MANAGER'] },
    ],
  },
  {
    title: 'Procurement',
    items: [
      { to: '/suppliers', label: 'Suppliers', icon: 'SP', roles: MGR },
      { to: '/purchase-orders', label: 'Purchase orders', icon: 'PO', roles: MGR },
      { to: '/receipts', label: 'Stock receipt', icon: 'SR', roles: ['INVENTORY_MANAGER'] },
    ],
  },
  {
    title: 'Insights',
    items: [
      { to: '/reports', label: 'Reports & analytics', icon: 'RP', roles: MGR },
      { to: '/audit', label: 'Audit log', icon: 'AU', roles: MGR },
      { to: '/engines', label: 'Engine monitoring', icon: 'EN', roles: MGR },
    ],
  },
  { title: 'Account', items: [{ to: '/profile', label: 'Profile & settings', icon: 'PF', roles: ALL }] },
]
