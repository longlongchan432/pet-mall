import Vue from 'vue'
import VueRouter from 'vue-router'
import store from '../store'

Vue.use(VueRouter)

// 后台管理：只保留 role=2 的管理员页面；商家功能已拆到独立的 merchant 工程（:8084）
const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('../views/Login.vue')
  },
  {
    path: '/',
    component: () => import('../views/Layout.vue'),
    redirect: '/dashboard',
    meta: { requiresAuth: true },
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('../views/Dashboard.vue')
      },
      {
        path: 'admin/users',
        name: 'AdminUsers',
        component: () => import('../views/admin/UserList.vue')
      },
      {
        path: 'admin/merchants',
        name: 'AdminMerchants',
        component: () => import('../views/admin/MerchantList.vue')
      },
      {
        path: 'admin/products',
        name: 'AdminProducts',
        component: () => import('../views/admin/ProductList.vue')
      },
      {
        path: 'admin/orders',
        name: 'AdminOrders',
        component: () => import('../views/admin/OrderList.vue')
      },
      {
        path: 'admin/categories',
        name: 'AdminCategories',
        component: () => import('../views/admin/CategoryList.vue')
      },
      {
        path: 'admin/recharge-audit',
        name: 'AdminRechargeAudit',
        component: () => import('../views/admin/RechargeAudit.vue')
      },
      {
        path: 'admin/review-audit',
        name: 'AdminReviewAudit',
        component: () => import('../views/admin/AdminReviewAudit.vue')
      },
      {
        path: 'admin/ai-usage',
        name: 'AdminAiUsage',
        component: () => import('../views/admin/AiUsage.vue')
      },
      {
        path: 'admin/seckill-ops',
        name: 'AdminSeckillOps',
        component: () => import('../views/admin/SeckillOps.vue')
      },
      {
        path: 'admin/announcements',
        name: 'AdminAnnouncements',
        component: () => import('../views/admin/AnnouncementManage.vue')
      },
      {
        path: 'notifications',
        name: 'Notifications',
        component: () => import('../views/Notifications.vue')
      }
    ]
  }
]

const router = new VueRouter({
  mode: 'history',
  base: process.env.BASE_URL,
  routes
})

router.beforeEach((to, from, next) => {
  if (!to.matched.some(record => record.meta && record.meta.requiresAuth)) {
    next()
    return
  }
  if (!store.state.user.token) {
    next({ name: 'Login' })
    return
  }
  // 后台端只对 role=2 开放，商家请走 merchant 独立端
  if (store.state.user.info?.role !== 2) {
    store.dispatch('logout')
    next({ name: 'Login' })
    return
  }
  next()
})

export default router
