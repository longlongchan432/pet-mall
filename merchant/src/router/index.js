import Vue from 'vue'
import VueRouter from 'vue-router'
import store from '../store'

Vue.use(VueRouter)

// 商家中心：只保留 role=1 的页面，管理员功能在 admin 工程
const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('../views/Login.vue')
  },
  {
    path: '/',
    component: () => import('../views/Layout.vue'),
    redirect: '/merchant/dashboard',
    meta: { requiresAuth: true },
    children: [
      {
        path: 'merchant/dashboard',
        name: 'MerchantDashboard',
        component: () => import('../views/merchant/MerchantDashboard.vue')
      },
      {
        path: 'merchant/products',
        name: 'MerchantProducts',
        component: () => import('../views/merchant/ProductList.vue')
      },
      {
        path: 'merchant/product/add',
        name: 'MerchantProductAdd',
        component: () => import('../views/merchant/ProductForm.vue')
      },
      {
        path: 'merchant/product/edit/:id',
        name: 'MerchantProductEdit',
        component: () => import('../views/merchant/ProductForm.vue')
      },
      {
        path: 'merchant/orders',
        name: 'MerchantOrders',
        component: () => import('../views/merchant/OrderList.vue')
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
  // 商家中心只对 role=1 开放，管理员请走 admin 端
  if (store.state.user.info?.role !== 1) {
    store.dispatch('logout')
    next({ name: 'Login' })
    return
  }
  next()
})

export default router
