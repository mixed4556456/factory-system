import { createRouter, createWebHistory } from 'vue-router'

// 路由保护只是交互辅助；真正的权限由后端校验（见 docs/permissions.md）
export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'home', component: () => import('../pages/HomePage.vue') },
    { path: '/login', name: 'login', component: () => import('../pages/LoginPage.vue') },
    { path: '/orders', name: 'orders', component: () => import('../pages/OrdersPage.vue') },
    { path: '/purchases', name: 'purchases', component: () => import('../pages/PurchasePage.vue') },
    { path: '/production', name: 'production', component: () => import('../pages/ProductionPage.vue') },
    { path: '/qc', name: 'qc', component: () => import('../pages/QcPage.vue') },
    { path: '/logistics', name: 'logistics', component: () => import('../pages/LogisticsPage.vue') },
    { path: '/inventory', name: 'inventory', component: () => import('../pages/InventoryPage.vue') },
    { path: '/exceptions', name: 'exceptions', component: () => import('../pages/ExceptionsPage.vue') },
    { path: '/audit', name: 'audit', component: () => import('../pages/AuditPage.vue') },
    { path: '/notifications', name: 'notifications', component: () => import('../pages/NotificationsPage.vue') },
    { path: '/dashboard', name: 'dashboard', component: () => import('../pages/DashboardPage.vue') }
  ]
})
