<template>
  <div class="search">
    <el-container>
      <el-main>
        <div class="container">
          <h2>搜索结果：{{ keyword }}</h2>

          <!-- 排序 + 价格区间 -->
          <div class="filter-bar">
            <div class="sort-group">
              <span :class="{ active: sort === 'new' }" @click="changeSort('new')">综合</span>
              <span :class="{ active: sort === 'sales_desc' }" @click="changeSort('sales_desc')">销量优先</span>
              <span :class="{ active: sort === 'price_asc' }" @click="changeSort('price_asc')">价格从低到高</span>
              <span :class="{ active: sort === 'price_desc' }" @click="changeSort('price_desc')">价格从高到低</span>
            </div>
            <div class="price-group">
              <el-input-number v-model="minPrice" :min="0" :controls="false" placeholder="最低价" size="small"></el-input-number>
              <span class="dash">—</span>
              <el-input-number v-model="maxPrice" :min="0" :controls="false" placeholder="最高价" size="small"></el-input-number>
              <el-button size="small" type="primary" plain @click="applyPrice">筛选</el-button>
              <el-button size="small" @click="resetPrice">重置</el-button>
            </div>
            <span class="result-count">共 {{ total }} 件</span>
          </div>

          <div v-if="!loading && products.length === 0" class="empty">
            <el-empty description="没有找到匹配的商品，换个关键词试试"></el-empty>
          </div>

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

          <el-pagination
            v-if="total > pageSize"
            @current-change="handlePageChange"
            :current-page="page"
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
  name: 'Search',
  data() {
    return {
      keyword: '',
      products: [],
      total: 0,
      page: 1,
      pageSize: 12,
      sort: 'new',
      minPrice: undefined,
      maxPrice: undefined,
      loading: false
    }
  },
  mounted() {
    this.keyword = this.$route.query.keyword || ''
    if (this.keyword) {
      this.search()
    }
  },
  watch: {
    '$route'(to) {
      this.keyword = to.query.keyword || ''
      this.page = 1
      if (this.keyword) {
        this.search()
      }
    }
  },
  methods: {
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
    async search() {
      this.loading = true
      try {
        const params = {
          keyword: this.keyword,
          page: this.page,
          size: this.pageSize,
          sort: this.sort
        }
        if (this.minPrice !== undefined && this.minPrice !== null) params.minPrice = this.minPrice
        if (this.maxPrice !== undefined && this.maxPrice !== null) params.maxPrice = this.maxPrice
        const res = await api.get('/product/public/search', { params })
        if (res.code === 200) {
          this.products = (res.data && res.data.list) || []
          this.total = (res.data && res.data.total) || 0
        }
      } catch (e) {
        this.$message.error('搜索失败')
      } finally {
        this.loading = false
      }
    },
    changeSort(sort) {
      this.sort = sort
      this.page = 1
      this.search()
    },
    applyPrice() {
      this.page = 1
      this.search()
    },
    resetPrice() {
      this.minPrice = undefined
      this.maxPrice = undefined
      this.page = 1
      this.search()
    },
    handlePageChange(page) {
      this.page = page
      this.search()
    },
    goToDetail(id) {
      this.$router.push({ name: 'ProductDetail', params: { id } })
    }
  }
}
</script>

<style scoped>
.search {
  min-height: calc(100vh - 60px);
  background: #f5f5f5;
  padding: 20px 0;
}

.filter-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
  margin: 16px 0;
  padding: 10px 16px;
  background: #fff;
  border-radius: 8px;
  font-size: 14px;
  color: #666;
}

.sort-group { display: flex; gap: 16px; }
.sort-group span { cursor: pointer; }
.sort-group span:hover { color: #ff6a3d; }
.sort-group span.active { color: #ff6a3d; font-weight: 600; }

.price-group { display: flex; align-items: center; gap: 8px; }
.price-group .dash { color: #c0c4cc; }
.result-count { margin-left: auto; color: #999; font-size: 13px; }

.empty {
  margin: 40px 0;
  background: #fff;
  border-radius: 8px;
}

.product-list {
  margin: 20px 0;
}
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
  border-radius: 8px;
  overflow: hidden;
  margin-bottom: 20px;
  cursor: pointer;
  transition: all 0.3s;
}

.product-card:hover {
  box-shadow: 0 4px 12px rgba(0,0,0,.15);
  transform: translateY(-2px);
}

.product-image {
  width: 100%;
  height: 200px;
  overflow: hidden;
}

.product-image img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.product-info {
  padding: 15px;
}

.product-name {
  font-size: 16px;
  margin-bottom: 10px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.product-price {
  color: #f56c6c;
  font-size: 20px;
  font-weight: bold;
}

.product-meta {
  color: #999;
  font-size: 12px;
  margin-top: 4px;
  display: flex;
  gap: 12px;
}
.product-shop {
  color: #aaa;
  font-size: 12px;
  margin-top: 2px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pagination {
  text-align: center;
  margin: 20px 0 40px;
}
</style>
