<template>
  <div class="seckill-ops">
    <el-card>
      <div slot="header">
        <span>秒杀运营监控</span>
        <el-button style="float:right;padding:3px 10px" size="mini" @click="loadAll">刷新</el-button>
      </div>

      <!-- 监控卡片 -->
      <el-row :gutter="16" v-loading="loadingMonitor">
        <el-col :span="6" v-for="m in monitorCards" :key="m.label">
          <el-card shadow="never" class="metric-card">
            <div class="metric-label">{{ m.label }}</div>
            <div class="metric-value" :class="m.danger ? 'danger' : ''">{{ m.value }}</div>
          </el-card>
        </el-col>
      </el-row>

      <el-row style="margin-top:12px">
        <el-button size="small" type="primary" @click="runReconcile">立即对账</el-button>
        <span class="hint">对账：Redis 剩余名额 应 = 活动库存 - 已下单数；差异会记入下表</span>
      </el-row>
    </el-card>

    <el-card style="margin-top:16px">
      <div slot="header"><span>秒杀活动</span></div>
      <el-table :data="activities" border size="small" empty-text="暂无活动">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="productId" label="商品ID" width="90" />
        <el-table-column prop="stock" label="活动库存" width="100" />
        <el-table-column label="状态" width="100">
          <template slot-scope="s">
            <el-tag :type="s.row.status === 1 ? 'success' : 'info'" size="mini">
              {{ s.row.status === 1 ? '进行中' : s.row.status === 2 ? '已结束' : '未开始' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="时间" min-width="220">
          <template slot-scope="s">
            {{ fmtTime(s.row.startTime) }} ~ {{ fmtTime(s.row.endTime) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template slot-scope="s">
            <el-button size="mini" type="primary" @click="initActivity(s.row)">初始化库存</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card style="margin-top:16px">
      <div slot="header">
        <span>DLQ 死信（消费最终失败）</span>
        <el-select v-model="dlqStatus" size="mini" style="float:right;width:110px" @change="loadDlq">
          <el-option label="待处理" :value="0" />
          <el-option label="已处理" :value="1" />
          <el-option label="全部" :value="null" />
        </el-select>
      </div>
      <el-table :data="dlqs" border size="small" empty-text="暂无死信">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="activityId" label="活动" width="80" />
        <el-table-column prop="userId" label="用户" width="80" />
        <el-table-column prop="messageId" label="消息ID" min-width="180" />
        <el-table-column prop="reason" label="失败原因" min-width="180" />
        <el-table-column prop="retryCount" label="重试" width="70" />
        <el-table-column label="操作" width="90">
          <template slot-scope="s">
            <el-button v-if="s.row.status === 0" size="mini" @click="handleDlq(s.row.id)">标记处理</el-button>
            <el-tag v-else size="mini">已处理</el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card style="margin-top:16px">
      <div slot="header"><span>对账差异</span></div>
      <el-table :data="reconciles" border size="small" empty-text="无差异">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="activityId" label="活动" width="80" />
        <el-table-column prop="redisStock" label="Redis名额" width="100" />
        <el-table-column prop="dbOrders" label="已下单" width="80" />
        <el-table-column prop="expectedStock" label="应为" width="80" />
        <el-table-column prop="diff" label="差异" width="80">
          <template slot-scope="s"><span :class="s.row.diff !== 0 ? 'danger' : ''">{{ s.row.diff }}</span></template>
        </el-table-column>
        <el-table-column label="时间" min-width="160">
          <template slot-scope="s">{{ fmtTime(s.row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90">
          <template slot-scope="s">
            <el-button v-if="s.row.status === 0" size="mini" @click="handleReconcile(s.row.id)">忽略</el-button>
            <el-tag v-else size="mini">已处理</el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script>
import api from '../../api/index.js'

export default {
  name: 'SeckillOps',
  data () {
    return {
      loadingMonitor: false,
      monitor: {},
      activities: [],
      dlqs: [],
      dlqStatus: 0,
      reconciles: []
    }
  },
  computed: {
    monitorCards () {
      const m = this.monitor
      return [
        { label: '队列消息数', value: m.streamLength == null ? '-' : m.streamLength },
        { label: '待ACK消息', value: m.pendingCount == null ? '-' : m.pendingCount, danger: m.pendingCount > 100 },
        { label: '待处理死信', value: m.pendingDlq == null ? '-' : m.pendingDlq, danger: m.pendingDlq > 0 },
        { label: '对账差异', value: m.pendingReconcile == null ? '-' : m.pendingReconcile, danger: m.pendingReconcile > 0 }
      ]
    }
  },
  mounted () { this.loadAll() },
  methods: {
    async loadAll () {
      await this.loadMonitor()
      await this.loadActivities()
      await this.loadDlq()
      await this.loadReconcile()
    },
    async loadMonitor () {
      this.loadingMonitor = true
      try {
        const r = await api.get('/seckill/admin/monitor')
        if (r.code === 200) this.monitor = r.data || {}
      } catch (e) { this.$message.error('监控加载失败') } finally { this.loadingMonitor = false }
    },
    async loadActivities () {
      const r = await api.get('/seckill/activities')
      if (r.code === 200) this.activities = r.data || []
    },
    async loadDlq () {
      const q = this.dlqStatus === null ? '' : '?status=' + this.dlqStatus
      const r = await api.get('/seckill/admin/dlq' + q)
      if (r.code === 200) this.dlqs = r.data || []
    },
    async loadReconcile () {
      const r = await api.get('/seckill/admin/reconcile/list?status=0')
      if (r.code === 200) this.reconciles = r.data || []
    },
    async runReconcile () {
      try {
        const r = await api.post('/seckill/admin/reconcile')
        if (r.code === 200) {
          this.$message.success('对账完成，发现 ' + r.data + ' 处差异')
          await this.loadAll()
        }
      } catch (e) { this.$message.error('对账失败') }
    },
    async initActivity (row) {
      try {
        const r = await api.post('/seckill/admin/' + row.id + '/init')
        this.$message.success(r.message || '初始化完成')
        await this.loadMonitor()
      } catch (e) { this.$message.error('初始化失败') }
    },
    async handleDlq (id) {
      const r = await api.put('/seckill/admin/dlq/' + id + '?status=1')
      if (r.code === 200) { this.$message.success('已标记'); await this.loadAll() }
    },
    async handleReconcile (id) {
      const r = await api.put('/seckill/admin/reconcile/list/' + id + '?status=2')
      if (r.code === 200) { this.$message.success('已忽略'); await this.loadAll() }
    },
    fmtTime (t) { return t ? String(t).replace('T', ' ').substring(0, 16) : '-' }
  }
}
</script>

<style scoped>
.seckill-ops { padding: 16px; }
.metric-card { text-align: center; }
.metric-label { font-size: 12px; color: #909399; }
.metric-value { font-size: 24px; font-weight: bold; margin-top: 6px; }
.danger { color: #f56c6c; }
.hint { margin-left: 12px; font-size: 12px; color: #909399; }
</style>
