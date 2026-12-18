/**
 * 状态双语映射与徽章色调（界面显示层；后端英文状态值不变）。
 *
 * 色调规则（用户确认 2026-12-03）：
 * - 红（pending）：标签含"待"——尚未开始，需要行动；
 * - 绿（done）：标签含"完成/已"——该阶段已完结；
 * - 黄（active）：标签含"中"——正在进行；RECORDED 已录入待决策 按用户指定归黄。
 */

export type StatusTone = 'pending' | 'active' | 'done'

export interface StatusBadge {
  /** 中文标签。 */
  label: string
  /** 英文原值（对照显示 + title 提示）。 */
  code: string
  /** 徽章色调。 */
  tone: StatusTone
}

function badge(label: string, tone: StatusTone): (code: string) => StatusBadge {
  return (code: string) => ({ label, code, tone })
}

/** 订单状态（orders.status，8 个，V5 CHECK）。 */
export const ORDER_STATUS: Record<string, StatusBadge> = {
  PENDING_PURCHASE: badge('待采购', 'pending')('PENDING_PURCHASE'),
  PURCHASING: badge('采购中', 'active')('PURCHASING'),
  PENDING_PRODUCTION: badge('待生产', 'pending')('PENDING_PRODUCTION'),
  IN_PRODUCTION: badge('生产中', 'active')('IN_PRODUCTION'),
  PENDING_QC: badge('待质检', 'pending')('PENDING_QC'),
  QC_DONE: badge('质检完成', 'done')('QC_DONE'),
  PACKING: badge('包装中', 'active')('PACKING'),
  SHIPPING: badge('发货中', 'active')('SHIPPING'),
  COMPLETED: badge('已完成', 'done')('COMPLETED')
}

/** 采购单状态（purchase_order.status，V6）。 */
export const PURCHASE_STATUS: Record<string, StatusBadge> = {
  PENDING_ARRIVAL: badge('待到货', 'pending')('PENDING_ARRIVAL'),
  ARRIVED: badge('已到货', 'done')('ARRIVED')
}

/** 生产任务状态（production_task.status，V8）。 */
export const TASK_STATUS: Record<string, StatusBadge> = {
  PENDING_FEEDBACK: badge('待反馈', 'pending')('PENDING_FEEDBACK'),
  FEEDBACK_DONE: badge('反馈完成', 'done')('FEEDBACK_DONE')
}

/** 质检状态（后端由 decision 派生）。 */
export const QC_STATUS: Record<string, StatusBadge> = {
  PENDING_RECORD: badge('待录入', 'pending')('PENDING_RECORD'),
  RECORDED: badge('已录入待决策', 'active')('RECORDED'),
  PASSED: badge('已放行', 'done')('PASSED')
}

/**
 * 查映射：命中返回徽章对象；未命中返回兜底徽章（黄色、标签=英文原值），
 * 保证后端新增状态时前端不空白。
 */
export function statusBadge(map: Record<string, StatusBadge>, value: string | null | undefined): StatusBadge {
  if (!value) return badge('—', 'active')('-')
  return map[value] ?? badge(value, 'active')(value)
}

/** 角色中文名对照（双语展示：admin（管理员））。未命中兜底显示英文原值。 */
export const ROLE_LABELS: Record<string, string> = {
  ADMIN: '管理员',
  PRODUCTION: '生产',
  QC: '质检',
  LOGISTICS: '物流',
  PACKING: '包装'
}

export function roleLabel(role: string | null | undefined): string {
  if (!role) return ''
  return ROLE_LABELS[role] ?? role
}

/** R16 时间线事件中文对照。未命中兜底显示英文原值。 */
export const TIMELINE_EVENT_LABELS: Record<string, string> = {
  ORDER_CREATED: '创建订单',
  PURCHASE_CREATED: '创建采购单',
  ARRIVAL_RECORDED: '登记到货',
  PRODUCTION_DISPATCHED: '下发生产',
  PRODUCTION_FEEDBACK: '生产反馈',
  QC_DISPATCHED: '下发质检',
  QC_RECORDED: '质检录入',
  QC_PASS: '质检放行',
  PACKAGING_RECORDED: '登记包装',
  SHIPMENT_RECORDED: '登记发货',
  ORDER_COMPLETED: '订单完成'
}

export function timelineEventLabel(event: string): string {
  return TIMELINE_EVENT_LABELS[event] ?? event
}

// R22 异常状态：OPEN（待处理）→ 红；CLOSED（已处理）→ 绿。M 仅 OPEN 落库，CLOSED 属 F 处理流。
export const EXCEPTION_STATUS: Record<string, StatusBadge> = {
  OPEN: badge('待处理', 'pending')('OPEN 待处理'),
  CLOSED: badge('已处理', 'done')('CLOSED 已处理')
}

/** R23 审计结果：SUCCESS→绿；ERROR→红。 */
export const AUDIT_RESULT: Record<string, StatusBadge> = {
  SUCCESS: badge('成功', 'done')('SUCCESS'),
  ERROR: badge('失败', 'pending')('ERROR')
}

/** R20 通知事件类型（notification.eventType）。 */
export const NOTIFICATION_EVENT: Record<string, StatusBadge> = {
  QC_PASS: badge('质检放行', 'done')('QC_PASS'),
  ORDER_COMPLETED: badge('订单完成', 'done')('ORDER_COMPLETED'),
  EXCEPTION_REPORTED: badge('异常上报', 'pending')('EXCEPTION_REPORTED'),
  EXCEPTION_REPLIED: badge('异常已处理', 'done')('EXCEPTION_REPLIED')
}
