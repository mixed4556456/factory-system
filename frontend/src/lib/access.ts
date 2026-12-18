// 角色 → 可见菜单映射（体验层过滤；真正的权限始终由服务端校验，见 docs/permissions.md）
export interface MenuItem {
  to: string
  label: string
}

const M = (to: string, label: string): MenuItem => ({ to, label })

const OVERVIEW = M('/', '总览')
const NOTIFICATIONS = M('/notifications', '通知')
const INVENTORY = M('/inventory', '库存')
const EXCEPTIONS = M('/exceptions', '异常')
// ADMIN 可建单（标签不带后缀）；业务角色对订单仅只读，菜单上标明
const ORDERS_FULL = M('/orders', '订单')
const ORDERS_RO = M('/orders', '订单（只读）')

export const ROLE_MENUS: Record<string, MenuItem[]> = {
  ADMIN: [
    OVERVIEW, ORDERS_FULL, M('/purchases', '采购'), M('/production', '生产'), M('/qc', '质检'),
    M('/logistics', '物流'), INVENTORY, EXCEPTIONS, M('/audit', '审计'), NOTIFICATIONS, M('/dashboard', '看板')
  ],
  PURCHASING: [OVERVIEW, ORDERS_RO, M('/purchases', '采购'), INVENTORY, NOTIFICATIONS],
  PRODUCTION: [OVERVIEW, ORDERS_RO, M('/production', '生产'), EXCEPTIONS, NOTIFICATIONS],
  QC: [OVERVIEW, ORDERS_RO, M('/qc', '质检'), NOTIFICATIONS],
  LOGISTICS: [OVERVIEW, ORDERS_RO, M('/purchases', '采购（仅登记到货）'), M('/logistics', '物流'), INVENTORY, NOTIFICATIONS],
  PACKING: [OVERVIEW, M('/logistics', '物流')]
}

/** 未登录返回空数组；未知角色按无权限处理（不渲染任何菜单） */
export function menusFor(role: string | null | undefined): MenuItem[] {
  if (!role) return []
  return ROLE_MENUS[role] ?? []
}

/** 路由守卫用：判断角色可访问该路径 */
export function canAccess(role: string | null | undefined, path: string): boolean {
  return menusFor(role).some((m) => m.to === path)
}
