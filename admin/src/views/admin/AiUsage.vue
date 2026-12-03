<template>
  <div class="ai-usage">
    <el-card shadow="never" class="page-card">
      <div slot="header" class="card-header">
        <span>AI 导购用量统计</span>
        <el-button size="small" @click="load">刷新</el-button>
      </div>

      <div class="limit-tip">
        每人每日上限 <b>{{ dailyLimit }}</b> 轮对话（登录用户与未登录访客分开计算，次日 0 点重置）。
        token 为估算值，仅作趋势参考。
      </div>

      <el-table :data="rows" border stripe empty-text="暂无用量记录" v-loading="loading">
        <el-table-column prop="day" label="日期" width="120"></el-table-column>
        <el-table-column prop="who" label="用户 / IP" min-width="180">
          <template slot-scope="scope">
            {{ scope.row.who.startsWith('u') ? '用户 ' + scope.row.who.slice(1) : '访客 ' + scope.row.who.slice(3) }}
          </template>
        </el-table-column>
        <el-table-column prop="chats" label="对话轮数" width="120" sortable></el-table-column>
        <el-table-column prop="estTokens" label="估算 token" width="140" sortable></el-table-column>
        <el-table-column label="占当日上限" min-width="200">
          <template slot-scope="scope">
            <el-progress
              :percentage="percentage(scope.row.chats)"
              :color="percentage(scope.row.chats) >= 100 ? '#f56c6c' : '#409eff'"
            ></el-progress>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script>
export default {
  name: 'AiUsage',
  data() {
    return { rows: [], dailyLimit: 50, loading: false }
  },
  mounted() {
    this.load()
  },
  methods: {
    percentage(chats) {
      if (!this.dailyLimit) return 0
      return Math.min(100, Math.round((chats / this.dailyLimit) * 100))
    },
    async load() {
      this.loading = true
      try {
        // 必须用原生 fetch：项目 api 实例 baseURL='/api'，会把 '/ai/...' 拼成 '/api/ai/...' 被后端 404
        const resp = await fetch('/ai/api/usage?days=7', {
          headers: { Authorization: 'Bearer ' + (this.$store.state.user.token || '') }
        })
        const res = await resp.json()
        if (res.code === 200 && res.data) {
          this.rows = res.data.rows || []
          this.dailyLimit = res.data.dailyLimit || 50
        } else {
          this.$message.error(res.message || '加载失败')
        }
      } catch (e) {
        this.$message.error(e.message || '加载 AI 用量失败')
      } finally {
        this.loading = false
      }
    }
  }
}
</script>

<style scoped>
.ai-usage { padding: 20px; background: #f5f5f5; min-height: calc(100vh - 60px); }
.page-card { background: #fff; padding: 20px; border-radius: 8px; }
.card-header { display: flex; justify-content: space-between; align-items: center; font-weight: 600; }
.limit-tip { margin-bottom: 16px; padding: 10px 14px; background: #f4f4f5; border-radius: 6px; font-size: 13px; color: #606266; }
</style>
