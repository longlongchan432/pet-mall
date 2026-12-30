<template>
  <div class="index">
    <el-container>
      <el-main>
        <div class="container">
          <!-- 轮播图：秒杀活动置顶 + 静态图兜底 -->
          <div class="banner-section">
            <el-carousel :interval="4000" height="400px" indicator-position="outside">
              <el-carousel-item v-for="(item, index) in banners" :key="item.key || index">
                <div class="banner-item" :class="{ 'seckill-banner': item.seckill, 'clickable': item.productId }"
                     :style="{ backgroundImage: `url(${item.image})` }"
                     @click="onBannerClick(item)">
                  <div class="seckill-tag" v-if="item.seckill">限时秒杀</div>
                  <div class="banner-content">
                    <h2>{{ item.title }}</h2>
                    <p>{{ item.description }}</p>
                    <p v-if="item.seckill" class="seckill-meta">
                      ¥{{ item.seckillPrice || item.price }} · 限量 {{ item.stock }} 件 · 距结束 {{ item.countdown || '计算中' }}
                    </p>
                  </div>
                </div>
              </el-carousel-item>
            </el-carousel>
          </div>

          <!-- 秒杀楼层：京东式限时抢购区块 -->
          <div v-if="seckillBanners.length" class="seckill-section">
            <div class="section-title">
              <i class="el-icon-time"></i>
              <span>限时秒杀</span>
              <span class="seckill-section-tip">每日好货 低价抢购</span>
            </div>
            <div class="seckill-grid">
              <div v-for="a in seckillBanners" :key="a.activityId" class="seckill-card" @click="goToDetail(a.productId)">
                <div class="seckill-card-img">
                  <img :src="a.image" :alt="a.title" loading="lazy">
                  <span class="seckill-off" v-if="a.price && a.seckillPrice && a.seckillPrice < a.price">
                    {{ Math.round(a.seckillPrice / a.price * 10) }}折
                  </span>
                </div>
                <div class="seckill-card-name">{{ a.title }}</div>
                <div class="seckill-card-price">
                  <span class="seckill-now">¥{{ a.seckillPrice || a.price }}</span>
                  <span class="seckill-old" v-if="a.seckillPrice && a.price">¥{{ a.price }}</span>
                </div>
                <div class="seckill-card-foot">
                  <span class="seckill-countdown">{{ a.countdown || '计算中' }}</span>
                  <span class="seckill-progress">仅剩{{ a.stock }}件</span>
                </div>
              </div>
            </div>
          </div>

          <!-- 商品推荐 -->
          <div class="recommend-section">
            <div class="section-title">
              <i class="el-icon-star-on"></i>
              <span>热门推荐</span>
            </div>
            <div class="recommend-products">
              <el-carousel :interval="5000" type="card" height="300px" indicator-position="outside">
                <el-carousel-item v-for="product in recommendProducts" :key="product.id">
                  <div class="product-card recommend-card" @click="goToDetail(product.id)">
                    <div class="product-image">
                      <img :src="getImageUrl(product.image)" :alt="product.name" loading="lazy" @error="handleImageError">
                      <div class="hot-badge" v-if="product.sales > 100">
                        <i class="el-icon-star-on"></i>
                        热销
                      </div>
                    </div>
                    <div class="product-info">
                      <h3 class="product-name">{{ product.name }}</h3>
                      <p class="product-price">¥{{ product.price }}</p>
                      <p class="product-sales">已售{{ product.sales || 0 }}</p>
                    </div>
                  </div>
                </el-carousel-item>
              </el-carousel>
            </div>
          </div>

          <!-- 分类导航 -->
          <div class="category-nav" id="category-section">
            <div class="category-title">
              <i class="el-icon-menu"></i>
              <span>商品分类</span>
            </div>
            <div class="category-items">
              <div 
                class="category-item" 
                :class="{ active: activeCategory === '0' }"
                @click="loadProducts(null)"
              >
                全部
              </div>
              <div
                v-for="category in categories"
                :key="category.id"
                class="category-item"
                :class="{ active: activeCategory === String(category.id) }"
                @click="loadProducts(category.id)"
              >
                {{ category.name }}
              </div>
            </div>
          </div>

          <!-- 排序条 -->
          <div class="sort-bar">
            <span :class="{ active: sort === 'new' }" @click="changeSort('new')">综合</span>
            <span :class="{ active: sort === 'sales_desc' }" @click="changeSort('sales_desc')">销量优先</span>
            <span :class="{ active: sort === 'price_asc' }" @click="changeSort('price_asc')">价格从低到高</span>
            <span :class="{ active: sort === 'price_desc' }" @click="changeSort('price_desc')">价格从高到低</span>
            <span class="sort-total">共 {{ total }} 件</span>
          </div>

          <!-- 商品列表：CSS Grid 保证每行严格对齐，不受卡片高度影响 -->
          <div class="product-list">
            <div class="product-grid">
              <div v-for="product in products" :key="product.id" class="product-grid-item">
                <div class="product-card" @click="goToDetail(product.id)">
                  <div class="product-image">
                    <img :src="getImageUrl(product.image)" :alt="product.name" loading="lazy" @error="handleImageError">
                  </div>
                  <div class="product-info">
                    <h3 class="product-name">{{ product.name }}</h3>
                    <p class="product-price">¥{{ product.price }}</p>
                    <p class="product-meta">
                      <span>{{ product.reviewCount || 0 }}条评价</span>
                      <span>已售{{ product.sales || 0 }}</span>
                    </p>
                    <p class="product-shop">{{ product.merchantName || '宠旅驿站' }}</p>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <!-- 分页 -->
          <el-pagination
            v-if="total > 0"
            @current-change="handlePageChange"
            :current-page="currentPage"
            :page-size="pageSize"
            :total="total"
            layout="prev, pager, next"
            class="pagination"
          ></el-pagination>
        </div>
      </el-main>
    </el-container>
  </div>
</template>

<script>
import api from '../api'

export default {
  name: 'Index',
  data() {
    return {
      categories: [],
      products: [],
      recommendProducts: [],
      activeCategory: '0',
      sort: 'new',
      currentPage: 1,
      pageSize: 12,
      total: 0,
      // 静态兜底图：无秒杀活动时首页与以前完全一致
      staticBanners: [
        {
          key: 'static-1',
          image: require('../images/微信图片_20260118144754.jpg'),
          title: '宠旅驿站',
          description: '为您的爱宠提供最优质的服务'
        },
        {
          key: 'static-2',
          image: require('../images/微信图片_20260118144822.jpg'),
          title: '精选商品',
          description: '品质保证，值得信赖'
        },
        {
          key: 'static-3',
          image: require('../images/微信图片_20260118144827.jpg'),
          title: '贴心服务',
          description: '专业团队，用心呵护'
        }
      ],
      seckillBanners: [],       // 进行中的秒杀活动（最多 6 个）
      seckillProductIds: [],    // 供热门推荐去重
      MAX_SECKILL_BANNERS: 6,
      countdownTimer: null
    }
  },
  computed: {
    // 秒杀 ≥3 件时轮播位全给秒杀商品；不足 3 件才保留静态图兜底。
    // 后端已按结束时间升序排好，前端直接按返回顺序渲染。
    banners() {
      return this.seckillBanners.length >= 3
        ? this.seckillBanners
        : this.seckillBanners.concat(this.staticBanners)
    }
  },
  mounted() {
    this.loadCategories()
    this.loadProducts()
    this.loadRecommendProducts()
    this.loadSeckillBanners()
    this.countdownTimer = setInterval(() => this.refreshCountdowns(), 1000)
  },
  beforeDestroy() {
    if (this.countdownTimer) clearInterval(this.countdownTimer)
  },
  methods: {
    // 图片统一存 OSS，字段本身就是完整 URL（2026-12-29 起）；空值给默认图
    getImageUrl(imagePath) {
      return imagePath || '/images/default.jpg'
    },
    handleImageError(e) {
      e.target.src = '/images/default.jpg'
    },
    async loadCategories() {
      try {
        const res = await api.get('/category/public/list')
        if (res.code === 200) {
          this.categories = res.data
        }
      } catch (e) {
        console.error(e)
      }
    },
    // 服务端分页：切换分类回到第 1 页，翻页只换页码
    async loadProducts(categoryId, page) {
      try {
        if (categoryId !== undefined) {
          this.activeCategory = categoryId ? String(categoryId) : '0'
          this.currentPage = 1
        }
        if (page) this.currentPage = page
        const params = {
          status: 1,
          page: this.currentPage,
          size: this.pageSize,
          sort: this.sort
        }
        if (this.activeCategory !== '0') {
          params.categoryId = this.activeCategory
        }
        const res = await api.get('/product/public/list', { params })
        if (res.code === 200) {
          this.products = (res.data && res.data.list) || []
          this.total = (res.data && res.data.total) || 0
        }
      } catch (e) {
        console.error(e)
      }
    },
    changeSort(sort) {
      this.sort = sort
      this.currentPage = 1
      this.loadProducts()
    },
    handlePageChange(page) {
      this.loadProducts(undefined, page)
    },
    goToDetail(id) {
      this.$router.push({ name: 'ProductDetail', params: { id } })
    },
    async loadRecommendProducts() {
      try {
        // 取销量前 20 再随机挑 5 个轮播，比全量拉回来 shuffle 省流量
        const res = await api.get('/product/public/list', {
          params: { status: 1, size: 20, sort: 'sales_desc' }
        })
        if (res.code === 200) {
          // 过滤掉秒杀商品：避免用户在相邻两块看到同一个商品
          const list = ((res.data && res.data.list) || [])
            .filter(p => !this.seckillProductIds.includes(p.id))
          const shuffled = list.sort(() => 0.5 - Math.random())
          this.recommendProducts = shuffled.slice(0, 5)
        }
      } catch (e) {
        console.error(e)
      }
    },
    // ── 秒杀轮播 ─────────────────────────────────────────────
    async loadSeckillBanners() {
      try {
        const res = await api.get('/seckill/activities')
        if (res.code !== 200) return
        const acts = (res.data || []).slice(0, this.MAX_SECKILL_BANNERS)
        this.seckillProductIds = acts.map(a => a.productId)
        this.seckillBanners = acts.map(a => ({
          key: 'seckill-' + a.id,
          seckill: true,
          productId: a.productId,
          activityId: a.id,
          stock: a.stock,
          price: a.productPrice,
          seckillPrice: a.seckillPrice,
          image: this.getImageUrl(a.productImage),
          title: a.productName || '限时秒杀',
          description: '限量 ' + a.stock + ' 件',
          endTime: a.endTime,
          countdown: this.formatCountdown(a.endTime)
        }))
        // 秒杀商品确定后再刷一次热门推荐（避免 mounted 并行时去重还没数据）
        if (acts.length) this.loadRecommendProducts()
      } catch (e) {
        // 接口挂了静默降级为静态图，不影响首页其它区块
        console.warn('秒杀活动加载失败，首页只显示静态轮播图', e)
      }
    },
    formatCountdown(endTime) {
      if (!endTime) return ''
      const ms = new Date(endTime).getTime() - Date.now()
      if (ms <= 0) return '已结束'
      const s = Math.floor(ms / 1000)
      const pad = n => String(n).padStart(2, '0')
      return pad(Math.floor(s / 3600)) + ':' + pad(Math.floor((s % 3600) / 60)) + ':' + pad(s % 60)
    },
    refreshCountdowns() {
      this.seckillBanners.forEach(b => { b.countdown = this.formatCountdown(b.endTime) })
    },
    onBannerClick(item) {
      // 秒杀项跳详情页抢购；静态图保持原样（无跳转）
      if (item.productId) this.goToDetail(item.productId)
    }
  }
}
</script>

<style scoped>
.index {
  min-height: calc(100vh - 60px);
  background: #f3f7f5;
}

/* 轮播图样式 */
.banner-section {
  margin: 20px 0;
  border-radius: 12px;
  overflow: hidden;
  box-shadow: 0 4px 12px rgba(0,0,0,.1);
}

.banner-item {
  width: 100%;
  height: 100%;
  background-size: cover;
  background-position: center;
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
}

.banner-item::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(0, 0, 0, 0.3);
}

.banner-content {
  position: relative;
  z-index: 1;
  text-align: center;
  color: #fff;
  padding: 40px;
}

.banner-content h2 {
  font-size: 48px;
  font-weight: bold;
  margin-bottom: 20px;
  text-shadow: 2px 2px 4px rgba(0,0,0,.5);
}

.banner-content p {
  font-size: 24px;
  text-shadow: 1px 1px 2px rgba(0,0,0,.5);
}

/* 秒杀轮播项 */
.banner-item.clickable { cursor: pointer; }
.seckill-banner::before { background: rgba(0, 0, 0, 0.42); }
.seckill-tag {
  position: absolute;
  top: 20px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 2;
  background: linear-gradient(135deg, #f5222d 0%, #ff7875 100%);
  color: #fff;
  font-size: 15px;
  font-weight: bold;
  padding: 6px 20px;
  border-radius: 20px;
  box-shadow: 0 2px 10px rgba(245, 34, 45, .5);
  letter-spacing: 2px;
}
.seckill-banner .banner-content h2 { color: #fff; }
.seckill-meta {
  margin-top: 14px;
  font-size: 17px !important;
  color: #ffd666;
  font-weight: 600;
}

/* 秒杀楼层 */
.seckill-section {
  margin: 30px 0;
  background: #fff;
  padding: 24px;
  border-radius: 14px;
  border: 1px solid #e6f0eb;
  box-shadow: 0 6px 18px rgba(16, 120, 87, .08);
}
.seckill-section .section-title { margin-bottom: 20px; }
.seckill-section-tip {
  font-size: 13px; color: #f56c6c; font-weight: normal; margin-left: 12px;
}
.seckill-grid { display: flex; gap: 14px; overflow-x: auto; padding-bottom: 6px; }
.seckill-card {
  flex: 0 0 180px; cursor: pointer; border: 1px solid #e6f0eb;
  border-radius: 12px; overflow: hidden; transition: box-shadow .2s;
}
.seckill-card:hover { box-shadow: 0 4px 14px rgba(0,0,0,.12); }
.seckill-card-img { position: relative; height: 150px; background: #f8f8f8; }
.seckill-card-img img { width: 100%; height: 100%; object-fit: cover; }
.seckill-off {
  position: absolute; top: 6px; left: 6px; background: #f5222d; color: #fff;
  font-size: 11px; padding: 2px 6px; border-radius: 4px;
}
.seckill-card-name {
  font-size: 13px; padding: 8px 10px 0; height: 38px; overflow: hidden;
  text-overflow: ellipsis; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical;
}
.seckill-card-price { padding: 6px 10px; }
.seckill-now { color: #f56c6c; font-size: 17px; font-weight: bold; }
.seckill-old { color: #bbb; font-size: 12px; text-decoration: line-through; margin-left: 6px; }
.seckill-card-foot {
  display: flex; justify-content: space-between; padding: 0 10px 10px;
  font-size: 11px; color: #909399;
}
.seckill-countdown { color: #f56c6c; font-weight: 600; }

/* 商品推荐样式 */
.recommend-section {
  margin: 40px 0;
  background: #fff;
  padding: 30px;
  border-radius: 14px;
  border: 1px solid #e6f0eb;
  box-shadow: 0 6px 18px rgba(16, 120, 87, .08);
}

.section-title {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 24px;
  font-weight: bold;
  color: #333;
  margin-bottom: 30px;
  padding-bottom: 15px;
  border-bottom: 3px solid #10b981;
}

.section-title i {
  color: #f56c6c;
  font-size: 28px;
}

.recommend-products {
  margin-top: 20px;
}

.recommend-card {
  position: relative;
  height: 100%;
  display: flex;
  flex-direction: column;
}

.el-carousel__item {
  display: flex;
  align-items: center;
  justify-content: center;
}

.el-carousel__item.is-active {
  z-index: 1;
}

.recommend-products .el-carousel {
  margin-top: 20px;
}

.hot-badge {
  position: absolute;
  top: 10px;
  right: 10px;
  background: linear-gradient(135deg, #f56c6c 0%, #ff8c8c 100%);
  color: #fff;
  padding: 5px 12px;
  border-radius: 20px;
  font-size: 12px;
  display: flex;
  align-items: center;
  gap: 4px;
  z-index: 10;
  box-shadow: 0 2px 8px rgba(245, 108, 108, 0.4);
}

.hot-badge i {
  font-size: 14px;
}

.category-nav {
  background: #fff;
  margin: 20px 0;
  padding: 20px;
  border-radius: 14px;
  border: 1px solid #e6f0eb;
  box-shadow: 0 6px 18px rgba(16, 120, 87, .08);
}

.category-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  font-weight: bold;
  color: #333;
  margin-bottom: 15px;
  padding-bottom: 15px;
  border-bottom: 2px solid #f0f0f0;
}

.category-title i {
  color: #0f9d6e;
  font-size: 18px;
}

.category-items {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.category-item {
  padding: 8px 20px;
  background: #f5f7fa;
  border-radius: 20px;
  cursor: pointer;
  transition: all 0.3s;
  font-size: 14px;
  color: #606266;
  border: 1px solid transparent;
}

.category-item:hover {
  background: #e8fbf1;
  color: #0f9d6e;
  border-color: #b7ecd4;
}

.category-item.active {
  background: linear-gradient(135deg, #34d399 0%, #0f9d6e 100%);
  color: #fff;
  border-color: transparent;
  box-shadow: 0 4px 12px rgba(16, 185, 129, 0.32);
}

.product-list {
  margin: 20px 0;
}
/* CSS Grid：每行固定 4 列，卡片高度不同也不会错位空缺 */
.product-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 20px;
  align-items: stretch;
}
@media (max-width: 1200px) { .product-grid { grid-template-columns: repeat(3, 1fr); } }
@media (max-width: 900px)  { .product-grid { grid-template-columns: repeat(2, 1fr); } }
@media (max-width: 600px)  { .product-grid { grid-template-columns: 1fr; } }
.product-grid-item { min-width: 0; }
.product-grid-item .product-card { height: 100%; margin-bottom: 0; }

.product-card {
  background: #fff;
  border-radius: 14px;
  overflow: hidden;
  margin-bottom: 20px;
  cursor: pointer;
  transition: all 0.3s;
  box-shadow: 0 6px 18px rgba(16, 120, 87, .08);
  border: 1px solid #e6f0eb;
}

.product-card:hover {
  box-shadow: 0 12px 28px rgba(16, 120, 87, .18);
  transform: translateY(-4px);
  border-color: #10b981;
}

.product-image {
  width: 100%;
  height: 220px;
  overflow: hidden;
  background: #f5f7fa;
  position: relative;
}

.product-image img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.3s;
}

.product-card:hover .product-image img {
  transform: scale(1.05);
}

.product-info {
  padding: 18px;
}

.product-name {
  font-size: 15px;
  margin-bottom: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: #333;
  font-weight: 500;
  line-height: 1.4;
}

.product-price {
  color: #f56c6c;
  font-size: 22px;
  font-weight: bold;
  margin-bottom: 8px;
}

.product-meta {
  color: #909399;
  font-size: 12px;
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 4px;
}
.product-shop {
  color: #a8abb2;
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pagination {
  text-align: center;
  margin: 40px 0;
}

.sort-bar {
  display: flex;
  align-items: center;
  gap: 18px;
  margin: 16px 0 0;
  padding: 10px 16px;
  background: #fff;
  border-radius: 8px;
  font-size: 14px;
  color: #666;
}

.sort-bar span {
  cursor: pointer;
}

.sort-bar span:hover {
  color: #ff6a3d;
}

.sort-bar span.active {
  color: #ff6a3d;
  font-weight: 600;
}

.sort-bar .sort-total {
  margin-left: auto;
  color: #999;
  font-size: 13px;
  cursor: default;
}

.sort-bar .sort-total:hover {
  color: #999;
}
</style>

