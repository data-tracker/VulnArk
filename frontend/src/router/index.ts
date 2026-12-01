import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/LoginView.vue'),
    meta: { requiresAuth: false }
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('@/views/RegisterView.vue'),
    meta: { requiresAuth: false }
  },
  {
    path: '/',
    component: () => import('@/views/LayoutView.vue'),
    meta: { requiresAuth: true },
    children: [
      {
        path: '',
        redirect: '/dashboard'
      },
      {
        path: '/dashboard',
        name: 'Dashboard',
        component: () => import('@/views/DashboardView.vue'),
        meta: { title: '仪表板' }
      },
      {
        path: '/assets',
        name: 'Assets',
        component: () => import('@/views/AssetView.vue'),
        meta: { title: '资产管理' }
      },
      {
        path: '/vulnerabilities',
        name: 'Vulnerabilities',
        component: () => import('@/views/VulnerabilityView.vue'),
        meta: { title: '漏洞管理' }
      },
      {
        path: '/users',
        name: 'Users',
        component: () => import('@/views/UserView.vue'),
        meta: { title: '用户管理', requiresAdmin: true }
      },
      {
        path: '/settings',
        name: 'Settings',
        component: () => import('@/views/SettingsView.vue'),
        meta: { title: '系统设置' }
      },
      {
        path: '/help',
        name: 'Help',
        component: () => import('@/views/HelpView.vue'),
        meta: { title: '帮助中心' }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'NotFound',
    component: () => import('@/views/NotFoundView.vue')
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 路由守卫
router.beforeEach(async (to, from, next) => {
  const authStore = useAuthStore()
  
  if (to.meta.requiresAuth !== false && !authStore.isAuthenticated) {
    // 记录原目标：登录后回跳（分享链接直达场景）
    if (to.fullPath && to.fullPath !== '/dashboard') {
      sessionStorage.setItem('login_redirect', to.fullPath)
    }
    next('/login')
  } else if ((to.path === '/login' || to.path === '/register') && authStore.isAuthenticated) {
    next('/dashboard')
  } else if (to.meta.requiresAdmin) {
    if (!authStore.user && authStore.token) {
      await authStore.checkAuth()
    }
    if (authStore.user?.role !== 'ADMIN') {
      next('/dashboard')
    } else {
      next()
    }
  } else {
    next()
  }
})

export default router 