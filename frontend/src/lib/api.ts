/**
 * API 客户端：统一后端地址、错误映射与 requestId。
 *
 * 约定（docs/api-contract.md）：
 * - 后端统一错误格式 {"error":{"code","message"},"requestId"}；
 * - 前端必须区分：加载中 / 空 / 失败 / 成功 / 结果未知；
 * - 未确认写入（超时、网络中断）不得当作成功，也不得当作明确失败；
 * - 关键写操作（M 阶段为到货、库存等）需携带稳定的幂等键：同一次业务意图
 *   在重试时复用同一个键，不能每次重试都生成新键。
 */

const API_BASE = '/api/v1'

export interface ApiError {
  code: string
  message: string
  requestId: string
  /** true 表示请求已发出但结果未知（网络中断/超时），禁止按成功或失败处理 */
  unknown: boolean
}

export class ApiClientError extends Error implements ApiError {
  code: string
  requestId: string
  unknown: boolean

  constructor(err: ApiError) {
    super(err.message)
    this.code = err.code
    this.requestId = err.requestId
    this.unknown = err.unknown
  }
}

async function parseError(response: Response): Promise<ApiClientError> {
  try {
    const body = await response.json()
    const err = body?.error ?? {}
    return new ApiClientError({
      code: err.code ?? 'UNKNOWN',
      message: err.message ?? `请求失败（HTTP ${response.status}）`,
      requestId: body?.requestId ?? '-',
      unknown: false
    })
  } catch {
    return new ApiClientError({
      code: 'UNKNOWN',
      message: `请求失败（HTTP ${response.status}）`,
      requestId: '-',
      unknown: false
    })
  }
}

export async function apiRequest<T>(
  path: string,
  options: RequestInit & { idempotencyKey?: string } = {}
): Promise<T> {
  const { idempotencyKey, headers, ...rest } = options
  let response: Response
  try {
    response = await fetch(`${API_BASE}${path}`, {
      ...rest,
      headers: {
        'Content-Type': 'application/json',
        ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}),
        ...(headers ?? {})
      }
    })
  } catch {
    // 网络层失败：结果未知，调用方必须显示"结果未知"而不是成功/明确失败
    throw new ApiClientError({
      code: 'NETWORK_UNKNOWN',
      message: '网络异常，提交结果未知，请勿重复提交新请求',
      requestId: '-',
      unknown: true
    })
  }
  if (!response.ok) {
    throw await parseError(response)
  }
  return (await response.json()) as T
}

export function checkHealth(): Promise<{ status: string }> {
  return apiRequest('/health')
}

export function checkReady(): Promise<{ status: string; database: string }> {
  return apiRequest('/ready')
}

// ---- 认证（R01）----

export interface Actor {
  userId: string
  username: string
  role: string
}

export function login(username: string, password: string): Promise<{ user: Actor }> {
  return apiRequest('/auth/login', {
    method: 'POST',
    body: JSON.stringify({ username, password }),
    credentials: 'include'
  })
}

export function logout(): Promise<{ ok: boolean }> {
  return apiRequest('/auth/logout', {
    method: 'POST',
    credentials: 'include'
  })
}

/** 会话过期/未登录时抛出 ApiClientError（code=UNAUTHENTICATED） */
export function me(): Promise<{ user: Actor }> {
  return apiRequest('/auth/me', { credentials: 'include' })
}

// ---- 基础数据（R02 最小）----

export interface Customer {
  id: string
  name: string
  contact: string | null
  phone: string | null
  active: boolean
}

export interface Part {
  id: string
  partNo: string
  name: string
  spec: string | null
  active: boolean
}

export function listCustomers(): Promise<{ customers: Customer[] }> {
  return apiRequest('/customers', { credentials: 'include' })
}

export function createCustomer(name: string, contact: string, phone: string): Promise<{ customer: Customer }> {
  return apiRequest('/customers', {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify({ name, contact, phone })
  })
}

export function listParts(): Promise<{ parts: Part[] }> {
  return apiRequest('/parts', { credentials: 'include' })
}

export interface Supplier {
  id: string
  name: string
  contact: string | null
  phone: string | null
  active: boolean
}

export function listSuppliers(): Promise<{ suppliers: Supplier[] }> {
  return apiRequest('/suppliers', { credentials: 'include' })
}

export function createSupplier(name: string, contact: string, phone: string): Promise<{ supplier: Supplier }> {
  return apiRequest('/suppliers', {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify({ name, contact, phone })
  })
}

export function createPart(partNo: string, name: string, spec: string): Promise<{ part: Part }> {
  return apiRequest('/parts', {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify({ partNo, name, spec })
  })
}

// ---- 订单（R03）----

export interface OrderView {
  id: string
  orderNo: string
  customerId: string
  customerName: string
  partId: string
  partNo: string
  partName: string
  quantity: number
  unitPrice: string
  totalAmount: string
  spec: string | null
  dueDate: string
  note: string | null
  status: string
  createdAt: string
}

export interface OrderListResult {
  orders: OrderView[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export function listOrders(keyword: string, page = 0, size = 20): Promise<OrderListResult> {
  const params = new URLSearchParams({ page: String(page), size: String(size) })
  if (keyword.trim()) params.set('keyword', keyword.trim())
  return apiRequest(`/orders?${params.toString()}`, { credentials: 'include' })
}

export function createOrder(body: {
  customerId: string
  partId: string
  quantity: number
  unitPrice: string
  spec?: string
  dueDate: string
  note?: string
}): Promise<{ order: OrderView }> {
  return apiRequest('/orders', {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify(body)
  })
}

// ---- 订单利润（R15，M：仅 ADMIN；销售额−采购−生产成本）----

export interface ProfitView {
  orderId: string
  orderNo: string
  orderStatus: string
  salesAmount: string
  purchaseCost: string
  productionCost: string
  profit: string
  marginRate: string
}

export function orderProfit(orderId: string): Promise<{ profit: ProfitView }> {
  return apiRequest(`/orders/${orderId}/profit`, { credentials: 'include' })
}

// ---- 订单时间线（R16）与导出（R19）----

export interface TimelineEvent {
  at: string
  actor: string
  event: string
  quantity: number | null
  note: string | null
}

export function orderTimeline(orderId: string): Promise<{
  orderId: string
  orderNo: string
  orderStatus: string
  events: TimelineEvent[]
}> {
  return apiRequest(`/orders/${orderId}/timeline`, { credentials: 'include' })
}

/** 导出 xlsx（仅 ADMIN）：走 blob 下载，由浏览器保存文件。 */
export async function exportOrders(keyword: string): Promise<void> {
  const params = new URLSearchParams()
  if (keyword.trim()) params.set('keyword', keyword.trim())
  const res = await fetch(`/api/v1/orders/export?${params.toString()}`, {
    credentials: 'include'
  })
  if (!res.ok) {
    const err = await parseError(res)
    throw err
  }
  const blob = await res.blob()
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = res.headers.get('Content-Disposition')?.match(/filename=(.+)/)?.[1] ?? 'orders.xlsx'
  a.click()
  URL.revokeObjectURL(url)
}

// ---- 采购（R04，M：一订单一采购单、单配件、手选供应商）----

export interface PurchaseView {
  id: string
  purchaseNo: string
  orderId: string
  orderNo: string
  supplierId: string
  supplierName: string
  partId: string
  partNo: string
  partName: string
  quantity: number
  unitPrice: string
  totalAmount: string
  note: string | null
  status: string
  createdAt: string
}

export interface PurchaseListResult {
  purchases: PurchaseView[]
  totalElements: number
}

export function listPurchases(keyword: string, page = 0, size = 20): Promise<PurchaseListResult> {
  const params = new URLSearchParams({ page: String(page), size: String(size) })
  if (keyword.trim()) params.set('keyword', keyword.trim())
  return apiRequest(`/purchase-orders?${params.toString()}`, { credentials: 'include' })
}

export function createPurchase(body: {
  orderId: string
  supplierId: string
  partId: string
  quantity: number
  unitPrice: string
  note?: string
}): Promise<{ purchase: PurchaseView }> {
  return apiRequest('/purchase-orders', {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify(body)
  })
}

// ---- 到货（R05，全项目第一个幂等入口：Idempotency-Key 必填）----

export interface ArrivalView {
  id: string
  purchaseOrderId: string
  purchaseNo: string
  quantity: number
  arrivedBy: string
  arrivedAt: string
  note: string | null
  arrivalAccumulated: number
  purchaseQuantity: number
  purchaseStatus: string
  replayed: boolean
}

/**
 * 登记到货。幂等语义：
 * - 同一次业务意图（同一张采购单的这一次到货）在重试时必须复用同一个 Idempotency-Key；
 * - 同键同体 → 返回原到货记录（replayed=true），不重复计累计；
 * - 同键异体 → 409 IDEMPOTENCY_CONFLICT；
 * - 网络中断（unknown=true）时结果未知，禁止换新键重发。
 */
export function registerArrival(body: {
  purchaseOrderId: string
  quantity: number
  note?: string
}, idempotencyKey: string): Promise<{ arrival: ArrivalView }> {
  return apiRequest('/arrivals', {
    method: 'POST',
    credentials: 'include',
    headers: { 'Idempotency-Key': idempotencyKey },
    body: JSON.stringify(body)
  })
}

/** 查询某采购单的到货记录列表（登录即可，A07：管理员可查）。 */
export function listArrivals(purchaseOrderId: string): Promise<{ arrivals: { quantity: number }[] }> {
  return apiRequest(`/arrivals?purchaseOrderId=${purchaseOrderId}`, {
    credentials: 'include'
  })
}

/** 为一次新的到货业务意图生成稳定随机键（UUID）。 */
export function newIdempotencyKey(): string {
  return typeof crypto !== 'undefined' && crypto.randomUUID
    ? crypto.randomUUID()
    : `k-${Date.now()}-${Math.random().toString(36).slice(2)}`
}

// ---- 部门 / 员工（R07 前置基础数据；R08 部门资源范围依据）----

export interface Department {
  id: string
  code: string
  name: string
  active: boolean
}

export interface Employee {
  id: string
  adminUserId: string
  username: string
  name: string
  departmentId: string
  departmentName: string
  active: boolean
}

export function listDepartments(): Promise<{ departments: Department[] }> {
  return apiRequest('/departments', { credentials: 'include' })
}

export function listEmployees(): Promise<{ employees: Employee[] }> {
  return apiRequest('/employees', { credentials: 'include' })
}

// ---- 生产（R07/R08：单价开关字段裁剪在服务端，前端仅展示后端下发的字段）----

export interface ProductionTask {
  id: string
  taskNo: string
  orderId: string
  orderNo: string
  partId: string
  partNo: string
  partName: string
  process: string
  departmentId: string
  departmentName: string
  employeeId: string
  employeeName: string
  quantity: number
  /** R08：无权角色该字段为 null（服务端裁剪），不靠前端隐藏 */
  unitPrice: string | null
  priceVisible: boolean
  dueDate: string
  status: string
  feedbackAccumulated: number
  createdAt: string
}

export interface ProductionFeedback {
  id: string
  taskId: string
  quantity: number
  producedBy: string
  producedAt: string
  note: string | null
  feedbackAccumulated: number
  taskQuantity: number
  taskStatus: string
}

export function listProductionTasks(): Promise<{ tasks: ProductionTask[] }> {
  return apiRequest('/production-tasks', { credentials: 'include' })
}

export function createProductionTask(body: {
  orderId: string
  process: string
  departmentId: string
  employeeId: string
  quantity: number
  unitPrice: string
  dueDate: string
  priceVisible: boolean
}): Promise<{ task: ProductionTask }> {
  return apiRequest('/production-tasks', {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify(body)
  })
}

export function submitProductionFeedback(taskId: string, body: {
  quantity: number
  note?: string
}): Promise<{ feedback: ProductionFeedback }> {
  return apiRequest(`/production-tasks/${taskId}/feedback`, {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify(body)
  })
}

export function setPriceVisibility(taskId: string, visible: boolean): Promise<{ task: ProductionTask }> {
  return apiRequest(`/production-tasks/${taskId}/price-visibility`, {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify({ visible })
  })
}

// ---- 质检（R09 M：录入与 PASS 决策分离；保存 ≠ 放行）----

export interface QcRecord {
  id: string
  taskId: string
  taskNo: string
  orderId: string
  orderNo: string
  taskQuantity: number | null
  producedQuantity: number | null
  inspectedQuantity: number | null
  qualifiedQuantity: number | null
  unqualifiedQuantity: number | null
  decision: string
  releasedQuantity: number
  /** PENDING_RECORD / RECORDED / PASSED */
  status: string
  dispatchedBy: string
  dispatchedAt: string
  inspectedBy: string | null
  inspectedAt: string | null
  decidedBy: string | null
  decidedAt: string | null
  note: string | null
}

export function listQcRecords(): Promise<{ qcRecords: QcRecord[] }> {
  return apiRequest('/qc-records', { credentials: 'include' })
}

export function dispatchQc(taskId: string, note?: string): Promise<{ qcRecord: QcRecord }> {
  return apiRequest('/qc-records', {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify({ taskId, note })
  })
}

export function recordQcInspection(qcId: string, body: {
  inspectedQuantity: number
  qualifiedQuantity: number
  unqualifiedQuantity: number
  note?: string
}): Promise<{ qcRecord: QcRecord }> {
  return apiRequest(`/qc-records/${qcId}/inspection`, {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify(body)
  })
}

export function decideQc(qcId: string, decision: 'PASS'): Promise<{ qcRecord: QcRecord }> {
  return apiRequest(`/qc-records/${qcId}/decision`, {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify({ decision })
  })
}

// ---- 包装与发货（R10/R11 M；闸门公式在服务端）----

export interface LogisticsView {
  orderId: string
  orderNo: string
  status: string
  orderQuantity: number
  releasedQuantity: number
  packagedAccumulated: number
  shippedAccumulated: number
  packageRemaining: number
  shipRemaining: number
  owedRemaining: number
  packagingDispatched: boolean
  shippingTriggered: boolean
}

export interface PackageRecord {
  id: string
  orderId: string
  quantity: number
  packedAt: string
  note: string | null
  replayed?: boolean
}

export interface ShipmentRecord {
  id: string
  orderId: string
  quantity: number
  shippedAt: string
  note: string | null
  shippedAccumulated: number
  orderQuantity: number | null
  orderStatus: string | null
  replayed: boolean
}

export function getLogistics(orderId: string): Promise<{ logistics: LogisticsView }> {
  return apiRequest(`/orders/${orderId}/logistics`, { credentials: 'include' })
}

export function dispatchPackaging(orderId: string): Promise<{ logistics: LogisticsView }> {
  return apiRequest(`/orders/${orderId}/packaging-dispatch`, {
    method: 'POST',
    credentials: 'include'
  })
}

export function registerPackaging(orderId: string, quantity: number, note?: string): Promise<{ packageRecord: PackageRecord }> {
  return apiRequest(`/orders/${orderId}/packaging`, {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify({ quantity, note })
  })
}

export function triggerShipping(orderId: string): Promise<{ logistics: LogisticsView }> {
  return apiRequest(`/orders/${orderId}/shipping-trigger`, {
    method: 'POST',
    credentials: 'include'
  })
}

export function registerShipment(orderId: string, idempotencyKey: string, quantity: number, note?: string): Promise<{ shipment: ShipmentRecord }> {
  return apiRequest(`/orders/${orderId}/shipments`, {
    method: 'POST',
    credentials: 'include',
    headers: { 'Idempotency-Key': idempotencyKey },
    body: JSON.stringify({ quantity, note })
  })
}

// ---- 库存（R13 配件 / R14 成品 M；手工调整+流水+搜索；幂等键必填）----

export interface InventoryItem {
  inventoryId: string | null
  displayName: string
  spec: string | null
  source: string | null
  quantity: number | null
  partId: string | null
  productKey: string | null
}

export interface AdjustResult {
  logId: string
  inventoryType: 'PART' | 'PRODUCT'
  resourceKey: string
  delta: number
  beforeQuantity: number
  afterQuantity: number
  replayed: boolean
}

export interface InventoryLog {
  logId: string
  inventoryType: 'PART' | 'PRODUCT'
  resourceKey: string
  displayName: string
  delta: number
  beforeQuantity: number
  afterQuantity: number
  reason: string
  operatedAt: string
}

export function listPartInventory(keyword?: string): Promise<{ items: InventoryItem[] }> {
  const q = keyword?.trim() ? `?keyword=${encodeURIComponent(keyword.trim())}` : ''
  return apiRequest(`/inventory/parts${q}`, { credentials: 'include' })
}

export function listProductInventory(keyword?: string): Promise<{ items: InventoryItem[] }> {
  const q = keyword?.trim() ? `?keyword=${encodeURIComponent(keyword.trim())}` : ''
  return apiRequest(`/inventory/products${q}`, { credentials: 'include' })
}

/** R17 订单附件（M）：列表登录即可；上传仅 ADMIN；下载直接用 URL（会话 Cookie 鉴权）。 */
export interface AttachmentView {
  id: string
  orderId: string
  fileName: string
  contentType: string
  sizeBytes: number
  uploadedByUsername: string
  createdAt: string
}

export function listAttachments(orderId: string): Promise<{ attachments: AttachmentView[] }> {
  return apiRequest(`/orders/${orderId}/attachments`, { credentials: 'include' })
}

export function attachmentDownloadUrl(id: string): string {
  return `${API_BASE}/attachments/${id}/download`
}

/** multipart 上传：apiRequest 默认 JSON，这里单独 fetch。失败可重试（新文件即新记录）。 */
export async function uploadAttachment(orderId: string, file: File): Promise<{ attachment: AttachmentView }> {
  const form = new FormData()
  form.append('file', file)
  const res = await fetch(`${API_BASE}/orders/${orderId}/attachments`, {
    method: 'POST',
    credentials: 'include',
    body: form
  })
  const data = await res.json().catch(() => null)
  if (!res.ok) {
    throw new ApiClientError({
      message: data?.error?.message ?? `上传失败（HTTP ${res.status}）`,
      code: data?.error?.code ?? 'UPLOAD_FAILED',
      requestId: data?.requestId ?? '',
      unknown: false
    })
  }
  return data
}

export function listInventoryLogs(keyword?: string, limit = 50): Promise<{ logs: InventoryLog[] }> {
  const params = new URLSearchParams({ limit: String(limit) })
  if (keyword?.trim()) params.set('keyword', keyword.trim())
  return apiRequest(`/inventory/logs?${params.toString()}`, { credentials: 'include' })
}

export function adjustPartInventory(partId: string, idempotencyKey: string, delta: number, reason: string): Promise<{ adjustment: AdjustResult }> {
  return apiRequest(`/inventory/parts/${partId}/adjust`, {
    method: 'POST',
    credentials: 'include',
    headers: { 'Idempotency-Key': idempotencyKey },
    body: JSON.stringify({ delta, reason })
  })
}

export function adjustProductInventory(idempotencyKey: string, body: {
  productName: string
  spec?: string
  source?: string
  delta: number
  reason: string
}): Promise<{ adjustment: AdjustResult }> {
  return apiRequest('/inventory/products/adjust', {
    method: 'POST',
    credentials: 'include',
    headers: { 'Idempotency-Key': idempotencyKey },
    body: JSON.stringify(body)
  })
}

// ---------- R23 审计（仅 ADMIN） ----------

export interface AuditLogView {
  id: string
  requestId: string
  actorUsername: string
  actorRole: string
  method: string
  path: string
  statusCode: number
  result: string
  at: string
}

export function listAuditLogs(params: { actor?: string; path?: string; page?: number }): Promise<{ logs: AuditLogView[]; totalElements: number; page: number }> {
  const q = new URLSearchParams()
  if (params.actor?.trim()) q.set('actor', params.actor.trim())
  if (params.path?.trim()) q.set('path', params.path.trim())
  if (params.page) q.set('page', String(params.page))
  return apiRequest(`/audit-logs?${q.toString()}`, { credentials: 'include' })
}

// ---------- R22 异常上报 ----------

export interface ExceptionReportView {
  id: string
  reportedByUsername: string
  departmentName: string
  resourceType: string
  resourceId: string
  description: string
  status: string
  createdAt: string
  adminReply: string | null
  adminReplyByUsername: string | null
  adminReplyAt: string | null
}

export function listExceptions(): Promise<{ exceptionReports: ExceptionReportView[] }> {
  return apiRequest('/exceptions', { credentials: 'include' })
}

/** R22-S：管理员已阅并回复建议（仅 ADMIN；OPEN → CLOSED）。 */
export function replyException(id: string, reply: string): Promise<{ exceptionReport: ExceptionReportView }> {
  return apiRequest(`/exceptions/${id}/reply`, {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify({ reply })
  })
}

export function createExceptionReport(body: {
  resourceType: string
  resourceId: string
  description: string
}): Promise<{ exceptionReport: ExceptionReportView }> {
  return apiRequest('/exceptions', {
    method: 'POST',
    credentials: 'include',
    body: JSON.stringify(body)
  })
}

// ---------- R20 通知 ----------

export interface NotificationView {
  id: string
  eventType: string
  message: string
  readFlag: boolean
  createdAt: string
}

export function listNotifications(): Promise<{ notifications: NotificationView[]; unread: number }> {
  return apiRequest('/notifications', { credentials: 'include' })
}

export function markNotificationRead(id: string): Promise<{ notification: NotificationView }> {
  return apiRequest(`/notifications/${id}/read`, { method: 'POST', credentials: 'include' })
}

// ---------- R21 看板（仅 ADMIN） ----------

export interface DashboardView {
  orderStatusCounts: { status: string; count: number }[]
  production: { taskCount: number; taskQuantity: number; feedbackTotal: number }
  profit: { salesAmount: string; purchaseCost: string; productionCost: string; profit: string }
}

export function getDashboard(): Promise<DashboardView> {
  return apiRequest('/dashboard', { credentials: 'include' })
}
