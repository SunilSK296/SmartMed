import { lazy, Suspense } from 'react'
import { Route, Routes, Navigate } from 'react-router-dom'
import { AppLayout } from './layouts/AppLayout'
import { RequireAuth, RequireRole } from './components/RouteGuards'
import { Loading } from './components/ui'
import LoginPage from './pages/LoginPage'
const DashboardPage = lazy(() => import('./pages/DashboardPage'))
const MedicinesPage = lazy(() => import('./pages/MedicinesPage'))
const MedicineDetailPage = lazy(() => import('./pages/MedicineDetailPage'))
const BatchesPage = lazy(() => import('./pages/BatchesPage'))
const ConsumptionEntryPage = lazy(() => import('./pages/ConsumptionEntryPage'))
const ConsumptionHistoryPage = lazy(() => import('./pages/ConsumptionHistoryPage'))
const InventoryPage = lazy(() => import('./pages/InventoryPage'))
const AlertsPage = lazy(() => import('./pages/AlertsPage'))
const RestockQueuePage = lazy(() => import('./pages/RestockQueuePage'))
const HeapVisualizerPage = lazy(() => import('./pages/HeapVisualizerPage'))
const EmergencyRestockPage = lazy(() => import('./pages/EmergencyRestockPage'))
const ApprovalsPage = lazy(() => import('./pages/ApprovalsPage'))
const SuppliersPage = lazy(() => import('./pages/SuppliersPage'))
const PurchaseOrdersPage = lazy(() => import('./pages/PurchaseOrdersPage'))
const StockReceiptPage = lazy(() => import('./pages/StockReceiptPage'))
const ReportsPage = lazy(() => import('./pages/ReportsPage'))
const AuditLogsPage = lazy(() => import('./pages/AuditLogsPage'))
const EngineMonitorPage = lazy(() => import('./pages/EngineMonitorPage'))
const ProfilePage = lazy(() => import('./pages/ProfilePage'))
import type { Role } from './types'

const MGR: Role[] = ['INVENTORY_MANAGER', 'PHARMACY_MANAGER']

export default function App() {
  return (
    <Suspense fallback={<div className="pt-24"><Loading /></div>}>
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route element={<RequireAuth />}>
        <Route element={<AppLayout />}>
          <Route index element={<DashboardPage />} />
          <Route path="medicines" element={<MedicinesPage />} />
          <Route path="medicines/:id" element={<MedicineDetailPage />} />
          <Route path="batches" element={<BatchesPage />} />
          <Route element={<RequireRole roles={['PHARMACY_STAFF']} />}>
            <Route path="consumption/new" element={<ConsumptionEntryPage />} />
          </Route>
          <Route path="consumption" element={<ConsumptionHistoryPage />} />
          <Route path="alerts" element={<AlertsPage />} />
          <Route element={<RequireRole roles={MGR} />}>
            <Route path="inventory" element={<InventoryPage />} />
            <Route path="restock" element={<RestockQueuePage />} />
            <Route path="restock/heap" element={<HeapVisualizerPage />} />
            <Route path="suppliers" element={<SuppliersPage />} />
            <Route path="purchase-orders" element={<PurchaseOrdersPage />} />
            <Route path="reports" element={<ReportsPage />} />
            <Route path="audit" element={<AuditLogsPage />} />
            <Route path="engines" element={<EngineMonitorPage />} />
          </Route>
          <Route element={<RequireRole roles={['PHARMACY_MANAGER']} />}>
            <Route path="restock/emergency" element={<EmergencyRestockPage />} />
          </Route>
          <Route element={<RequireRole roles={['INVENTORY_MANAGER']} />}>
            <Route path="restock/approvals" element={<ApprovalsPage />} />
            <Route path="receipts" element={<StockReceiptPage />} />
          </Route>
          <Route path="profile" element={<ProfilePage />} />
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
    </Suspense>
  )
}
