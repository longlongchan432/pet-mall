<template>
  <div class="ann-page">
    <div class="page-head">
      <h3>公告管理</h3>
      <el-button type="primary" icon="el-icon-plus" @click="openCreate">发布公告</el-button>
    </div>

    <el-table :data="list" v-loading="loading" border stripe>
      <el-table-column prop="id" label="ID" width="70"></el-table-column>
      <el-table-column prop="title" label="标题" min-width="180"></el-table-column>
      <el-table-column prop="content" label="内容" min-width="260" show-overflow-tooltip></el-table-column>
      <el-table-column label="可见范围" width="110">
        <template slot-scope="{ row }">{{ roleText(row.targetRole) }}</template>
      </el-table-column>
      <el-table-column label="发布时间" width="160">
        <template slot-scope="{ row }">{{ fmtTime(row.publishTime) }}</template>
      </el-table-column>
      <el-table-column label="过期时间" width="160">
        <template slot-scope="{ row }">{{ row.expireTime ? fmtTime(row.expireTime) : '长期' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template slot-scope="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'info'" size="mini">
            {{ row.status === 1 ? '已发布' : '已下线' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150">
        <template slot-scope="{ row }">
          <el-button type="text" @click="toggleStatus(row)">{{ row.status === 1 ? '下线' : '发布' }}</el-button>
          <el-button type="text" style="color:#f56c6c" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog title="发布公告" :visible.sync="dialogVisible" width="560px" :close-on-click-modal="false">
      <el-form :model="form" :rules="rules" ref="annForm" label-width="90px">
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" maxlength="100" show-word-limit placeholder="例如：春节物流延迟通知"></el-input>
        </el-form-item>
        <el-form-item label="内容" prop="content">
          <el-input type="textarea" :rows="5" v-model="form.content" maxlength="1000" show-word-limit
                    placeholder="公告正文，用户在通知页顶部看到"></el-input>
        </el-form-item>
        <el-form-item label="可见范围">
          <el-select v-model="form.targetRole" placeholder="所有人">
            <el-option :value="null" label="所有人"></el-option>
            <el-option :value="0" label="仅买家"></el-option>
            <el-option :value="1" label="仅商家"></el-option>
            <el-option :value="2" label="仅管理员"></el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="过期时间">
          <el-date-picker v-model="form.expireTime" type="datetime" placeholder="不填表示长期有效"
                          value-format="yyyy-MM-dd HH:mm:ss" style="width: 100%"></el-date-picker>
        </el-form-item>
      </el-form>
      <div slot="footer">
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">发布</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script>
/**
 * 系统公告管理（docs/trade/in-site-notification-v1.md §9）：
 * 公告走独立表，发布即生效，用户下次打开通知页就能看到；下线/删除只影响可见性。
 */
import api from '../../api'

export default {
  name: 'AnnouncementManage',
  data() {
    return {
      list: [],
      loading: false,
      dialogVisible: false,
      saving: false,
      form: { title: '', content: '', targetRole: null, expireTime: null },
      rules: {
        title: [{ required: true, message: '请填写公告标题', trigger: 'blur' }],
        content: [{ required: true, message: '请填写公告内容', trigger: 'blur' }]
      }
    }
  },
  created() {
    this.load()
  },
  methods: {
    async load() {
      this.loading = true
      try {
        const res = await api.get('/announcement/admin/list')
        this.list = res.data || []
      } catch (e) {
        // 拦截器已提示
      } finally {
        this.loading = false
      }
    },
    openCreate() {
      this.form = { title: '', content: '', targetRole: null, expireTime: null }
      this.dialogVisible = true
      this.$nextTick(() => this.$refs.annForm && this.$refs.annForm.clearValidate())
    },
    submit() {
      this.$refs.annForm.validate(async (valid) => {
        if (!valid) return
        this.saving = true
        try {
          const payload = { ...this.form }
          // 后端默认 Jackson 只认 ISO 时间，这里把选择器的 "yyyy-MM-dd HH:mm:ss" 转成 ISO
          if (payload.expireTime) {
            payload.expireTime = new Date(payload.expireTime.replace(/-/g, '/')).toISOString()
          }
          await api.post('/announcement', payload)
          this.$message.success('公告已发布')
          this.dialogVisible = false
          this.load()
        } catch (e) {
          // 拦截器已提示
        } finally {
          this.saving = false
        }
      })
    },
    async toggleStatus(row) {
      const next = row.status === 1 ? 0 : 1
      try {
        await api.put(`/announcement/${row.id}/status`, null, { params: { status: next } })
        this.$message.success(next === 1 ? '已发布' : '已下线')
        this.load()
      } catch (e) {
        // ignore
      }
    },
    remove(row) {
      this.$confirm(`确定删除公告「${row.title}」吗？`, '提示', { type: 'warning' })
        .then(async () => {
          await api.delete(`/announcement/${row.id}`)
          this.$message.success('已删除')
          this.load()
        })
        .catch(() => {})
    },
    roleText(role) {
      if (role === null || role === undefined) return '所有人'
      return { 0: '仅买家', 1: '仅商家', 2: '仅管理员' }[role] || role
    },
    fmtTime(t) {
      if (!t) return ''
      const d = new Date(t)
      const p = n => (n < 10 ? '0' + n : '' + n)
      return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
    }
  }
}
</script>

<style scoped>
.ann-page { padding: 20px; }
.page-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; }
.page-head h3 { margin: 0; color: #333; }
</style>
