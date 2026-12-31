<template>
  <div class="notification-page">
    <div class="notify-head">
      <div class="title">消息通知</div>
      <div class="actions">
        <el-checkbox v-model="onlyUnread" @change="reload">只看未读</el-checkbox>
        <el-button type="text" :disabled="!unread" @click="readAll">全部已读</el-button>
      </div>
    </div>

    <!-- 系统公告：独立表，不给每个用户复制记录；未读的高亮，点「知道了」标记已读 -->
    <div v-if="announcements.length" class="ann-list">
      <div v-for="a in announcements" :key="a.id" :class="['ann-item', { unread: !a.readAt }]">
        <div class="ann-head">
          <span class="ann-title"><i class="el-icon-bell"></i> {{ a.title }}</span>
          <span class="ann-time">{{ fmtTime(a.publishTime) }}</span>
        </div>
        <div class="ann-content">{{ a.content }}</div>
        <div class="ann-foot" v-if="!a.readAt">
          <el-button type="text" size="mini" @click="readAnnouncement(a)">知道了</el-button>
        </div>
      </div>
    </div>

    <div v-if="loading" class="notify-empty">加载中…</div>
    <div v-else-if="!list.length" class="notify-empty">
      <i class="el-icon-bell"></i>
      <p>{{ onlyUnread ? '没有未读消息' : '还没有消息' }}</p>
    </div>

    <div v-else class="notify-list">
      <div v-for="n in list" :key="n.id"
           :class="['notify-item', { unread: n.isRead === 0 }]"
           @click="open(n)">
        <div class="dot" v-if="n.isRead === 0"></div>
        <div class="body">
          <div class="row">
            <span class="n-title">{{ n.title }}</span>
            <span class="n-time">{{ fmtTime(n.createTime) }}</span>
          </div>
          <div class="n-content">{{ n.content }}</div>
        </div>
      </div>
      <div class="notify-more">
        <el-button v-if="hasMore" type="text" :loading="loadingMore" @click="loadMore">加载更多</el-button>
        <span v-else>没有更多了</span>
      </div>
    </div>
  </div>
</template>

<script>
/**
 * 通知列表（docs/trade/in-site-notification-v1.md §10）。
 * 点击某条：先置已读，再按 bizType/bizId 跳到对应业务页。
 */
export default {
  name: 'Notifications',
  data() {
    return {
      list: [],
      announcements: [],
      unread: 0,
      page: 1,
      size: 20,
      hasMore: false,
      onlyUnread: false,
      loading: true,
      loadingMore: false
    }
  },
  created() {
    this.reload()
    this.loadAnnouncements()
  },
  methods: {
    headers() {
      const token = this.$store.state.user.token
      return token ? { Authorization: 'Bearer ' + token } : {}
    },
    async reload() {
      this.loading = true
      this.page = 1
      try {
        const resp = await fetch(
          `/api/notification/list?page=1&size=${this.size}&onlyUnread=${this.onlyUnread}`,
          { headers: this.headers() })
        const data = await resp.json()
        if (data.code === 200) {
          this.list = data.data.list || []
          this.unread = data.data.unread || 0
          this.hasMore = this.list.length < (data.data.total || 0)
        }
      } finally {
        this.loading = false
      }
    },
    async loadMore() {
      this.loadingMore = true
      try {
        const next = this.page + 1
        const resp = await fetch(
          `/api/notification/list?page=${next}&size=${this.size}&onlyUnread=${this.onlyUnread}`,
          { headers: this.headers() })
        const data = await resp.json()
        if (data.code === 200) {
          this.list = this.list.concat(data.data.list || [])
          this.page = next
          this.hasMore = this.list.length < (data.data.total || 0)
        }
      } finally {
        this.loadingMore = false
      }
    },
    async loadAnnouncements() {
      try {
        const resp = await fetch('/api/announcement/active', { headers: this.headers() })
        const data = await resp.json()
        if (data.code === 200) {
          this.announcements = data.data || []
        }
      } catch (e) { /* 公告拿不到不影响通知列表 */ }
    },
    async readAnnouncement(a) {
      try {
        await fetch(`/api/announcement/${a.id}/read`, { method: 'POST', headers: this.headers() })
        a.readAt = new Date().toISOString()
      } catch (e) { /* ignore */ }
    },
    async open(n) {
      if (n.isRead === 0) {
        try {
          await fetch('/api/notification/read', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', ...this.headers() },
            body: JSON.stringify({ id: n.id })
          })
          n.isRead = 1
          this.unread = Math.max(0, this.unread - 1)
        } catch (e) { /* 已读失败不影响跳转 */ }
      }
      if (n.bizType === 'order') {
        this.$router.push('/order-list')
      } else if (n.bizType === 'review') {
        this.$router.push('/user')
      } else if (n.bizType === 'ai') {
        this.$router.push('/user')
      } else if (n.bizType === 'recharge') {
        this.$router.push('/user')
      }
    },
    async readAll() {
      try {
        await fetch('/api/notification/read-all', { method: 'POST', headers: this.headers() })
      } catch (e) { /* ignore */ }
      this.reload()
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
.notification-page { max-width: 900px; margin: 20px auto; background: #fff; border-radius: 8px; padding: 20px 24px; }
.notify-head { display: flex; justify-content: space-between; align-items: center; padding-bottom: 12px; border-bottom: 1px solid #f0f0f0; }
.notify-head .title { font-size: 18px; font-weight: 600; }
.notify-head .actions { display: flex; align-items: center; gap: 16px; }
.notify-empty { text-align: center; color: #999; padding: 60px 0; }
.notify-empty i { font-size: 40px; display: block; margin-bottom: 10px; }
.notify-item { display: flex; gap: 10px; padding: 14px 4px; border-bottom: 1px solid #f7f7f7; cursor: pointer; }
.notify-item:hover { background: #fafafa; }
.notify-item .dot { width: 8px; height: 8px; border-radius: 50%; background: #f56c6c; margin-top: 8px; flex: 0 0 8px; }
.notify-item .body { flex: 1; }
.notify-item .row { display: flex; justify-content: space-between; }
.notify-item .n-title { font-size: 15px; color: #333; }
.notify-item.unread .n-title { font-weight: 600; }
.notify-item .n-time { font-size: 12px; color: #bbb; }
.notify-item .n-content { margin-top: 6px; font-size: 13px; color: #666; line-height: 1.6; }
.notify-more { text-align: center; color: #bbb; padding: 14px 0; font-size: 12px; }
.ann-list { margin-bottom: 12px; }
.ann-item { border: 1px solid #e8fbf1; background: #f2fbf6; border-radius: 6px; padding: 12px 14px; margin-bottom: 10px; }
.ann-item.unread { border-color: #b7ecd4; }
.ann-item .ann-head { display: flex; justify-content: space-between; align-items: center; }
.ann-item .ann-title { font-size: 14px; font-weight: 600; color: #047857; }
.ann-item .ann-time { font-size: 12px; color: #a8b6c8; }
.ann-item .ann-content { margin-top: 6px; font-size: 13px; color: #555; line-height: 1.6; white-space: pre-wrap; }
.ann-item .ann-foot { text-align: right; margin-top: 4px; }
</style>
