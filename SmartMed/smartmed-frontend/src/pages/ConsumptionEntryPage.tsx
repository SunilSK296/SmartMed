import { useEffect, useState, type FormEvent } from 'react'
import { ConsumptionApi, MedicineApi, MetaApi } from '../services/endpoints'
import { errorCode, errorMessage } from '../services/api'
import { useFetch } from '../hooks/useFetch'
import { useToast } from '../components/Toast'
import { MedicineSelect } from '../components/MedicineSelect'
import { Badge, Button, Card, DataTable, EmptyState, Field, Input, PageHeader, Select, StatusBadge, cx } from '../components/ui'
import type { ConsumptionResponse, ConsumptionUploadResponse, Medicine } from '../types'
import { fmtDateTime, fmtNumber, newKey } from '../utils/format'

export default function ConsumptionEntryPage() {
  const toast = useToast()
  const meta = useFetch(() => MetaApi.get(), [])
  const recent = useFetch(() => ConsumptionApi.history({ size: 6 }), [])

  // Mode: single entry vs upload with excel sheet
  const [tab, setTab] = useState<'single' | 'excel'>('single')

  // Single entry form state
  const [medicine, setMedicine] = useState<Medicine | null>(null)
  const [quantity, setQuantity] = useState(1)
  const [department, setDepartment] = useState('')
  const [when, setWhen] = useState('')
  const [busy, setBusy] = useState(false)
  const [result, setResult] = useState<ConsumptionResponse>()
  const [error, setError] = useState<string>()
  const [key, setKey] = useState(() => newKey('ui'))

  // Excel sheet upload state
  const [file, setFile] = useState<File | null>(null)
  const [uploadBusy, setUploadBusy] = useState(false)
  const [uploadResult, setUploadResult] = useState<ConsumptionUploadResponse | null>(null)
  const [uploadError, setUploadError] = useState<string | null>(null)

  useEffect(() => {
    if (!department && meta.data?.departments.length) {
      setDepartment(meta.data.departments[0])
    }
  }, [meta.data, department])

  const submitSingle = async (e: FormEvent) => {
    e.preventDefault()
    if (!medicine) { setError('Select a medicine first'); return }
    setBusy(true); setError(undefined); setResult(undefined)
    try {
      const r = await ConsumptionApi.record(
        { medicineId: medicine.id, quantity, department, consumedAt: when ? new Date(when).toISOString() : undefined },
        key
      )
      setResult(r)
      if (r.status === 'COMPLETED') {
        toast.success(`${fmtNumber(r.quantity)} units of ${medicine.name} recorded`)
        setKey(newKey('ui')); setQuantity(1)
        setMedicine(await MedicineApi.get(medicine.id))
        recent.reload()
      } else {
        toast.info('Entry accepted and still being processed')
      }
    } catch (err) {
      setError(errorMessage(err))
      if (errorCode(err) === 'INSUFFICIENT_STOCK') {
        MedicineApi.get(medicine.id).then(setMedicine).catch(() => {})
      }
    } finally {
      setBusy(false)
    }
  }

  const handleUpload = async () => {
    if (!file) return
    setUploadBusy(true)
    setUploadError(null)
    try {
      const res = await ConsumptionApi.upload(file)
      setUploadResult(res)
      toast.success(`Processed ${res.totalRows} rows: ${res.successfulRows} succeeded, ${res.failedRows} failed`)
      recent.reload()
    } catch (err) {
      setUploadError(errorMessage(err))
    } finally {
      setUploadBusy(false)
    }
  }

  return (
    <>
      <PageHeader
        title="Record consumption"
        subtitle="Dispense medicine to a department - allocated First-Expiry-First-Out across batches"
      />

      <div className="grid gap-5 lg:grid-cols-5">
        <div className="space-y-5 lg:col-span-3">
          <Card
            title={
              <div className="flex items-center gap-4">
                <button
                  type="button"
                  className={cx(
                    'pb-1 text-sm font-semibold transition border-b-2',
                    tab === 'single'
                      ? 'border-navy-700 text-navy-900'
                      : 'border-transparent text-slate-400 hover:text-slate-600'
                  )}
                  onClick={() => { setTab('single'); setUploadError(null) }}
                >
                  Single Entry
                </button>
                <button
                  type="button"
                  className={cx(
                    'flex items-center gap-1.5 pb-1 text-sm font-semibold transition border-b-2',
                    tab === 'excel'
                      ? 'border-navy-700 text-navy-900'
                      : 'border-transparent text-slate-400 hover:text-slate-600'
                  )}
                  onClick={() => { setTab('excel'); setError(undefined) }}
                >
                  <svg className="h-4 w-4 text-emerald-600" fill="currentColor" viewBox="0 0 24 24">
                    <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8l-6-6zm1.8 14l-1.8-2.6-1.8 2.6H10.5l2.6-3.7-2.5-3.6h1.7l1.7 2.6 1.7-2.6h1.7l-2.5 3.6 2.6 3.7h-1.7zM13 9V3.5L18.5 9H13z" />
                  </svg>
                  Upload with Excel Sheet
                </button>
              </div>
            }
          >
            {tab === 'single' ? (
              <form onSubmit={submitSingle} className="space-y-4">
                <div>
                  <span className="label">Medicine *</span>
                  <MedicineSelect
                    value={medicine}
                    onChange={(m) => { setMedicine(m); setResult(undefined); setError(undefined) }}
                  />
                </div>
                {medicine && (
                  <div className="flex items-center justify-between rounded-lg bg-navy-50 px-3 py-2 text-sm">
                    <span>
                      Available: <b className="tabular-nums">{fmtNumber(medicine.totalQuantity)}</b> {medicine.unit}
                    </span>
                    <StatusBadge value={medicine.stockStatus} />
                  </div>
                )}
                <div className="grid gap-4 sm:grid-cols-2">
                  <Field label="Quantity *">
                    <Input
                      type="number"
                      min={1}
                      step={1}
                      required
                      value={quantity}
                      onChange={(e) => setQuantity(Number(e.target.value))}
                    />
                  </Field>
                  <Field label="Department *">
                    <Select
                      required
                      value={department}
                      onChange={(e) => setDepartment(e.target.value)}
                    >
                      {meta.data?.departments.map((d) => (
                        <option key={d}>{d}</option>
                      ))}
                    </Select>
                  </Field>
                </div>
                <Field label="Date & time" hint="Leave empty for the current time">
                  <Input
                    type="datetime-local"
                    max={new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 16)}
                    value={when}
                    onChange={(e) => setWhen(e.target.value)}
                  />
                </Field>
                {error && (
                  <div role="alert" className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">
                    {error}
                  </div>
                )}
                <Button type="submit" loading={busy} disabled={!medicine || quantity < 1}>
                  Record consumption
                </Button>
              </form>
            ) : (
              <div className="space-y-4">
                <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-slate-200 bg-slate-50 p-3 text-sm">
                  <div>
                    <div className="font-semibold text-navy-900">Need the template format?</div>
                    <div className="text-xs text-slate-500">Download the pre-formatted CSV/Excel template with sample columns.</div>
                  </div>
                  <Button
                    type="button"
                    variant="secondary"
                    small
                    onClick={() => void ConsumptionApi.downloadTemplate().catch((e) => toast.error(errorMessage(e)))}
                  >
                    Download Excel/CSV Template
                  </Button>
                </div>

                <div className="rounded-xl border-2 border-dashed border-slate-300 p-6 text-center hover:border-navy-400 transition bg-white">
                  <input
                    type="file"
                    id="excel-file-input"
                    className="hidden"
                    accept=".xlsx,.xls,.csv"
                    onChange={(e) => {
                      if (e.target.files?.[0]) {
                        setFile(e.target.files[0])
                        setUploadError(null)
                        setUploadResult(null)
                      }
                    }}
                  />
                  <label htmlFor="excel-file-input" className="cursor-pointer block">
                    <svg className="mx-auto h-10 w-10 text-slate-400" fill="none" viewBox="0 0 24 24" stroke="currentColor">
                      <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={1.5} d="M7 16a4 4 0 01-.88-7.903A5 5 0 1115.9 6L16 6a5 5 0 011 9.9M15 13l-3-3m0 0l-3 3m3-3v12" />
                    </svg>
                    <span className="mt-2 block text-sm font-semibold text-navy-900">
                      {file ? file.name : 'Click to select or drag & drop an Excel sheet (.xlsx, .csv)'}
                    </span>
                    <span className="block text-xs text-slate-500 mt-1">
                      {file ? `${(file.size / 1024).toFixed(1)} KB` : 'Columns: Medicine, Quantity, Department, Date'}
                    </span>
                  </label>
                  {file && (
                    <button
                      type="button"
                      className="mt-2 text-xs text-red-600 hover:underline"
                      onClick={() => { setFile(null); setUploadResult(null) }}
                    >
                      Remove file
                    </button>
                  )}
                </div>

                {uploadError && (
                  <div role="alert" className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">
                    {uploadError}
                  </div>
                )}

                <Button
                  type="button"
                  disabled={!file || uploadBusy}
                  loading={uploadBusy}
                  onClick={handleUpload}
                >
                  Upload and Process Sheet
                </Button>
              </div>
            )}
          </Card>

          {tab === 'excel' && uploadResult && (
            <Card title={`Upload Results (${uploadResult.filename})`}>
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-4 mb-4">
                <div className="rounded-lg bg-slate-50 p-3 text-center border border-slate-200">
                  <div className="text-xs text-slate-500 uppercase font-semibold">Total Rows</div>
                  <div className="text-lg font-bold text-navy-900 tabular-nums">{uploadResult.totalRows}</div>
                </div>
                <div className="rounded-lg bg-emerald-50 p-3 text-center border border-emerald-200">
                  <div className="text-xs text-emerald-700 uppercase font-semibold">Successful</div>
                  <div className="text-lg font-bold text-emerald-800 tabular-nums">{uploadResult.successfulRows}</div>
                </div>
                <div className="rounded-lg bg-red-50 p-3 text-center border border-red-200">
                  <div className="text-xs text-red-700 uppercase font-semibold">Failed</div>
                  <div className="text-lg font-bold text-red-800 tabular-nums">{uploadResult.failedRows}</div>
                </div>
                <div className="rounded-lg bg-blue-50 p-3 text-center border border-blue-200">
                  <div className="text-xs text-blue-700 uppercase font-semibold">Total Dispensed</div>
                  <div className="text-lg font-bold text-blue-800 tabular-nums">{fmtNumber(uploadResult.totalQuantityRecorded)}</div>
                </div>
              </div>

              <div className="overflow-x-auto">
                <table className="min-w-full divide-y divide-slate-100 text-sm">
                  <thead className="bg-slate-50">
                    <tr>
                      <th className="th">Row</th>
                      <th className="th">Medicine</th>
                      <th className="th">Qty</th>
                      <th className="th">Department</th>
                      <th className="th">Status</th>
                      <th className="th">FEFO Allocations</th>
                      <th className="th">Detail</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {uploadResult.rows.map((r) => (
                      <tr key={r.rowNumber} className={r.status === 'FAILED' ? 'bg-red-50/50' : ''}>
                        <td className="td font-medium tabular-nums text-slate-500">#{r.rowNumber}</td>
                        <td className="td font-medium text-navy-900">{r.medicineName ?? r.medicineInput}</td>
                        <td className="td tabular-nums">{fmtNumber(r.quantity)}</td>
                        <td className="td">{r.department}</td>
                        <td className="td"><StatusBadge value={r.status} /></td>
                        <td className="td text-xs text-slate-600">
                          {r.allocations.length > 0 ? r.allocations.join(', ') : '-'}
                        </td>
                        <td className="td text-xs">
                          {r.errorMessage ? (
                            <span className="text-red-700 font-medium">{r.errorMessage}</span>
                          ) : r.resultingTotal !== undefined ? (
                            <span className="text-emerald-700">Stock now: {fmtNumber(r.resultingTotal)}</span>
                          ) : '-'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </Card>
          )}
        </div>

        <div className="space-y-5 lg:col-span-2">
          {tab === 'single' && result && (
            <Card title="Result">
              <div className="mb-2 flex items-center gap-2">
                <StatusBadge value={result.status} />
                {result.duplicate && <Badge tone="amber">DUPLICATE - not applied again</Badge>}
              </div>
              <dl className="grid grid-cols-2 gap-y-1 text-sm">
                <dt className="text-slate-500">Quantity</dt>
                <dd className="text-right tabular-nums">{fmtNumber(result.quantity)}</dd>
                <dt className="text-slate-500">Stock now</dt>
                <dd className="text-right tabular-nums">
                  {result.resultingTotal !== undefined ? fmtNumber(result.resultingTotal) : '-'}
                </dd>
                <dt className="text-slate-500">Latency</dt>
                <dd className="text-right tabular-nums">{result.latencyMs} ms</dd>
                <dt className="text-slate-500">Worker thread</dt>
                <dd className="truncate text-right text-xs">{result.worker ?? '-'}</dd>
              </dl>
              {result.allocations.length > 0 && (
                <div className="mt-3">
                  <div className="label">FEFO allocation</div>
                  <ul className="text-sm">
                    {result.allocations.map((a) => (
                      <li key={a} className="rounded bg-slate-50 px-2 py-1">
                        {a}
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </Card>
          )}
          <Card title="Your latest entries" pad={false}>
            <DataTable
              rows={recent.data?.content ?? []}
              rowKey={(c) => c.id}
              empty={<EmptyState title="No entries yet" />}
              columns={[
                { header: 'Medicine', cell: (c) => c.medicineName },
                { header: 'Qty', cell: (c) => fmtNumber(c.quantity) },
                { header: 'When', hideBelow: 'md', cell: (c) => fmtDateTime(c.consumedAt) },
              ]}
            />
          </Card>
        </div>
      </div>
    </>
  )
}
