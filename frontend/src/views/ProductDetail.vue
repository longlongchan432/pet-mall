<template>
  <div class="product-detail">
    <el-container>
      <el-main>
        <div class="container">
          <div v-if="product" class="detail-content">
            <el-row :gutter="40">
              <el-col :span="12">
                <div class="product-image">
                  <img :src="getImageUrl(product.image)" :alt="product.name" @error="handleImageError">
                </div>
              </el-col>
              <el-col :span="12">
                <div class="product-info">
                  <h1>{{ product.name }}</h1>
                  <div class="merchant-info" v-if="product.merchantName">
                    <i class="el-icon-shop"></i>
                    <span>店铺：{{ product.merchantName }}</span>
                  </div>
                  <p class="price">¥{{ product.price }}</p>
                  <p class="stock">库存：{{ product.stock }}</p>

                  <!-- 秒杀活动（当前商品有进行中的活动才显示） -->
                  <div v-if="seckill" class="seckill-box">
                    <div class="seckill-head">
                      <span class="seckill-tag">秒杀进行中</span>
                      <span class="seckill-countdown">距结束 {{ countdown }}</span>
                    </div>
                    <div class="seckill-stock">
                      秒杀价 <b class="seckill-price">¥{{ seckill.seckillPrice || product.price }}</b>
                      <span v-if="seckill.seckillPrice" class="original-price">原价 ¥{{ product.price }}</span>
                      · 名额 {{ seckill.stock }} 件
                    </div>
                    <el-button type="danger" size="large" class="seckill-btn"
                               :loading="seckilling" @click="seckillBuy">
                      {{ seckilling ? '抢购中...' : '立即秒杀' }}
                    </el-button>
                  </div>

                  <p class="description">{{ product.description }}</p>
                  <div class="quantity">
                    <span>数量：</span>
                    <el-input-number v-model="quantity" :min="1" :max="product.stock"></el-input-number>
                  </div>
                  <div class="actions">
                    <el-button type="primary" size="large" @click="addToCart">加入购物车</el-button>
                    <el-button type="danger" size="large" @click="buyNow">立即购买</el-button>
                  </div>
                </div>
              </el-col>
            </el-row>
            <!-- 用户评价 -->
            <div class="reviews-section" v-if="product">
              <h3>用户评价（{{ summary.total }}）</h3>

              <!-- 评分汇总：平均分 + 星级分布（只统计审核通过的） -->
              <div v-if="summary.total > 0" class="review-summary">
                <div class="summary-score">
                  <div class="score-num">{{ summary.avgRating }}</div>
                  <div class="score-label">分 · {{ summary.total }} 条评价</div>
                </div>
                <div class="summary-bars">
                  <div v-for="star in [5, 4, 3, 2, 1]" :key="star" class="bar-row">
                    <span class="bar-label">{{ star }} 星</span>
                    <span class="bar-track">
                      <span class="bar-fill" :style="{ width: barWidth(star) }"></span>
                    </span>
                    <span class="bar-count">{{ summary.distribution[star] || 0 }}</span>
                  </div>
                </div>
              </div>

              <div v-if="reviews.length === 0" class="no-reviews">暂无评价，快来抢沙发~</div>
              <div v-else class="reviews-list">
                <div v-for="r in reviews" :key="r.id" class="review-card">
                  <div class="review-head">
                    <el-rate v-model="r.rating" disabled show-score text-color="#ff9900"></el-rate>
                    <span class="user-name">{{ r.userName || '用户' }}</span>
                    <span class="review-time">{{ formatTime(r.createTime) }}</span>
                  </div>
                  <p class="review-content">{{ r.content || '该用户未填写评价内容' }}</p>
                </div>
              </div>
              <div v-if="reviewTotal > reviewSize" class="review-pagination">
                <el-pagination
                  background
                  layout="prev, pager, next"
                  :current-page="reviewPage"
                  :page-size="reviewSize"
                  :total="reviewTotal"
                  @current-change="handleReviewPage"
                />
              </div>
            </div>
          </div>
        </div>
      </el-main>
    </el-container>
  </div>
</template>

<script>
import api from '../api'

export default {
  name: 'ProductDetail',
  data() {
    return {
      product: null,
      quantity: 1,
      reviews: [],
      reviewPage: 1,
      reviewSize: 5,
      reviewTotal: 0,
      summary: { total: 0, avgRating: 0, distribution: {} },
      seckill: null,          // 当前商品的秒杀活动
      seckilling: false,
      countdown: '',
      countdownTimer: null,
      pollTimer: null
    }
  },
  mounted() {
    this.loadProduct()
  },
  beforeDestroy() {
    if (this.countdownTimer) clearInterval(this.countdownTimer)
    if (this.pollTimer) clearInterval(this.pollTimer)
  },
  watch: {
    // 从「商品 A」点 AI 卡片跳到「商品 B」是同一路由、只换 params，
    // 组件被复用不会重新 mount，必须监听 id 自己重拉数据（否则页面停在上一款）
    '$route.params.id'(id, oldId) {
      if (!id || id === oldId) return
      this.quantity = 1
      this.reviews = []
      this.reviewPage = 1
      this.reviewTotal = 0
      this.summary = { total: 0, avgRating: 0, distribution: {} }
      this.seckill = null
      if (this.countdownTimer) { clearInterval(this.countdownTimer); this.countdownTimer = null }
      this.loadProduct()
      window.scrollTo(0, 0)
    }
  },
  methods: {
    formatTime(t) {
      if (!t) return ''
      const d = new Date(t)
      return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0') + ' ' + String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0')
    },
    getImageUrl(imagePath) {
      if (!imagePath) {
        return '/images/default.jpg'
      }
      if (imagePath.startsWith('http://') || imagePath.startsWith('https://')) {
        return imagePath
      }
      return imagePath // 相对路径：由 dev 代理 /upload 转发到文件服务器 nginx
    },
    handleImageError(e) {
      e.target.src = '/images/default.jpg'
    },
    async loadProduct() {
      try {
        const res = await api.get(`/product/public/${this.$route.params.id}`)
        if (res.code === 200) {
          this.product = res.data
          this.loadReviews()
          this.loadSummary()
          this.loadSeckill()
        }
      } catch (e) {
        this.$message.error('加载商品失败')
      }
    },
    async loadReviews() {
      if (!this.product || !this.product.id) return
      try {
        const res = await api.get(`/review/product/${this.product.id}/page`, {
          params: { page: this.reviewPage, size: this.reviewSize }
        })
        if (res.code === 200 && res.data) {
          this.reviews = res.data.list || []
          this.reviewTotal = res.data.total || 0
        }
      } catch (e) {
        this.reviews = []
        this.reviewTotal = 0
      }
    },
    handleReviewPage(page) {
      this.reviewPage = page
      this.loadReviews()
    },
    async loadSummary() {
      if (!this.product || !this.product.id) return
      try {
        const res = await api.get(`/review/summary/${this.product.id}`)
        if (res.code === 200 && res.data) {
          this.summary = {
            total: res.data.total || 0,
            avgRating: res.data.avgRating || 0,
            distribution: res.data.distribution || {}
          }
        }
      } catch (e) {
        this.summary = { total: 0, avgRating: 0, distribution: {} }
      }
    },
    barWidth(star) {
      const total = this.summary.total || 0
      if (!total) return '0%'
      const cnt = this.summary.distribution[star] || 0
      return Math.round((cnt / total) * 100) + '%'
    },
    // ── 秒杀 ────────────────────────────────────────────────
    async loadSeckill() {
      try {
        const res = await api.get('/seckill/activities')
        if (res.code !== 200) return
        const act = (res.data || []).find(a => a.productId === this.product.id)
        if (!act) return
        this.seckill = act
        this.updateCountdown()
        this.countdownTimer = setInterval(() => this.updateCountdown(), 1000)
      } catch (e) { /* 没活动也正常，不打扰用户 */ }
    },
    updateCountdown() {
      if (!this.seckill || !this.seckill.endTime) return
      const ms = new Date(this.seckill.endTime).getTime() - Date.now()
      if (ms <= 0) {
        this.countdown = '已结束'
        this.seckill = null
        if (this.countdownTimer) clearInterval(this.countdownTimer)
        return
      }
      const s = Math.floor(ms / 1000)
      const h = String(Math.floor(s / 3600)).padStart(2, '0')
      const m = String(Math.floor((s % 3600) / 60)).padStart(2, '0')
      const sec = String(s % 60).padStart(2, '0')
      this.countdown = h + ':' + m + ':' + sec
    },
    async seckillBuy() {
      if (!this.$store.state.user.token) {
        this.$message.warning('请先登录')
        this.$router.push('/login')
        return
      }
      if (!this.seckill) return
      this.seckilling = true
      try {
        const res = await api.post(`/seckill/${this.seckill.id}/buy`)
        const data = res.data || {}
        if (data.status === 'QUEUED') {
          this.$message.info('抢购请求已提交，正在排队处理...')
          this.pollSeckillResult(data.messageId)
        } else if (data.status === 'FAILED') {
          this.$message.error(data.reason || '抢购失败')
          this.seckilling = false
        }
      } catch (e) {
        this.$message.error('抢购失败，请重试')
        this.seckilling = false
      }
    },
    pollSeckillResult(messageId) {
      let times = 0
      this.pollTimer = setInterval(async () => {
        times++
        try {
          const res = await api.get(`/seckill/result/${messageId}`)
          const data = res.data || {}
          if (data.status === 'SUCCESS') {
            clearInterval(this.pollTimer)
            this.seckilling = false
            this.$message.success('秒杀成功！请前往订单页支付')
            this.$router.push('/order-list')
          } else if (data.status === 'FAILED') {
            clearInterval(this.pollTimer)
            this.seckilling = false
            this.$message.error(data.reason || '秒杀失败')
          }
        } catch (e) { /* 轮询失败继续等 */ }
        if (times >= 60) {
          clearInterval(this.pollTimer)
          this.seckilling = false
          this.$message.warning('处理超时，请到订单页查看')
        }
      }, 1000)
    },
    async addToCart() {
      if (!this.$store.state.user.token) {
        this.$message.warning('请先登录')
        this.$router.push('/login')
        return
      }
      try {
        const res = await api.post('/cart/add', {
          productId: this.product.id,
          quantity: this.quantity
        })
        if (res.code === 200) {
          this.$message.success('已加入购物车')
        }
      } catch (e) {
        this.$message.error('加入购物车失败')
      }
    },
    buyNow() {
      if (!this.$store.state.user.token) {
        this.$message.warning('请先登录')
        this.$router.push('/login')
        return
      }
      this.$router.push({
        name: 'Order',
        query: {
          productId: this.product.id,
          quantity: this.quantity
        }
      })
    }
  }
}
</script>

<style scoped>
.product-detail {
  min-height: calc(100vh - 60px);
  background: #f5f5f5;
  padding: 20px 0;
}

.detail-content {
  background: #fff;
  padding: 40px;
  border-radius: 12px;
  box-shadow: 0 2px 12px rgba(0,0,0,.08);
}

.product-image {
  background: #f5f7fa;
  border-radius: 12px;
  overflow: hidden;
  padding: 20px;
}

.product-image img {
  width: 100%;
  border-radius: 8px;
  box-shadow: 0 4px 12px rgba(0,0,0,.1);
}

.product-info h1 {
  font-size: 24px;
  margin-bottom: 15px;
}

.merchant-info {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 15px;
  padding: 10px 15px;
  background: #f5f7fa;
  border-radius: 8px;
  color: #606266;
  font-size: 14px;
}

.merchant-info i {
  color: #409EFF;
  font-size: 16px;
}

.price {
  font-size: 32px;
  color: #f56c6c;
  font-weight: bold;
  margin-bottom: 10px;
}

.stock {
  color: #666;
  margin-bottom: 20px;
}

/* 秒杀活动卡片 */
.seckill-box {
  background: linear-gradient(135deg, #fff1f0, #fff8f6);
  border: 1px solid #ffccc7;
  border-radius: 10px;
  padding: 16px 18px;
  margin-bottom: 20px;
}
.seckill-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.seckill-tag {
  background: #f5222d;
  color: #fff;
  font-size: 12px;
  font-weight: bold;
  padding: 3px 10px;
  border-radius: 4px;
}
.seckill-countdown {
  color: #f5222d;
  font-size: 15px;
  font-weight: bold;
  font-variant-numeric: tabular-nums;
}
.seckill-stock {
  color: #8c5050;
  font-size: 13px;
  margin-bottom: 12px;
}
.seckill-price { color: #f5222d; font-size: 18px; }
.original-price { margin-left: 8px; color: #999; text-decoration: line-through; }
.seckill-btn {
  width: 100%;
  border-radius: 22px;
  font-size: 16px;
  font-weight: bold;
}

.description {
  color: #5a5a5a;
  font-size: 14px;
  line-height: 1.9;
  margin-bottom: 24px;
  /* 描述是带 \n 的多行文案（定位 + 卖点 + 规格 + 提示），必须保留换行 */
  white-space: pre-wrap;
  word-break: break-word;
  background: #fafafa;
  border: 1px solid #f0f0f0;
  border-radius: 8px;
  padding: 12px 14px;
}

.quantity {
  margin-bottom: 30px;
}

.actions {
  display: flex;
  gap: 20px;
  margin-top: 30px;
}

.actions .el-button {
  padding: 15px 40px;
  font-size: 16px;
  border-radius: 25px;
}

.reviews-section {
  margin-top: 40px;
  padding-top: 30px;
  border-top: 1px solid #ebeef5;
}

.reviews-section h3 {
  font-size: 18px;
  margin-bottom: 20px;
  color: #303133;
}

.no-reviews {
  color: #909399;
  padding: 30px 0;
  text-align: center;
}

/* 评分汇总 */
.review-summary {
  display: flex;
  align-items: center;
  gap: 32px;
  padding: 16px 20px;
  margin-bottom: 20px;
  background: #fafafa;
  border: 1px solid #f0f0f0;
  border-radius: 10px;
}

.summary-score {
  flex: none;
  text-align: center;
  padding-right: 28px;
  border-right: 1px solid #ebeef5;
}

.score-num {
  font-size: 34px;
  font-weight: 700;
  line-height: 1.1;
  color: #ff9900;
}

.score-label {
  margin-top: 4px;
  font-size: 12px;
  color: #909399;
}

.summary-bars {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.bar-row {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: #909399;
}

.bar-label {
  flex: none;
  width: 34px;
}

.bar-track {
  flex: 1;
  height: 8px;
  background: #ebeef5;
  border-radius: 4px;
  overflow: hidden;
}

.bar-fill {
  display: block;
  height: 100%;
  background: #ff9900;
  border-radius: 4px;
  transition: width 0.3s;
}

.bar-count {
  flex: none;
  width: 28px;
  text-align: right;
}

.reviews-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.review-card {
  padding: 16px;
  background: #f5f7fa;
  border-radius: 8px;
}

.review-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.review-head .user-name {
  color: #606266;
  font-size: 14px;
}

.review-head .review-time {
  margin-left: auto;
  font-size: 12px;
  color: #909399;
}

.review-content {
  color: #606266;
  line-height: 1.6;
  margin: 0;
  font-size: 14px;
}
.review-pagination {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}
</style>

