<template>
  <el-container class="layout">
    <el-aside width="200px" class="sidebar">
      <div class="logo">宠旅驿站</div>
      <el-menu
        :default-active="activeMenu"
        router
        class="side-menu"
      >
        <el-menu-item index="/dashboard">
          <i class="el-icon-s-home"></i>
          <span>首页</span>
        </el-menu-item>
        <!-- 管理员菜单（商家功能已拆到独立的商家中心） -->
        <el-menu-item index="/admin/users">
          <i class="el-icon-user"></i>
          <span>用户管理</span>
        </el-menu-item>
        <el-menu-item index="/admin/merchants">
          <i class="el-icon-s-shop"></i>
          <span>商家管理</span>
        </el-menu-item>
        <el-menu-item index="/admin/products">
          <i class="el-icon-goods"></i>
          <span>商品管理</span>
        </el-menu-item>
        <el-menu-item index="/admin/orders">
          <i class="el-icon-s-order"></i>
          <span>订单管理</span>
        </el-menu-item>
        <el-menu-item index="/admin/categories">
          <i class="el-icon-menu"></i>
          <span>分类管理</span>
        </el-menu-item>
        <el-menu-item index="/admin/recharge-audit">
          <i class="el-icon-money"></i>
          <span slot="title">充值记录</span>
        </el-menu-item>
        <el-menu-item index="/admin/review-audit">
          <i class="el-icon-chat-dot-round"></i>
          <span slot="title">评价审核</span>
        </el-menu-item>
        <el-menu-item index="/admin/ai-usage">
          <i class="el-icon-data-analysis"></i>
          <span slot="title">AI 用量</span>
        </el-menu-item>
        <el-menu-item index="/admin/seckill-ops">
          <i class="el-icon-timer"></i>
          <span slot="title">秒杀运营</span>
        </el-menu-item>
        <el-menu-item index="/admin/announcements">
          <i class="el-icon-bell"></i>
          <span slot="title">公告管理</span>
        </el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <div class="header-right">
          <!-- 站内信：铃铛红点 = 站内信未读 + 公告未读，30s 轮询（不做 WebSocket，见 docs/trade/in-site-notification-v1.md §10） -->
          <el-badge :value="unreadCount" :hidden="!unreadCount" :max="99" class="notify-badge">
            <el-button type="text" icon="el-icon-bell" @click="$router.push('/notifications')">消息</el-button>
          </el-badge>
          <span>欢迎，{{ userInfo?.username }}</span>
          <el-button type="text" @click="showPasswordDialog = true">修改密码</el-button>
          <el-button type="text" @click="handleLogout">退出</el-button>
        </div>
      </el-header>
      
      <!-- 修改密码对话框 -->
      <el-dialog
        title="修改密码"
        :visible.sync="showPasswordDialog"
        width="500px"
        :close-on-click-modal="false"
      >
        <el-form
          :model="passwordForm"
          :rules="passwordRules"
          ref="passwordForm"
          label-width="100px"
        >
          <el-form-item label="原密码" prop="oldPassword">
            <el-input
              type="password"
              v-model="passwordForm.oldPassword"
              placeholder="请输入原密码"
              show-password
            ></el-input>
          </el-form-item>
          <el-form-item label="新密码" prop="newPassword">
            <el-input
              type="password"
              v-model="passwordForm.newPassword"
              placeholder="请输入新密码"
              show-password
            ></el-input>
          </el-form-item>
          <el-form-item label="确认密码" prop="confirmPassword">
            <el-input
              type="password"
              v-model="passwordForm.confirmPassword"
              placeholder="请再次输入新密码"
              show-password
            ></el-input>
          </el-form-item>
        </el-form>
        <div slot="footer" class="dialog-footer">
          <el-button @click="showPasswordDialog = false">取消</el-button>
          <el-button type="primary" @click="handleUpdatePassword" :loading="passwordLoading">确定</el-button>
        </div>
      </el-dialog>
      <el-main class="main-content">
        <router-view/>
      </el-main>
    </el-container>
  </el-container>
</template>

<script>
import { mapState } from 'vuex'
import api from '../api'

export default {
  name: 'Layout',
  data() {
    const validateConfirmPassword = (rule, value, callback) => {
      if (value !== this.passwordForm.newPassword) {
        callback(new Error('两次输入的密码不一致'))
      } else {
        callback()
      }
    }
    return {
      showPasswordDialog: false,
      passwordLoading: false,
      unreadCount: 0,
      unreadTimer: null,
      passwordForm: {
        oldPassword: '',
        newPassword: '',
        confirmPassword: ''
      },
      passwordRules: {
        oldPassword: [
          { required: true, message: '请输入原密码', trigger: 'blur' }
        ],
        newPassword: [
          { required: true, message: '请输入新密码', trigger: 'blur' },
          { min: 6, message: '密码长度不能少于6位', trigger: 'blur' }
        ],
        confirmPassword: [
          { required: true, message: '请再次输入新密码', trigger: 'blur' },
          { validator: validateConfirmPassword, trigger: 'blur' }
        ]
      }
    }
  },
  computed: {
    ...mapState({
      userInfo: state => state.user.info
    }),
    activeMenu() {
      return this.$route.path
    }
  },
  mounted() {
    // 如果用户信息不存在，尝试获取
    if (!this.userInfo && this.$store.state.user.token) {
      this.$store.dispatch('getUserInfo')
    }
    this.loadUnread()
    this.unreadTimer = setInterval(this.loadUnread, 30000)
  },
  beforeDestroy() {
    if (this.unreadTimer) {
      clearInterval(this.unreadTimer)
      this.unreadTimer = null
    }
  },
  methods: {
    /** 红点 = 站内信未读 + 公告未读（管理员也会收到公告与支付异常通知） */
    async loadUnread() {
      try {
        const [n, a] = await Promise.all([
          api.get('/notification/unread-count'),
          api.get('/announcement/unread-count')
        ])
        this.unreadCount = (n.data?.unread || 0) + (a.data?.unread || 0)
      } catch (e) {
        // 轮询失败静默，下一轮再试
      }
    },
    handleLogout() {
      this.$store.dispatch('logout')
      this.$router.push('/login')
    },
    handleUpdatePassword() {
      this.$refs.passwordForm.validate(async (valid) => {
        if (!valid) {
          return false
        }
        this.passwordLoading = true
        try {
          const res = await api.put('/user/password', {
            oldPassword: this.passwordForm.oldPassword,
            newPassword: this.passwordForm.newPassword
          })
          if (res.code === 200) {
            this.$message.success('密码修改成功')
            this.showPasswordDialog = false
            this.passwordForm = {
              oldPassword: '',
              newPassword: '',
              confirmPassword: ''
            }
            this.$refs.passwordForm.resetFields()
          }
        } catch (e) {
          // 错误信息已在拦截器中显示
        } finally {
          this.passwordLoading = false
        }
      })
    }
  }
}
</script>

<style scoped>
.layout {
  height: 100vh;
}

.sidebar {
  background: linear-gradient(180deg, #6a5af9 0%, #3d3bf3 55%, #2b2bd6 100%);
  height: 100vh;
  position: fixed;
  left: 0;
  top: 0;
  box-shadow: 4px 0 18px rgba(43, 43, 214, .18);
  z-index: 10;
}

/* 渐变侧栏里的菜单：透明底 + 半透明白字，选中项做成胶囊 */
.sidebar ::v-deep .side-menu {
  background: transparent;
  border-right: 0;
  padding: 6px 8px;
}
.sidebar ::v-deep .side-menu .el-menu-item,
.sidebar ::v-deep .side-menu .el-submenu__title {
  color: rgba(255, 255, 255, .82);
  border-radius: 8px;
  margin: 2px 0;
}
.sidebar ::v-deep .side-menu .el-menu-item i,
.sidebar ::v-deep .side-menu .el-submenu__title i {
  color: rgba(255, 255, 255, .72);
}
.sidebar ::v-deep .side-menu .el-menu-item:hover,
.sidebar ::v-deep .side-menu .el-submenu__title:hover {
  background: rgba(255, 255, 255, .12) !important;
  color: #fff;
}
.sidebar ::v-deep .side-menu .el-menu-item.is-active {
  background: rgba(255, 255, 255, .20) !important;
  color: #fff;
  font-weight: 600;
}
.sidebar ::v-deep .side-menu .el-menu-item.is-active i {
  color: #fff;
}
.sidebar ::v-deep .side-menu .el-menu--inline {
  background: rgba(0, 0, 0, .16) !important;
  border-radius: 10px;
  margin: 2px 0 4px;
  padding: 4px 0;
}
.sidebar ::v-deep .side-menu .el-menu--inline .el-menu-item {
  color: rgba(255, 255, 255, .88);
  min-width: 0;
}
.sidebar ::v-deep .side-menu .el-menu--inline .el-menu-item.is-active {
  background: rgba(255, 255, 255, .18) !important;
}

.logo {
  height: 60px;
  line-height: 60px;
  text-align: center;
  color: #fff;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 1px;
  background-color: transparent;
  border-bottom: 1px solid rgba(255, 255, 255, .14);
}

.header {
  background: #fff;
  box-shadow: 0 2px 12px rgba(80, 70, 229, .08);
  line-height: 60px;
  margin-left: 200px;
  border-bottom: 1px solid var(--pm-border);
}

.header-right {
  float: right;
  display: flex;
  align-items: center;
  gap: 15px;
}

.header-right .el-button {
  padding: 0;
}

.main-content {
  margin-left: 200px;
  background: var(--pm-page-bg);
  min-height: calc(100vh - 60px);
}
</style>

