<template>
  <div class="ai-chat">
    <!-- 悬浮入口按钮 -->
    <div v-if="!open" class="ai-fab" @click="open = true">
      <span class="ai-fab-icon">🐾</span>
      <span class="ai-fab-text">AI 导购</span>
    </div>

    <!-- 对话面板：左侧会话列表 + 右侧对话区 -->
    <div v-else :class="['ai-panel', { 'with-sidebar': showSessions }]">
      <!-- 左侧会话列表（可上下滑动） -->
      <div v-if="showSessions" class="ai-sidebar">
        <div class="ai-sidebar-head">
          <span>会话</span>
          <span class="ai-sidebar-collapse" @click="showSessions = false">«</span>
        </div>
        <div class="ai-sidebar-list">
          <div
            v-for="s in sessionList"
            :key="s.session_id"
            :class="['ai-session-item', { active: s.session_id === sessionId }]"
            @click="switchSession(s.session_id)"
          >
            <span class="ai-session-icon">🐾</span>
            <div class="ai-session-body">
              <div class="ai-session-title">{{ s.title || '新会话' }}</div>
              <div class="ai-session-time">{{ fmtTime(s.updated_at) }}</div>
            </div>
            <span class="ai-session-del" @click.stop="deleteSession(s)">🗑</span>
          </div>
          <div v-if="!sessionList.length" class="ai-empty">还没有历史会话</div>
        </div>
      </div>

      <div class="ai-header">
        <span class="ai-list-btn" @click="toggleSessions">📋</span>
        <span>🐾 智能导购助手</span>
        <span class="ai-header-actions">
          <span class="ai-new" @click="newSession">＋ 新会话</span>
          <span class="ai-close" @click="open = false">×</span>
        </span>
      </div>

      <div class="ai-messages" ref="messages">
        <div v-for="(m, i) in messages" :key="i" :class="['ai-msg', 'ai-msg-' + m.role, { 'has-image': !!m.image }]">
          <!-- 思考过程：仅模型返回 reasoning_content 时出现，流式期间展开、出答案后自动收起 -->
          <div v-if="m.thinking" class="ai-think">
            <div class="ai-think-head" @click="toggleThink(i)">
              <span>🧠 {{ m.thinkingDone ? '思考过程' : '正在思考' }}</span>
              <span class="ai-think-toggle">{{ m.thinkOpen ? '收起' : '展开' }}</span>
            </div>
            <div v-if="m.thinkOpen" class="ai-think-body">{{ m.thinking }}</div>
          </div>
          <!-- 工具调用轨迹：同一 seq 先 running 再更新为 ok/error -->
          <div v-if="m.tools && m.tools.length" class="ai-tools">
            <div v-for="t in m.tools" :key="t.seq" :class="['ai-tool-row', 'is-' + t.status]">
              <span class="ai-tool-ico">{{ t.status === 'ok' ? '✓' : (t.status === 'error' ? '✕' : '⋯') }}</span>
              <span class="ai-tool-text">
                <b>{{ t.label }}</b>
                <span v-if="t.args" class="ai-tool-args">{{ t.args }}</span>
                <span v-if="t.summary" class="ai-tool-sum">→ {{ t.summary }}</span>
              </span>
            </div>
          </div>
          <div v-if="m.image" class="ai-sent-image">
            <img v-if="!m.imageExpired" :src="m.image" alt="用户发送的图片" @error="onChatImageError(i)"/>
            <div v-else class="ai-sent-image-ghost">图片已过期或不可用</div>
          </div>
          <div v-if="m.content" class="ai-bubble" v-html="fmt(m.content)"></div>
          <div v-if="m.memory" class="ai-memory">🧠 {{ m.memory }}</div>
          <div v-if="m.products && m.products.length" class="ai-cards">
            <div
              v-for="p in m.products"
              :key="p.id"
              class="ai-card"
              @click="goProduct(p.id)"
              :title="'查看 ' + p.name"
            >
              <img class="ai-card-img" :src="p.image" alt="" loading="lazy" @error="onImgError"/>
              <div class="ai-card-info">
                <div class="ai-card-name">{{ p.name }}</div>
                <div class="ai-card-meta">
                  <span class="ai-card-price">¥{{ p.price }}</span>
                  <span class="ai-card-sales">已售{{ p.sales || 0 }}</span>
                </div>
              </div>
              <span class="ai-card-go">去看看 ›</span>
            </div>
            <!-- 对比卡片：只有两款商品时渲染为对比布局 -->
            <div v-if="m.isComparison" class="ai-compare">
              <div class="ai-compare-header">
                <span class="ai-compare-badge">对比</span>
                <span>以上两款商品对比如下：</span>
              </div>
            </div>
          </div>

          <!-- 待确认订单卡片：AI 只出草稿，用户点「确认下单」才真正创建 -->
          <div v-if="m.draft || m.order" class="ai-order">
            <div class="ai-order-head">
              <span>{{ isOrderDone(m) ? '✅ 订单已创建' : '🧾 待确认订单' }}</span>
              <span v-if="isOrderDone(m)" class="ai-order-no">{{ (m.order || m.createdOrder).orderNo }}</span>
            </div>

            <template v-if="isOrderDone(m)">
              <div class="ai-order-done">
                <div>订单号：{{ (m.order || m.createdOrder).orderNo }}</div>
                <div>订单金额：<b>¥{{ (m.order || m.createdOrder).totalAmount }}</b></div>
                <div class="ai-order-tip">这单是通过 AI 导购确认后创建的，还需要去订单页完成支付</div>
              </div>
              <div class="ai-order-actions">
                <button class="ai-btn primary" @click="goOrders">查看订单 ›</button>
                <button class="ai-btn" @click="goShopping">继续逛逛</button>
              </div>
            </template>

            <template v-else>
              <div class="ai-order-items">
                <div v-for="it in m.draft.items" :key="it.productId" class="ai-order-item">
                  <img class="ai-order-img" :src="it.image" alt="" loading="lazy" @error="onImgError"/>
                  <div class="ai-order-info">
                    <div class="ai-order-name">{{ it.name }}</div>
                    <div class="ai-order-meta">¥{{ it.price }} × {{ it.quantity }}</div>
                  </div>
                  <div class="ai-order-sub">¥{{ it.subtotal }}</div>
                </div>
              </div>
              <div class="ai-order-total">商品合计 <b>¥{{ m.draft.goodsAmount }}</b></div>
              <div v-if="m.draft.coupon" class="ai-order-tip">
                支付时可用券：{{ m.draft.coupon.name }}（{{ m.draft.coupon.rule }}），抵扣在支付时生效
              </div>
              <div v-if="!m.draft.address" class="ai-order-tip">没有查到已保存的收货地址，请手动填写</div>
              <div class="ai-order-form">
                <input v-model="m.form.receiverName" placeholder="收货人"/>
                <input v-model="m.form.receiverPhone" placeholder="手机号"/>
                <input v-model="m.form.address" placeholder="收货地址"/>
              </div>
              <div class="ai-order-actions">
                <button class="ai-btn primary" :disabled="m.orderState === 'creating'" @click="confirmOrder(m)">
                  {{ m.orderState === 'creating' ? '提交中…' : '确认下单' }}
                </button>
                <button class="ai-btn" :disabled="m.orderState === 'creating'" @click="cancelDraft(m)">取消</button>
              </div>
              <div v-if="!isLogin" class="ai-order-tip">下单需要先登录</div>
            </template>
          </div>
        </div>
        <div v-if="showTyping" class="ai-msg ai-msg-assistant">
          <div class="ai-bubble ai-typing">正在思考<span class="dot1">.</span><span class="dot2">.</span><span class="dot3">.</span></div>
        </div>
      </div>

      <!-- 未发送时的快捷问题 -->
      <div v-if="messages.length <= 1" class="ai-suggest">
        <span @click="ask('有什么热门商品推荐吗？')">🔥 热门推荐</span>
        <span @click="ask('我想买狗粮，有什么好的？')">🐶 买狗粮</span>
        <span v-if="isLogin" @click="ask('现在有什么优惠券可以领？')">🎟 领券</span>
        <span v-if="isLogin" @click="ask('我的订单发货了吗？')">📦 查订单</span>
      </div>

      <div v-if="imagePreview" class="ai-image-preview">
        <img :src="imagePreview" alt="待发送图片"/>
        <span @click="clearImage">×</span>
      </div>
      <div class="ai-input">
        <label class="ai-image-btn" title="发送图片给 AI 看（仅本轮有效）">
          <input type="file" accept="image/png,image/jpeg,image/webp" @change="onImageSelected" :disabled="sending"/>
          📷
        </label>
        <input
          v-model="input"
          placeholder="问问我，比如：猫砂哪款好？"
          @keyup.enter="send"
          :disabled="sending"
        />
        <button @click="send" :disabled="sending || imageUploading || (!input.trim() && !imageDataUrl)">发送</button>
      </div>
    </div>
  </div>
</template>

<script>
import api from '../api'

// 欢迎语用工厂函数：parseSSE 会对最后一条消息 $set，共享对象引用会被改坏
const greeting = () => ({ role: 'assistant', content: '您好！我是宠旅驿站 AI 导购，可以帮您找商品、查订单，试试下面的问题吧～' })

// 会话 ID 按账号隔离存 localStorage：每个账号（含匿名）独立一个 key，
// 不再因为"token 变了"就删掉会话 ID（那会让未登录→登录时历史"消失"）。
const sessionKey = (token) => token ? 'ai_session_id_' + String(token).slice(0, 16) : 'ai_session_id_anon'
const getSessionId = (token) => localStorage.getItem(sessionKey(token)) || ''
const setSessionId = (token, sid) => localStorage.setItem(sessionKey(token), sid)
const clearSessionId = (token) => localStorage.removeItem(sessionKey(token))

export default {
  name: 'AiChat',
  data() {
    // 会话 id 按账号隔离：每个账号独立 key，刷新后能找回自己的会话
    const token = this.$store.state.user.token || ''
    const sessionId = getSessionId(token)
    return {
      open: false,
      input: '',
      messages: [greeting()],
      sending: false,
      sessionId,
      controller: null,
      showSessions: false,   // 左侧会话列表开关
      sessionList: [],
      imageDataUrl: '',      // 本轮待发送图片（OSS URL 或 data URL 兜底）
      imagePreview: '',
      imageUploading: false  // 上传中禁用发送，避免竞态
    }
  },
  computed: {
    isLogin() {
      return !!this.$store.state.user.token
    },
    // 只在「还没收到任何增量」时显示点点点，避免和思考块/正文重复
    showTyping() {
      if (!this.sending) return false
      const last = this.messages[this.messages.length - 1]
      if (!last) return false
      return !last.content && !last.thinking && !(last.tools && last.tools.length)
    }
  },
  created() {
    // 刷新/重开后从 ai-service 回放本会话的可见历史（服务端已过滤内部附注）
    if (this.sessionId) this.loadHistory()
    // 会话列表也提前加载，左侧展开时立刻有数据（不必等用户点开按钮）
    this.loadSessions()
  },
  methods: {
    async loadHistory() {
      try {
        const resp = await fetch(`/ai/api/chat/history?session_id=${encodeURIComponent(this.sessionId)}`)
        const data = await resp.json()
        if (data.code === 200 && Array.isArray(data.data) && data.data.length) {
          // 正文 + 商品卡片 + 工具轨迹一起回放，否则刷新只剩一段干巴巴的文字
          this.messages = data.data.map(m => ({
            role: m.role,
            content: m.content,
            // 用户发的图也要回放：漏了这个字段，刷新后缩略图就消失
            image: m.image || '',
            products: m.products || [],
            tools: m.tools || [],
            // 订单草稿与已创建订单都随历史回来：刷新后卡片还在，一眼看出这单是 AI 帮着下的
            draft: m.draft || null,
            order: m.order || null,
            orderState: m.order ? 'done' : 'idle',
            form: this.draftForm(m.draft)
          }))
          this.scrollBottom()
        }
      } catch (e) { /* 回放失败不影响新对话 */ }
    },
    // 新建会话：掐断在跑的流 + 清本地 id + 回到欢迎语（左栏保持展开）
    newSession() {
      if (this.controller) this.controller.abort()
      this.sessionId = ''
      clearSessionId(this.$store.state.user.token || '')
      this.input = ''
      this.messages = [greeting()]
    },
    // 左栏开合 + 拉列表
    async toggleSessions() {
      this.showSessions = !this.showSessions
      if (this.showSessions) await this.loadSessions()
    },
    async loadSessions() {
      try {
        const resp = await fetch('/ai/api/sessions', {
          headers: { Authorization: 'Bearer ' + (this.$store.state.user.token || '') }
        })
        const data = await resp.json()
        this.sessionList = (data.code === 200 && data.data) || []
      } catch (e) { this.sessionList = [] }
    },
    // 切回旧会话
    async switchSession(sid) {
      if (this.controller) this.controller.abort()
      this.sessionId = sid
      setSessionId(this.$store.state.user.token || '', sid)
      this.sending = false
      this.messages = []
      await this.loadHistory()
      if (!this.messages.length) this.messages = [greeting()]
    },
    // 物理删除（二次确认）
    deleteSession(s) {
      const done = async () => {
        try {
          const resp = await fetch('/ai/api/sessions/' + encodeURIComponent(s.session_id), {
            method: 'DELETE',
            headers: { Authorization: 'Bearer ' + (this.$store.state.user.token || '') }
          })
          const data = await resp.json()
          if (data.code === 200) {
            this.sessionList = this.sessionList.filter(x => x.session_id !== s.session_id)
            if (s.session_id === this.sessionId) this.newSession()
          } else {
            this.$message.error(data.message || '删除失败')
          }
        } catch (e) {
          this.$message.error('删除失败，请稍后再试')
        }
      }
      if (this.$confirm) {
        this.$confirm(`确定删除会话「${s.title || '新会话'}」吗？删除后不可恢复。`, '删除确认', {
          confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning'
        }).then(done).catch(() => {})
      } else if (window.confirm('确定删除该会话？删除后不可恢复。')) {
        done()
      }
    },
    // unix 秒 → MM-DD HH:mm（左栏时间戳）
    fmtTime(ts) {
      const d = new Date((ts || 0) * 1000)
      const p = n => (n < 10 ? '0' : '') + n
      return `${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
    },
    // 展开/收起某条消息的思考过程
    toggleThink(i) {
      const m = this.messages[i]
      this.$set(m, 'thinkOpen', !m.thinkOpen)
    },
    // 极简 markdown：先转义防 XSS，再把 **加粗** 渲染成 <strong>；换行靠 CSS white-space
    fmt(text) {
      // 模型偶尔会吐 <br> 之类的 HTML，转义后会变成字面量，先换成换行
      const normalized = String(text).replace(/<br\s*\/?>/gi, '\n')
      const esc = normalized.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      return esc.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    },
    goProduct(id) {
      this.$router.push(`/product/${id}`)
    },
    // 订单是否已经创建（本地点完 / 刷新后从历史带回）
    isOrderDone(m) {
      return !!(m.order || m.orderState === 'done')
    },
    // 草稿里的默认地址 → 收货信息表单
    draftForm(draft) {
      const a = (draft && draft.address) || {}
      return {
        receiverName: a.receiverName || '',
        receiverPhone: a.receiverPhone || '',
        address: a.detail || ''
      }
    },
    // 下单成功后回写服务端：刷新页面卡片仍显示「已创建」，也留痕是 AI 帮着下的单
    async recordOrder(orderId) {
      try {
        await fetch('/ai/api/chat/record-order', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            session_id: this.sessionId,
            order_id: orderId,
            token: this.$store.state.user.token || ''
          })
        })
      } catch (e) { /* 回写失败不影响下单本身 */ }
    },
    async discardDraft() {
      try {
        await fetch('/ai/api/chat/discard-draft', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            session_id: this.sessionId,
            token: this.$store.state.user.token || ''
          })
        })
      } catch (e) { /* 忽略 */ }
    },
    // 确认下单：AI 只负责出草稿，真正的 /order/create 由用户点这一下触发
    async confirmOrder(m) {
      if (!this.isLogin) {
        this.$message.warning('请先登录再下单')
        this.$router.push('/login')
        return
      }
      const f = m.form || {}
      if (!f.receiverName || !f.receiverPhone || !f.address) {
        this.$message.warning('请填写完整的收货信息')
        return
      }
      this.$set(m, 'orderState', 'creating')
      try {
        const res = await api.post('/order/create', {
          address: f.address,
          receiverName: f.receiverName,
          receiverPhone: f.receiverPhone,
          orderItems: (m.draft.items || []).map(i => ({ productId: i.productId, quantity: i.quantity }))
        })
        if (res.code === 200 && res.data) {
          this.$set(m, 'createdOrder', {
            id: res.data.id,
            orderNo: res.data.orderNo,
            totalAmount: res.data.totalAmount
          })
          this.$set(m, 'orderState', 'done')
          this.$message.success('订单已创建，去订单页完成支付')
          this.recordOrder(res.data.id)
        } else {
          this.$set(m, 'orderState', 'idle')
        }
      } catch (e) {
        this.$set(m, 'orderState', 'idle')
        this.$message.error(e.message || '下单失败')
      }
      this.scrollBottom()
    },
    cancelDraft(m) {
      this.$set(m, 'draft', null)
      this.$message.info('已取消这次下单')
      this.discardDraft()  // 服务端也摘掉，否则刷新后卡片又冒出来
    },
    goOrders() {
      this.$router.push('/order-list')
    },
    goShopping() {
      this.$router.push('/')
    },
    onImgError(e) {
      e.target.style.visibility = 'hidden'
    },
    // 会话图过期/加载失败：换成灰白占位（不能像商品卡那样藏起来，图是这条消息唯一的线索）
    onChatImageError(i) {
      const m = this.messages[i]
      if (m) this.$set(m, 'imageExpired', true)
    },
    ask(text) {
      this.input = text
      this.send()
    },
    scrollBottom() {
      this.$nextTick(() => {
        const el = this.$refs.messages
        el.scrollTop = el.scrollHeight
      })
    },
    // 选图 → canvas 压缩（最长边1024px、quality 0.8）→ data URL，只存在本轮
    onImageSelected(e) {
      const file = e.target.files && e.target.files[0]
      if (!file) return
      if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type)) {
        this.$message && this.$message.error ? this.$message.error('仅支持 jpg/png/webp') : alert('仅支持 jpg/png/webp')
        e.target.value = ''
        return
      }
      const reader = new FileReader()
      reader.onload = () => {
        const img = new Image()
        img.onload = () => {
          const max = 1024
          const scale = Math.min(1, max / Math.max(img.width, img.height))
          const canvas = document.createElement('canvas')
          canvas.width = Math.round(img.width * scale)
          canvas.height = Math.round(img.height * scale)
          canvas.getContext('2d').drawImage(img, 0, 0, canvas.width, canvas.height)
          const dataUrl = canvas.toDataURL('image/jpeg', 0.8)
          if (dataUrl.length > 2 * 1024 * 1024) {
            (this.$message && this.$message.error ? this.$message.error : alert)('图片压缩后仍过大，请换一张')
            return
          }
          this.imagePreview = dataUrl
          this.imageDataUrl = ''   // 上传完成后填入 OSS URL
          this.imageUploading = true
          // 上传到 OSS，拿公网 URL：刷新后历史能回放图片，且不占 Redis
          canvas.toBlob(async blob => {
            const fd = new FormData()
            fd.append('file', blob, 'chat-image.jpg')
            try {
              const token = this.$store.state.user.token || ''
              const resp = await fetch('/api/file/upload?scene=chat', {
                method: 'POST',
                headers: token ? { 'Authorization': 'Bearer ' + token } : {},
                body: fd
              })
              const r = await resp.json()
              if (r.code === 200 && r.data && r.data.url) {
                this.imageDataUrl = r.data.url
              } else {
                // 上传失败也能发图：退化成 data URL（本轮可见，刷新后无图）
                this.imageDataUrl = dataUrl
              }
            } catch (err) {
              this.imageDataUrl = dataUrl
            } finally {
              this.imageUploading = false
            }
          }, 'image/jpeg', 0.8)
        }
        img.src = reader.result
      }
      reader.readAsDataURL(file)
      e.target.value = ''
    },
    clearImage() {
      this.imageDataUrl = ''
      this.imagePreview = ''
    },
    async send() {
      const text = this.input.trim()
      if ((!text && !this.imageDataUrl) || this.sending || this.imageUploading) return
      this.input = ''
      const image = this.imageDataUrl
      this.clearImage()
      this.messages.push({ role: 'user', content: text || '这张图帮我看看', image: image })
      this.messages.push({ role: 'assistant', content: '', thinking: '', thinkOpen: true, tools: [] })
      this.sending = true
      this.scrollBottom()

      this.controller = new AbortController()
      try {
        const resp = await fetch('/ai/api/chat/stream', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            message: text,
            session_id: this.sessionId,
            token: this.$store.state.user.token || '',
            image: image
          }),
          signal: this.controller.signal
        })
        await this.parseSSE(resp.body)
      } catch (e) {
        if (e.name !== 'AbortError') {
          this.fillLast('AI 服务连接失败，请确认 ai-service 已启动（端口 8082）。')
        }
      } finally {
        this.sending = false
        // 新会话首条消息才在后端产生，且当前会话标题会变 → 左栏开着就刷新
        if (this.showSessions) this.loadSessions()
      }
    },
    // 手写 SSE 解析：事件以空行分隔，data 跨行用 \n 拼接
    async parseSSE(stream) {
      const reader = stream.getReader()
      const decoder = new TextDecoder('utf-8')
      let buffer = ''
      let answer = ''

      while (true) {
        const { done, value } = await reader.read()
        if (done) break
        // sse_starlette 按 SSE 规范用 \r\n 分隔，统一成 \n 才能匹配下方的 '\n\n'
        buffer += decoder.decode(value, { stream: true }).replace(/\r\n/g, '\n')

        let idx
        while ((idx = buffer.indexOf('\n\n')) !== -1) {
          const raw = buffer.slice(0, idx)
          buffer = buffer.slice(idx + 2)

          let event = 'message'
          const dataLines = []
          raw.split('\n').forEach(line => {
            if (line.startsWith('event:')) event = line.slice(6).trim()
            else if (line.startsWith('data:')) dataLines.push(line.slice(5).replace(/^\s/, ''))
          })
          const data = dataLines.join('\n')

          if (event === 'session') {
            this.sessionId = data
            setSessionId(this.$store.state.user.token || '', data)
          } else if (event === 'thinking') {
            // 思维链增量：先累积再整块渲染（思考块默认展开，出答案后自动收起）
            const last = this.messages[this.messages.length - 1]
            this.$set(last, 'thinking', (last.thinking || '') + data)
            if (last.thinkOpen === undefined) this.$set(last, 'thinkOpen', true)
            this.scrollBottom()
          } else if (event === 'tool') {
            this.upsertTool(data)
            this.scrollBottom()
          } else if (event === 'order_draft') {
            // 待确认订单：落到最后一条消息上，由模板渲染确认卡片
            try {
              const draft = JSON.parse(data)
              const addr = draft.address || {}
              const last = this.messages[this.messages.length - 1]
              this.$set(last, 'draft', draft)
              this.$set(last, 'orderState', 'idle')
              this.$set(last, 'form', this.draftForm(draft))
              this.scrollBottom()
            } catch (e) { /* 草稿数据异常就当没收到，文字照常展示 */ }
          } else if (event === 'products') {
            try {
              const last = this.messages[this.messages.length - 1]
              this.$set(last, 'products', JSON.parse(data))
            } catch (e) { /* 卡片数据异常不影响文字回答 */ }
          } else if (event === 'memory') {
            this.$set(this.messages[this.messages.length - 1], 'memory', data)
          } else if (event === 'token') {
            answer += data
            const last = this.messages[this.messages.length - 1]
            // 正文开始到达：思考块自动收起（只自动收一次，之后交回用户控制）
            if (last.thinking && last.thinkOpen && !last.thinkAutoClosed) {
              this.$set(last, 'thinkOpen', false)
              this.$set(last, 'thinkAutoClosed', true)
            }
            this.$set(last, 'content', answer)
            this.scrollBottom()
          } else if (event === 'done') {
            const last = this.messages[this.messages.length - 1]
            this.$set(last, 'thinkingDone', true)
          } else if (event === 'error') {
            this.fillLast(data)
          }
        }
      }
      // 兜底：一条文字都没收到
      if (!answer && !this.messages[this.messages.length - 1].content) {
        this.fillLast('（没有收到回复，请重试）')
      }
    },
    // 工具事件按 seq 原地更新（running → ok/error），没有则追加
    upsertTool(raw) {
      const last = this.messages[this.messages.length - 1]
      if (!last) return
      let evt
      try {
        evt = JSON.parse(raw)
      } catch (e) {
        evt = { seq: 'x' + Date.now(), label: String(raw), status: 'running', args: '', summary: '' }
      }
      if (!last.tools) this.$set(last, 'tools', [])
      const idx = last.tools.findIndex(t => t.seq === evt.seq)
      if (idx >= 0) {
        last.tools.splice(idx, 1, Object.assign({}, last.tools[idx], evt))
      } else {
        last.tools.push(evt)
      }
    },
    fillLast(content) {
      const last = this.messages[this.messages.length - 1]
      this.$set(last, 'content', content)
      this.$set(last, 'thinkingDone', true)
      this.scrollBottom()
    }
  },
  beforeDestroy() {
    if (this.controller) this.controller.abort()
  }
}
</script>

<style scoped>
.ai-fab {
  position: fixed;
  top: 82px;
  right: 16px;
  z-index: 9999;
  background: linear-gradient(135deg, #ff9a56, #ff6a3d);
  color: #fff;
  border-radius: 24px;
  padding: 12px 20px;
  cursor: pointer;
  box-shadow: 0 6px 20px rgba(255, 106, 61, 0.4);
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 15px;
  transition: transform 0.2s;
}
.ai-fab:hover { transform: translateY(-2px); }
.ai-fab-icon { font-size: 18px; }

.ai-panel {
  position: fixed;
  top: 80px;
  right: 16px;
  bottom: 16px;
  z-index: 9999;
  width: 20vw;
  min-width: 380px;
  max-width: 560px;
  background: #fff;
  border-radius: 14px;
  box-shadow: 0 10px 40px rgba(0, 0, 0, 0.18);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
/* 展开左栏：整体加宽 200px，聊天列靠 padding-left 让位（右锚定 → 向左生长） */
.ai-panel.with-sidebar {
  width: calc(20vw + 200px);
  min-width: 580px;
  max-width: 760px;
  padding-left: 200px;
}
/* 左侧会话列表：绝对定位贴面板左缘 */
.ai-sidebar {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 200px;
  background: #fafafa;
  border-right: 1px solid #f0f0f0;
  display: flex;
  flex-direction: column;
}
.ai-sidebar-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 12px;
  font-size: 14px;
  font-weight: 600;
  border-bottom: 1px solid #f0f0f0;
}
.ai-sidebar-collapse { cursor: pointer; }
.ai-sidebar-list { flex: 1; overflow-y: auto; padding: 6px; }
.ai-session-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 8px;
  cursor: pointer;
}
.ai-session-item:hover { background: #f0f0f0; }
.ai-session-item.active { background: #fff3ec; }
.ai-session-item.active .ai-session-title { font-weight: 600; color: #ff6a3d; }
.ai-session-icon { flex: none; font-size: 13px; }
.ai-session-body { flex: 1; min-width: 0; }
.ai-session-title {
  font-size: 13px;
  color: #333;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ai-session-time { font-size: 11px; color: #aaa; margin-top: 2px; }
.ai-session-del { flex: none; font-size: 13px; opacity: 0; transition: opacity .15s; }
.ai-session-item:hover .ai-session-del { opacity: .6; }
.ai-session-del:hover { opacity: 1; }
.ai-empty { padding: 24px 12px; text-align: center; color: #bbb; font-size: 13px; }
.ai-header {
  background: linear-gradient(135deg, #ff9a56, #ff6a3d);
  color: #fff;
  padding: 14px 16px;
  font-weight: 600;
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.ai-close { font-size: 22px; cursor: pointer; line-height: 1; }
.ai-list-btn { cursor: pointer; }
.ai-header-actions { display: flex; align-items: center; gap: 12px; }
.ai-new { font-size: 12px; cursor: pointer; opacity: .95; }

.ai-messages {
  flex: 1;
  overflow-y: auto;
  padding: 14px;
  background: #f7f8fa;
}
.ai-msg { margin-bottom: 12px; display: flex; }
.ai-msg-user { justify-content: flex-end; }
/* 带图的用户消息：图片在上、文字在下，整体右对齐（默认 flex 行会把两者并排） */
.ai-msg-user.has-image { flex-direction: column; align-items: flex-end; }
.ai-msg-assistant { flex-direction: column; align-items: flex-start; }
.ai-bubble {
  max-width: 80%;
  padding: 9px 13px;
  border-radius: 12px;
  font-size: 14px;
  line-height: 1.55;
  white-space: pre-wrap;
  word-break: break-word;
}
.ai-msg-user .ai-bubble {
  background: #ff6a3d;
  color: #fff;
  border-bottom-right-radius: 3px;
}
.ai-msg-assistant .ai-bubble {
  background: #fff;
  color: #333;
  border: 1px solid #eee;
  border-bottom-left-radius: 3px;
}
.ai-bubble ::v-deep strong { color: #ff6a3d; }
.ai-memory {
  margin-top: 6px;
  font-size: 12px;
  color: #9a866b;
  background: #faf5ee;
  border: 1px solid #f0e4d2;
  border-radius: 10px;
  padding: 3px 10px;
}

/* 商品卡片：窄面板内横排小卡，整卡点击跳详情 */
.ai-cards {
  width: 100%;
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.ai-card {
  display: flex;
  align-items: center;
  gap: 10px;
  background: #fff;
  border: 1px solid #eee;
  border-radius: 10px;
  padding: 8px;
  cursor: pointer;
  transition: box-shadow 0.15s, border-color 0.15s;
}
.ai-card:hover {
  border-color: #ffb089;
  box-shadow: 0 4px 14px rgba(255, 106, 61, 0.18);
}
.ai-card-img {
  width: 64px;
  height: 64px;
  flex: none;
  object-fit: cover;
  border-radius: 8px;
  background: #f3f7f5;
}
.ai-card-info { flex: 1; min-width: 0; }
.ai-card-name {
  font-size: 14px;
  color: #333;
  line-height: 1.4;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.ai-card-meta {
  margin-top: 4px;
  display: flex;
  align-items: baseline;
  gap: 10px;
}
.ai-card-price { color: #ff4d2d; font-weight: 700; font-size: 15px; }
.ai-card-sales { color: #999; font-size: 12px; }
.ai-card-go { flex: none; color: #ff6a3d; font-size: 12px; }
/* 思考过程块 */
.ai-think {
  width: 100%;
  max-width: 88%;
  margin-bottom: 6px;
}
.ai-think-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  padding: 6px 10px;
  font-size: 12px;
  color: #8d8d8d;
  background: #f2f3f5;
  border-radius: 8px;
  cursor: pointer;
  user-select: none;
}
.ai-think-toggle { color: #b1b3b8; font-size: 11px; }
.ai-think-body {
  margin-top: 4px;
  padding: 8px 10px;
  max-height: 220px;
  overflow-y: auto;
  font-size: 12px;
  line-height: 1.65;
  color: #7f7f7f;
  background: #fafafa;
  border: 1px dashed #e4e7ed;
  border-radius: 8px;
  white-space: pre-wrap;
  word-break: break-word;
}

/* 工具调用轨迹 */
.ai-tools {
  width: 100%;
  max-width: 88%;
  margin-bottom: 6px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.ai-tool-row {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  padding: 5px 9px;
  font-size: 12px;
  line-height: 1.45;
  color: #606266;
  background: #fff;
  border: 1px solid #f0f0f0;
  border-radius: 8px;
}
.ai-tool-row.is-running { color: #a8abb2; }
.ai-tool-ico { flex: none; color: #c0c4cc; }
.ai-tool-row.is-ok .ai-tool-ico { color: #67c23a; }
.ai-tool-row.is-error .ai-tool-ico { color: #f56c6c; }
.ai-tool-row.is-running .ai-tool-ico { animation: blink 1s infinite; }
.ai-tool-text { word-break: break-word; }
.ai-tool-text b { font-weight: 600; color: #4b4b4b; }
.ai-tool-args { margin-left: 6px; color: #b1b3b8; }
.ai-tool-sum { margin-left: 6px; color: #67c23a; }
.ai-tool-row.is-error .ai-tool-sum { color: #f56c6c; }

/* 待确认订单卡片 */
.ai-order {
  width: 100%;
  margin: 8px 0 4px;
  padding: 10px 12px;
  background: #fff;
  border: 1px solid #ffe0d3;
  border-radius: 10px;
  box-shadow: 0 2px 10px rgba(255, 106, 61, 0.08);
}
.ai-order-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
  font-size: 13px;
  font-weight: 600;
  color: #ff6a3d;
}
.ai-order-no { font-size: 11px; font-weight: 400; color: #b1b3b8; }
.ai-order-items { display: flex; flex-direction: column; gap: 6px; }
.ai-order-item { display: flex; align-items: center; gap: 8px; }
.ai-order-img {
  flex: none;
  width: 34px;
  height: 34px;
  border-radius: 6px;
  object-fit: cover;
  background: #f5f7fa;
}
.ai-order-info { flex: 1; min-width: 0; }
.ai-order-name {
  font-size: 12px;
  color: #333;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ai-order-meta { font-size: 11px; color: #909399; }
.ai-order-sub { flex: none; font-size: 12px; font-weight: 600; color: #ff4d2d; }
.ai-order-total {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed #f0e0d8;
  font-size: 12px;
  color: #606266;
}
.ai-order-total b { font-size: 14px; color: #ff4d2d; }
.ai-order-tip { margin-top: 6px; font-size: 11px; line-height: 1.5; color: #9a866b; }
.ai-order-form { display: flex; flex-direction: column; gap: 6px; margin-top: 8px; }
.ai-order-form input {
  box-sizing: border-box;
  width: 100%;
  padding: 6px 8px;
  font-size: 12px;
  color: #333;
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  outline: none;
}
.ai-order-form input:focus { border-color: #ff9a56; }
.ai-order-done { font-size: 12px; line-height: 1.9; color: #606266; }
.ai-order-actions { display: flex; gap: 8px; margin-top: 10px; }
.ai-btn {
  padding: 6px 14px;
  font-size: 12px;
  color: #606266;
  background: #fff;
  border: 1px solid #dcdfe6;
  border-radius: 6px;
  cursor: pointer;
}
.ai-btn.primary { color: #fff; background: #ff6a3d; border-color: #ff6a3d; }
.ai-btn.primary:hover { background: #ff7d55; }
.ai-btn:disabled { opacity: 0.6; cursor: not-allowed; }
@keyframes blink { 50% { opacity: 0.3; } }
.ai-typing { color: #999; }
.ai-typing .dot1 { animation: blink 1s infinite; }
.ai-typing .dot2 { animation: blink 1s 0.2s infinite; }
.ai-typing .dot3 { animation: blink 1s 0.4s infinite; }

.ai-suggest {
  display: flex;
  gap: 8px;
  padding: 8px 14px 0;
  flex-wrap: wrap;
  background: #f7f8fa;
}
.ai-suggest span {
  font-size: 12px;
  padding: 5px 10px;
  background: #fff;
  border: 1px solid #ffd1ba;
  color: #ff6a3d;
  border-radius: 14px;
  cursor: pointer;
}
.ai-suggest span:hover { background: #fff3ec; }

.ai-input {
  display: flex;
  gap: 8px;
  padding: 12px 14px;
  border-top: 1px solid #f0f0f0;
}
.ai-input input {
  flex: 1;
  border: 1px solid #e0e0e0;
  border-radius: 8px;
  padding: 9px 12px;
  font-size: 14px;
  outline: none;
}
.ai-input input:focus { border-color: #ff9a56; }
.ai-input button {
  background: #ff6a3d;
  color: #fff;
  border: none;
  border-radius: 8px;
  padding: 0 16px;
  cursor: pointer;
  font-size: 14px;
}
.ai-input button:disabled { background: #ccc; cursor: not-allowed; }
.ai-image-btn {
  display: inline-flex; align-items: center; justify-content: center;
  width: 36px; height: 36px; border-radius: 8px; cursor: pointer;
  border: 1px solid #ddd; font-size: 17px; flex-shrink: 0;
}
.ai-image-btn:hover { border-color: #ff9a56; background: #fff7f0; }
.ai-image-btn input { display: none; }
.ai-image-preview {
  position: relative; display: inline-block; margin: 8px 0 0 12px;
}
.ai-image-preview img {
  max-width: 120px; max-height: 120px; border-radius: 8px; border: 1px solid #ddd;
}
.ai-image-preview span {
  position: absolute; top: -8px; right: -8px; width: 20px; height: 20px;
  border-radius: 50%; background: #333; color: #fff; text-align: center;
  line-height: 20px; cursor: pointer; font-size: 15px;
}
.ai-sent-image { display: flex; justify-content: flex-end; align-self: flex-end; margin-bottom: 6px; }
.ai-sent-image img {
  max-width: 180px; max-height: 180px; border-radius: 10px;
  border: 1px solid rgba(0,0,0,.08);
}
/* 会话图在 OSS 已过期（30 天生命周期）或网络抖动时：占位与真图同尺寸，避免气泡跳动 */
.ai-sent-image-ghost {
  width: 120px; height: 120px; border-radius: 10px;
  border: 1px dashed rgba(0,0,0,.12);
  background: #f2f2f4; color: #9a9aa2;
  display: flex; align-items: center; justify-content: center;
  text-align: center; font-size: 12px; line-height: 1.4; padding: 0 10px;
}
</style>
