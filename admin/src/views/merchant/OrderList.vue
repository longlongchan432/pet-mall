<template>
  <div class="order-list">
    <div class="container">
      <h2>订单管理</h2>
      <el-tabs v-model="activeTab" @tab-click="handleTabClick">
        <el-tab-pane label="全部" name="all"></el-tab-pane>
        <el-tab-pane label="待发货" name="1"></el-tab-pane>
        <el-tab-pane label="待收货" name="2"></el-tab-pane>
        <el-tab-pane label="已完成" name="3"></el-tab-pane>
      </el-tabs>
      <el-table :data="orders" style="width: 100%">
        <el-table-column prop="orderNo" label="订单号"></el-table-column>
        <el-table-column prop="userName" label="用户"></el-table-column>
        <el-table-column prop="totalAmount" label="金额">
          <template slot-scope="scope">¥{{ scope.row.totalAmount }}</template>
        </el-table-column>
        <el-table-column prop="status" label="状态">
          <template slot-scope="scope">{{ getStatusText(scope.row.status) }}</template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间"></el-table-column>
        <el-table-column label="操作" width="200">
          <template slot-scope="scope">
            <el-button
              v-if="scope.row.status === 1"
              size="mini"
              type="primary"
              @click="showShipDialog(scope.row)"
            >
              发货
            </el-button>
            <el-button
              v-if="scope.row.status === 5"
              size="mini"
              type="success"
              @click="processRefund(scope.row, true)"
            >
              同意退款
            </el-button>
            <el-button
              v-if="scope.row.status === 5"
              size="mini"
              type="danger"
              @click="processRefund(scope.row, false)"
            >
              拒绝退款
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-wrapper">
        <el-pagination
          background
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
          :current-page="pageNum"
          :page-sizes="[10, 20, 50]"
          :page-size="pageSize"
          layout="total, sizes, prev, pager, next, jumper"
          :total="totalCount"
        />
      </div>

      <el-dialog title="发货" :visible.sync="shipDialogVisible">
        <el-form :model="shipForm" label-width="100px">
          <el-form-item label="物流公司">
            <el-select v-model="shipForm.logisticsCompany" placeholder="请选择物流公司" style="width:100%" @change="suggestNo">
              <el-option v-for="c in companies" :key="c.code" :label="c.name" :value="c.code"/>
            </el-select>
          </el-form-item>
          <el-form-item label="物流单号">
            <el-input v-model="shipForm.logisticsNo" :placeholder="trackingNoHint">
              <el-button slot="append" icon="el-icon-refresh" :loading="suggesting" @click="suggestNo">换一个</el-button>
            </el-input>
            <div class="track-tip">系统已自动生成可用单号，也可改成真实快递单号</div>
          </el-form-item>
          <el-form-item v-if="!validTrackingNo" label-width="100px">
            <span class="track-tip">{{ trackingNoHint }}（当前填的 {{ shipForm.logisticsNo || '为空' }} 不符合）</span>
          </el-form-item>
        </el-form>
        <div slot="footer">
          <el-button @click="shipDialogVisible = false">取消</el-button>
          <el-button type="primary" @click="shipOrder">确定</el-button>
        </div>
      </el-dialog>
    </div>
  </div>
</template>

<script>
import api from '../../api'

export default {
  name: 'OrderList',
  data() {
    return {
      pageNum: 1,
      pageSize: 10,
      totalCount: 0,
      orders: [],
      activeTab: 'all',
      shipDialogVisible: false,
      shipForm: {
        orderId: null,
        logisticsNo: '',
        logisticsCompany: 'SF'
      },
      companies: [],
      suggesting: false
    }
  },
  computed: {
    validTrackingNo() {
      const no = this.shipForm.logisticsNo || ''
      const rules = {
        SF: /^\d{12,15}$|SF\d{10,15}$/, ZTO: /^\d{12,15}$/, YTO: /^\d{12,15}$/,
        YD: /^\d{12,15}$/, JD: /^\d{12,15}$/, EMS: /^[A-Z]{2}\d{9}CN$/, POST: /^\d{13}$/
      }
      return !no || rules[this.shipForm.logisticsCompany]?.test(no) !== false
    },
    trackingNoHint() {
      const hints = {
        SF: '顺丰：12位数字，如 123456789012',
        ZTO: '中通：12~15位数字，如 123456789012',
        YTO: '圆通：12~15位数字，如 123456789012',
        YD: '韵达：12~15位数字，如 123456789012',
        JD: '京东：12~15位数字，如 123456789012',
        EMS: 'EMS：2字母+9数字+CN，如 AB123456789CN',
        POST: '邮政：13位数字，如 1234567890123'
      }
      return hints[this.shipForm.logisticsCompany] || '请输入物流单号'
    }
  },
  mounted() {
    this.loadOrders()
    this.loadCompanies()
  },
  methods: {
    handleSizeChange(size) { this.pageSize = size; this.pageNum = 1; this.loadOrders() },
    handleCurrentChange(page) { this.pageNum = page; this.loadOrders() },
    async loadOrders() {
      try {
        const res = await api.get('/order/merchant/list', { params: { page: this.pageNum, size: this.pageSize, status: this.activeTab !== 'all' ? parseInt(this.activeTab) : undefined } })
        if (res.code === 200) {
          this.orders = res.data.list || []
          this.totalCount = res.data.total || 0
        }
      } catch (e) {
        this.$message.error('加载订单失败')
      }
    },
    handleTabClick(tab) {
      this.activeTab = tab.name
      this.pageNum = 1   // 切 tab 后从第一页开始
      this.loadOrders()
    },
    getStatusText(status) {
      const statusMap = {
        0: '待支付',
        1: '待发货',
        2: '待收货',
        3: '已完成',
        4: '已取消',
        5: '退款中',
        6: '已退款'
      }
      return statusMap[status] || '未知'
    },
    showShipDialog(order) {
      this.shipForm.orderId = order.id
      this.shipForm.logisticsNo = ''
      this.shipDialogVisible = true
      this.suggestNo()   // 打开弹窗即生成可用单号
    },
    async suggestNo() {
      if (!this.shipForm.logisticsCompany) return
      this.suggesting = true
      try {
        const res = await api.get('/order/logistics/suggest-no', { params: { company: this.shipForm.logisticsCompany } })
        if (res.code === 200) this.shipForm.logisticsNo = res.data
      } catch (e) { /* 生成失败仍可手填 */ }
      finally { this.suggesting = false }
    },
    async loadCompanies() {
      try {
        const res = await api.get('/order/logistics/companies')
        if (res.code === 200) this.companies = res.data || []
      } catch (e) { /* 下拉为空时仍可手填 */ }
    },
    async shipOrder() {
      if (!this.shipForm.logisticsNo || !this.validTrackingNo) {
        this.$message.warning('请填写正确格式的物流单号')
        return
      }
      try {
        const res = await api.post('/order/merchant/ship', this.shipForm)
        if (res.code === 200) {
          this.$message.success('发货成功')
          this.shipDialogVisible = false
          this.loadOrders()
        }
      } catch (e) {
        // api 拦截器已弹出后端的具体错误（如"订单属于其它商家"），这里不再重复弹通用提示
      }
    },
    async processRefund(order, agree) {
      const actionText = agree ? '同意' : '拒绝'
      try {
        await this.$confirm(`确定要${actionText}该退款申请吗？`, '提示', {
          confirmButtonText: '确定',
          cancelButtonText: '取消',
          type: agree ? 'success' : 'warning'
        })
        const res = await api.post('/order/merchant/refund-process', { orderId: order.id, agree })
        if (res.code === 200) {
          this.$message.success(res.data || `${actionText}退款成功`)
          this.loadOrders()
        }
      } catch (e) {
        if (e !== 'cancel') {
          this.$message.error('退款处理失败')
        }
      }
    }
  }
}
</script>

<style scoped>
.order-list {
  padding: 20px;
}
.track-tip { color: #E6A23C; font-size: 12px; }
</style>



