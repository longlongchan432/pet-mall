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
      <div slot="header">
        <span>秒杀活动</span>
        <el-button style="float:right;padding:3px 10px" size="mini" type="success" @click="openCreate">新建活动</el-button>
      </div>
      <el-table :data="activities" border size="small" empty-text="暂无活动">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="商品" min-width="180">
          <template slot-scope="s">
            {{ productName(s.row.productId) }} <span class="muted">#{{ s.row.productId }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="stock" label="活动库存" width="100" />
        <el-table-column label="秒杀价" width="100">
          <template slot-scope="s">
            <span v-if="s.row.seckillPrice" class="danger">¥{{ s.row.seckillPrice }}</span>
            <span v-else class="muted">原价</span>
          </template>
        </el-table-column>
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
        <el-table-column label="操作" width="240">
          <template slot-scope="s">
            <el-button v-if="s.row.status === 0 || s.row.status === 1" size="mini" type="primary" @click="openEdit(s.row)">编辑</el-button>
            <el-button v-if="s.row.status === 0" size="mini" @click="initActivity(s.row)">初始化</el-button>
            <el-button v-if="s.row.status === 0 || s.row.status === 1" size="mini" type="danger" @click="cancelActivity(s.row)">取消</el-button>
            <el-tag v-if="s.row.status === 2" size="mini">已结束</el-tag>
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

    <!-- 新建秒杀活动 -->
    <el-dialog title="新建秒杀活动" :visible.sync="createVisible" width="560px" @closed="resetCreateForm">
      <el-form :model="createForm" label-width="100px" size="small">
        <el-form-item label="秒杀商品" required>
          <el-select v-model="createForm.productId" filterable clearable placeholder="输入商品名搜索"
                     style="width:100%" :loading="loadingProducts">
            <el-option v-for="p in products" :key="p.id" :label="p.name + ' (¥' + p.price + ')'" :value="p.id" />
          </el-select>
          <div class="form-tip">活动库存不能超过该商品的实际库存，否则多出的名额会落库失败并进 DLQ</div>
        </el-form-item>
        <el-form-item label="活动库存" required>
          <el-input-number v-model="createForm.stock" :min="1" :max="createForm.productId ? (productStock(createForm.productId) || 9999) : 9999" style="width:100%" />
          <div class="form-tip" v-if="createForm.productId">该商品当前库存：{{ productStock(createForm.productId) }}</div>
        </el-form-item>
        <el-form-item label="秒杀价">
          <el-input-number v-model="createForm.seckillPrice" :min="0.01" :precision="2" :step="1" controls-position="right" style="width:100%" />
          <div class="form-tip">留空则按商品原价抢购；填写后订单按此价成交</div>
        </el-form-item>
        <el-form-item label="开始时间" required>
          <el-date-picker v-model="createForm.startTime" type="datetime" placeholder="选择开始时间"
                          value-format="yyyy-MM-ddTHH:mm:ss.SSSZZ" style="width:100%" />
        </el-form-item>
        <el-form-item label="结束时间" required>
          <el-date-picker v-model="createForm.endTime" type="datetime" placeholder="选择结束时间"
                          value-format="yyyy-MM-ddTHH:mm:ss.SSSZZ" style="width:100%" />
        </el-form-item>
      </el-form>
      <div slot="footer">
        <el-button size="small" @click="createVisible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="creating" @click="submitCreate">创建并初始化</el-button>
      </div>
    </el-dialog>

    <!-- 编辑秒杀活动 -->
    <el-dialog title="编辑秒杀活动" :visible.sync="editVisible" width="560px">
      <el-form :model="editForm" label-width="100px" size="small">
        <el-form-item label="秒杀商品">
          <el-input :value="productName(editForm.productId) + ' (#' + editForm.productId + ')'" disabled></el-input>
          <div class="form-tip">商品不可修改；需要换商品请取消后重建</div>
        </el-form-item>
        <el-form-item label="开始时间">
          <el-date-picker v-model="editForm.startTime" type="datetime" placeholder="选择开始时间"
                          value-format="yyyy-MM-ddTHH:mm:ss.SSSZZ" style="width:100%"
                          :disabled="editRunning" />
          <div class="form-tip" v-if="editRunning">进行中的活动不可修改开始时间</div>
        </el-form-item>
        <el-form-item label="结束时间">
          <el-date-picker v-model="editForm.endTime" type="datetime" placeholder="选择结束时间"
                          value-format="yyyy-MM-ddTHH:mm:ss.SSSZZ" style="width:100%" />
        </el-form-item>
        <el-form-item label="秒杀价">
          <el-input-number v-model="editForm.seckillPrice" :min="0.01" :precision="2" :step="1"
                           controls-position="right" style="width:100%" :disabled="editRunning" />
          <div class="form-tip" v-if="editRunning">进行中的活动不可改价（涉及已下单资金）</div>
        </el-form-item>
        <el-form-item label="活动库存">
          <el-input-number v-model="editForm.stock" :min="editRunning ? editOriginalStock : 1"
                           :max="productStock(editForm.productId) || 9999" style="width:100%" />
          <div class="form-tip" v-if="editRunning">进行中只能增加（当前 {{ editOriginalStock }}），不能减少</div>
        </el-form-item>
      </el-form>
      <div slot="footer">
        <el-button size="small" @click="editVisible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="saving" @click="submitEdit">保存</el-button>
      </div>
    </el-dialog>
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
      reconciles: [],
      products: [],
      loadingProducts: false,
      createVisible: false,
      creating: false,
      createForm: { productId: null, stock: 1, seckillPrice: null, startTime: '', endTime: '' },
      // §15 编辑/取消
      editVisible: false,
      saving: false,
      editRunning: false,
      editOriginalStock: 0,
      editForm: { id: null, productId: null, stock: 0, seckillPrice: null, startTime: '', endTime: '' }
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
  mounted () { this.loadAll(); this.loadProducts() },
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
    async loadProducts () {
      this.loadingProducts = true
      try {
        // 一次拉全量（商品约 167 个，下拉框 filterable 足够用）
        const r = await api.get('/product/public/list?page=1&size=1000')
        if (r.code === 200) this.products = (r.data && r.data.list) || []
      } catch (e) { this.$message.error('商品列表加载失败') } finally { this.loadingProducts = false }
    },
    productName (id) {
      const p = this.products.find(x => x.id === id)
      return p ? p.name : '未知商品'
    },
    productStock (id) {
      const p = this.products.find(x => x.id === id)
      return p ? p.stock : 0
    },
    openCreate () {
      // 默认从现在开始、2 小时后结束，减少填写
      const now = new Date()
      const end = new Date(now.getTime() + 2 * 60 * 60 * 1000)
      const pad = n => String(n).padStart(2, '0')
      const iso = d => d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) +
        'T' + pad(d.getHours()) + ':' + pad(d.getMinutes()) + ':' + pad(d.getSeconds()) + '.000' +
        (d.getTimezoneOffset() === 0 ? 'Z' : (d.getTimezoneOffset() < 0 ? '+' : '-') +
          pad(Math.floor(Math.abs(d.getTimezoneOffset()) / 60)) + ':' + pad(Math.abs(d.getTimezoneOffset()) % 60))
      this.createForm = { productId: null, stock: 1, seckillPrice: null, startTime: iso(now), endTime: iso(end) }
      this.createVisible = true
    },
    resetCreateForm () {
      this.createForm = { productId: null, stock: 1, startTime: '', endTime: '' }
    },
    async submitCreate () {
      const f = this.createForm
      if (!f.productId) { this.$message.warning('请选择商品'); return }
      if (!f.stock || f.stock < 1) { this.$message.warning('活动库存至少 1 件'); return }
      if (!f.startTime || !f.endTime) { this.$message.warning('请选择起止时间'); return }
      if (new Date(f.endTime) <= new Date(f.startTime)) { this.$message.warning('结束时间必须晚于开始时间'); return }
      const realStock = this.productStock(f.productId)
      if (realStock && f.stock > realStock) {
        this.$message.warning('活动库存 ' + f.stock + ' 超过商品实际库存 ' + realStock)
        return
      }
      this.creating = true
      try {
        const payload = {
          productId: f.productId, stock: f.stock, startTime: f.startTime, endTime: f.endTime
        }
        if (f.seckillPrice != null && f.seckillPrice > 0) payload.seckillPrice = f.seckillPrice
        const created = await api.post('/seckill/admin/create', payload)
        if (created.code === 200) {
          const aid = created.data && created.data.id
          // 创建后立刻初始化 Redis 名额，否则前端抢购会因库存 key 不存在而失败
          if (aid) await api.post('/seckill/admin/' + aid + '/init')
          this.$message.success('活动创建并初始化成功')
          this.createVisible = false
          await this.loadAll()
        } else {
          this.$message.error(created.message || '创建失败')
        }
      } catch (e) { this.$message.error('创建失败，请检查时间格式') } finally { this.creating = false }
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
    // ── §15 编辑 / 取消 ────────────────────────────────────────
    openEdit (row) {
      this.editRunning = row.status === 1
      this.editOriginalStock = row.stock
      // 后端 multiple 时间格式兼容：直接回填（element 的 value-format 就是 ISO 带偏移）
      this.editForm = {
        id: row.id, productId: row.productId, stock: row.stock,
        seckillPrice: row.seckillPrice,
        startTime: this.toPickerValue(row.startTime),
        endTime: this.toPickerValue(row.endTime)
      }
      this.editVisible = true
    },
    toPickerValue (v) {
      if (!v) return ''
      // 后端返回 "2026-12-07T10:00:00.000+00:00"，element 需要同样的格式
      const d = new Date(v)
      if (isNaN(d.getTime())) return ''
      const pad = n => String(n).padStart(2, '0')
      const off = -d.getTimezoneOffset()
      return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) +
        'T' + pad(d.getHours()) + ':' + pad(d.getMinutes()) + ':' + pad(d.getSeconds()) + '.000' +
        (off === 0 ? 'Z' : (off > 0 ? '+' : '-') + pad(Math.floor(off / 60)) + ':' + pad(off % 60))
    },
    async submitEdit () {
      const f = this.editForm
      if (!f.endTime) { this.$message.warning('请选择结束时间'); return }
      if (new Date(f.endTime) <= new Date(f.startTime)) { this.$message.warning('结束时间必须晚于开始时间'); return }
      if (f.stock < (this.editRunning ? this.editOriginalStock : 1)) {
        this.$message.warning(this.editRunning ? '进行中只能增加库存' : '活动库存至少 1 件'); return
      }
      this.saving = true
      try {
        const payload = { endTime: f.endTime, stock: f.stock }
        if (!this.editRunning) {
          payload.startTime = f.startTime
          if (f.seckillPrice != null) payload.seckillPrice = f.seckillPrice
        }
        const r = await api.put('/seckill/admin/' + f.id, payload)
        if (r.code === 200) {
          this.$message.success('活动已更新')
          this.editVisible = false
          await this.loadAll()
        } else this.$message.error(r.message || '保存失败')
      } catch (e) { this.$message.error(e.message || '保存失败') } finally { this.saving = false }
    },
    async cancelActivity (row) {
      try {
        await this.$confirm(
          '确定取消「' + this.productName(row.productId) + '」的秒杀活动吗？取消后不再接受新抢购，已有订单照常流转。',
          '取消活动', { type: 'warning', confirmButtonText: '确定取消', cancelButtonText: '再想想' }
        )
      } catch (e) { return }
      const r = await api.post('/seckill/admin/' + row.id + '/cancel')
      if (r.code === 200) {
        this.$message.success('活动已取消')
        await this.loadAll()
      } else this.$message.error(r.message || '取消失败')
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
.muted { color: #909399; font-size: 12px; }
.form-tip { font-size: 12px; color: #909399; line-height: 1.5; margin-top: 4px; }
</style>
