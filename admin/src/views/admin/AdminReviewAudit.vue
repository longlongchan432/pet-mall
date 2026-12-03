<template>
  <div class="admin-review-audit">
    <el-card shadow="never" class="page-card">
      <!-- 筛选栏 -->
      <div class="search-bar">
        <el-form :inline="true" :model="searchForm" class="search-form">
          <el-form-item label="商品ID">
            <el-input
              v-model.trim="searchForm.productId"
              type="number"
              min="1"
              placeholder="请输入商品ID"
              style="width: 160px"
              @keyup.enter.native="handleSearch"
            ></el-input>
          </el-form-item>
          <el-form-item label="评价状态">
            <el-select v-model="searchForm.status" placeholder="请选择状态">
              <el-option label="待审核" value="0"></el-option>
              <el-option label="审核通过" value="1"></el-option>
              <el-option label="审核拒绝" value="2"></el-option>
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="handleSearch">查询</el-button>
            <el-button @click="resetSearch">重置</el-button>
          </el-form-item>
        </el-form>
      </div>

      <!-- 评价列表 -->
      <el-table
        :data="reviewList"
        border
        stripe
        empty-text="暂无评价"
        style="width: 100%;margin-top:20px"
      >
        <el-table-column prop="id" label="评价ID" width="80"></el-table-column>
        <el-table-column label="商品" min-width="180">
          <template slot-scope="scope">
            <div class="product-cell">
              <span class="product-name">{{ scope.row.productName || '（商品已删除）' }}</span>
              <span class="product-id">#{{ scope.row.productId }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="orderId" label="订单ID" width="90"></el-table-column>
        <el-table-column prop="userName" label="评价用户" width="110"></el-table-column>
        <el-table-column prop="rating" label="评分" width="130">
          <template slot-scope="scope">
            <el-rate v-model="scope.row.rating" max="5" disabled show-score text-color="#ff9900"></el-rate>
          </template>
        </el-table-column>
        <el-table-column prop="content" label="评价内容" min-width="220"></el-table-column>
        <el-table-column prop="createTime" label="提交时间" width="150">
          <template slot-scope="scope">{{ formatTime(scope.row.createTime) }}</template>
        </el-table-column>
        <el-table-column prop="status" label="审核状态" width="100">
          <template slot-scope="scope">
            <!-- 兼容历史数据里可能残留的 'pending'（旧版 insert 没写 status） -->
            <el-tag v-if="scope.row.status === '0' || scope.row.status === 'pending'" type="warning">待审核</el-tag>
            <el-tag v-else-if="scope.row.status === '1'" type="success">已通过</el-tag>
            <el-tag v-else-if="scope.row.status === '2'" type="danger">已拒绝</el-tag>
            <el-tag v-else type="info">未知</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="230">
          <template slot-scope="scope">
            <template v-if="isPending(scope.row)">
              <el-button type="success" size="small" @click="passReview(scope.row.id)">通过</el-button>
              <el-button type="warning" size="small" @click="rejectReview(scope.row.id)">拒绝</el-button>
            </template>
            <el-button type="danger" size="small" plain @click="removeReview(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 分页 -->
      <el-pagination
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
          :current-page="pageNum"
          :page-sizes="[10, 20, 50]"
          :page-size="pageSize"
          layout="total, sizes, prev, pager, next, jumper"
          :total="totalCount"
          style="margin-top:20px;text-align:right">
      </el-pagination>
    </el-card>
  </div>
</template>

<script>
import api from '../../api/index.js'

export default {
  name: 'AdminReviewAudit',
  data() {
    return {
      searchForm: {
        productId: '',
        // 必须是字符串：模板里用 === '0' 判断，用数字 0 会让操作列整体不渲染
        status: '0'
      },
      reviewList: [],
      pageNum: 1,
      pageSize: 10,
      totalCount: 0
    }
  },
  mounted() {
    this.fetchReviewList()
  },
  methods: {
    formatTime(t) {
      if (!t) return ''
      const d = new Date(t)
      return `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
    },
    isPending(row) {
      return row.status === '0' || row.status === 'pending'
    },
    fetchReviewList() {
      api.get('/review/admin/list', {
        params: {
          status: this.searchForm.status,
          productId: this.searchForm.productId || undefined,
          pageNum: this.pageNum,
          pageSize: this.pageSize
        }
      }).then(res => {
        this.reviewList = res.data.list || []
        this.totalCount = res.data.total || 0
      }).catch(() => {
        this.reviewList = []
        this.totalCount = 0
      })
    },
    handleSearch() {
      // 商品ID 只接受正整数，避免后端 Long 转换直接 400
      const pid = this.searchForm.productId
      if (pid !== '' && pid !== null && pid !== undefined && !/^\d+$/.test(String(pid))) {
        this.$message.warning('商品ID 只能填数字')
        return
      }
      this.pageNum = 1
      this.fetchReviewList()
    },
    resetSearch() {
      // 这里也必须是字符串 '0'，否则重置后操作列会消失
      this.searchForm = { productId: '', status: '0' }
      this.pageNum = 1
      this.fetchReviewList()
    },
    handleSizeChange(val) {
      this.pageSize = val
      this.pageNum = 1  // 换每页条数必须回第一页，否则会停在不存在的页码上
      this.fetchReviewList()
    },
    handleCurrentChange(val) {
      this.pageNum = val
      this.fetchReviewList()
    },
    // 审核/删除后刷新：当前页被清空时回退一页，避免停在空白页
    reloadAfterChange() {
      if (this.reviewList.length === 1 && this.pageNum > 1) {
        this.pageNum -= 1
      }
      this.fetchReviewList()
    },
    passReview(id) {
      this.$confirm('确定审核通过该评价吗？通过后商品页可见。', '审核确认', {
        type: 'success'
      }).then(() => {
        api.put(`/review/admin/pass/${id}`).then(res => {
          this.$message.success(res.message)
          this.reloadAfterChange()
        }).catch(() => {
          this.$message.error('审核通过失败')
        })
      }).catch(() => {})
    },
    rejectReview(id) {
      // 拒绝 = 标记为已拒绝（保留记录），不再物理删除
      this.$confirm('拒绝后该评价不会在商品页展示，用户可在「我的评价」中看到「已拒绝」。', '拒绝评价', {
        type: 'warning'
      }).then(() => {
        api.put(`/review/admin/reject/${id}`).then(res => {
          this.$message.success(res.message)
          this.reloadAfterChange()
        }).catch(() => {
          this.$message.error('拒绝失败')
        })
      }).catch(() => {})
    },
    removeReview(row) {
      this.$confirm(
        `确定彻底删除这条评价吗？删除后不可恢复（商品：${row.productName || '#' + row.productId}）。`,
        '删除确认',
        { type: 'error' }
      ).then(() => {
        api.delete(`/review/admin/remove/${row.id}`).then(res => {
          this.$message.success(res.message)
          this.reloadAfterChange()
        }).catch(() => {
          this.$message.error('删除失败')
        })
      }).catch(() => {})
    }
  }
}
</script>

<style scoped>
.admin-review-audit {
  padding: 20px;
  background: #f5f5f5;
  min-height: calc(100vh - 60px);
}
.page-card {
  background: #fff;
  padding: 20px;
  border-radius: 8px;
}
.search-bar {
  margin-bottom: 10px;
}
.product-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.4;
}
.product-name {
  color: #303133;
  font-size: 13px;
}
.product-id {
  color: #a8abb2;
  font-size: 12px;
}
</style>
