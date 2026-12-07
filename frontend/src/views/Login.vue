<template>
  <div class="login">
    <div class="login-background">
      <div class="bg-shape shape-1"></div>
      <div class="bg-shape shape-2"></div>
      <div class="bg-shape shape-3"></div>
    </div>
    <div class="login-container">
      <div class="login-header">
        <div class="logo-icon">
          <i class="el-icon-s-home"></i>
        </div>
        <h2>欢迎回来</h2>
        <p class="subtitle">登录您的账户以继续</p>
      </div>
      <el-tabs v-model="loginMode" class="login-tabs">
        <el-tab-pane label="账号登录" name="account"></el-tab-pane>
        <el-tab-pane label="手机号登录" name="phone"></el-tab-pane>
      </el-tabs>
      <el-form v-if="loginMode === 'account'" :model="form" :rules="rules" ref="loginForm" label-width="0" class="login-form">
        <el-form-item prop="username">
          <el-input 
            v-model="form.username" 
            placeholder="请输入用户名"
            prefix-icon="el-icon-user"
            size="large"
          ></el-input>
        </el-form-item>
        <el-form-item prop="password">
          <el-input 
            type="password" 
            v-model="form.password" 
            placeholder="请输入密码"
            prefix-icon="el-icon-lock"
            size="large"
            show-password
            @keyup.enter.native="handleLogin"
          ></el-input>
        </el-form-item>
        <el-form-item>
          <el-button 
            type="primary" 
            @click="handleLogin" 
            :loading="loading"
            class="login-btn"
            size="large"
          >
            {{ loading ? '登录中...' : '登录' }}
          </el-button>
        </el-form-item>
        <div class="register-link">
          <span>还没有账户？</span>
          <el-button type="text" @click="$router.push('/register')" class="link-btn">立即注册</el-button>
        </div>
      </el-form>

      <el-form v-else :model="phoneForm" :rules="phoneRules" ref="phoneForm" label-width="0" class="login-form">
        <el-form-item prop="phone">
          <el-input v-model="phoneForm.phone" placeholder="请输入手机号" prefix-icon="el-icon-mobile-phone" size="large" maxlength="11"></el-input>
        </el-form-item>
        <el-form-item prop="code">
          <el-input v-model="phoneForm.code" placeholder="请输入验证码" prefix-icon="el-icon-key" size="large" maxlength="6" @keyup.enter.native="handlePhoneLogin">
            <el-button slot="append" :disabled="countdown > 0" @click="sendCode" class="code-btn">
              {{ countdown > 0 ? countdown + 's 后重发' : '获取验证码' }}
            </el-button>
          </el-input>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handlePhoneLogin" :loading="phoneLoading" class="login-btn" size="large">
            {{ phoneLoading ? '登录中...' : '登录 / 注册' }}
          </el-button>
        </el-form-item>
        <div class="tip-line">未注册的手机号验证后自动注册</div>
      </el-form>
    </div>
  </div>
</template>

<script>
import api from '../api'

export default {
  name: 'Login',
  data() {
    return {
      form: {
        username: '',
        password: ''
      },
      rules: {
        username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
        password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
      },
      loading: false,
      // 手机号登录
      loginMode: 'account',
      phoneForm: { phone: '', code: '' },
      phoneRules: {
        phone: [
          { required: true, message: '请输入手机号', trigger: 'blur' },
          { pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' }
        ],
        code: [
          { required: true, message: '请输入验证码', trigger: 'blur' },
          { pattern: /^\d{6}$/, message: '验证码为 6 位数字', trigger: 'blur' }
        ]
      },
      phoneLoading: false,
      countdown: 0,
      countdownTimer: null
    }
  },
  beforeDestroy() {
    if (this.countdownTimer) clearInterval(this.countdownTimer)
  },
  methods: {
    async handleLogin() {
      this.$refs.loginForm.validate(async (valid) => {
        if (valid) {
          this.loading = true
          try {
            const success = await this.$store.dispatch('login', this.form)
            if (success) {
              this.$message.success('登录成功')
              this.$router.push('/')
            } else {
              this.$message.error('用户名或密码错误')
            }
          } catch (e) {
            this.$message.error('登录失败')
          } finally {
            this.loading = false
          }
        }
      })
    },
    async sendCode() {
      try {
        const valid = await new Promise(resolve => this.$refs.phoneForm.validateField('phone', err => resolve(!err)))
        if (!valid) return
        const res = await api.post('/user/sms/send', { phone: this.phoneForm.phone, scene: 'login' })
        if (res.code === 200) {
          this.$message.success('验证码已发送，请查看后端控制台日志')
          this.countdown = 60
          this.countdownTimer = setInterval(() => {
            this.countdown--
            if (this.countdown <= 0) clearInterval(this.countdownTimer)
          }, 1000)
        } else {
          this.$message.error(res.message || '发送失败')
        }
      } catch (e) {
        this.$message.error('发送失败')
      }
    },
    async handlePhoneLogin() {
      this.$refs.phoneForm.validate(async (valid) => {
        if (!valid) return
        this.phoneLoading = true
        try {
          await this.$store.dispatch('phoneLogin', {
            phone: this.phoneForm.phone, code: this.phoneForm.code
          })
          this.$message.success('登录成功')
          this.$router.push('/')
        } catch (e) {
          this.$message.error(e.message || '登录失败')
        } finally {
          this.phoneLoading = false
        }
      })
    }
  }
}
</script>

<style scoped>
.login {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  position: relative;
  overflow: hidden;
}

.login-background {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  overflow: hidden;
  z-index: 0;
}

.bg-shape {
  position: absolute;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.1);
  animation: float 20s infinite ease-in-out;
}

.shape-1 {
  width: 300px;
  height: 300px;
  top: -100px;
  left: -100px;
  animation-delay: 0s;
}

.shape-2 {
  width: 200px;
  height: 200px;
  bottom: -50px;
  right: -50px;
  animation-delay: 5s;
}

.shape-3 {
  width: 150px;
  height: 150px;
  top: 50%;
  right: 10%;
  animation-delay: 10s;
}

@keyframes float {
  0%, 100% {
    transform: translate(0, 0) rotate(0deg);
  }
  33% {
    transform: translate(30px, -30px) rotate(120deg);
  }
  66% {
    transform: translate(-20px, 20px) rotate(240deg);
  }
}

.login-container {
  background: rgba(255, 255, 255, 0.95);
  backdrop-filter: blur(10px);
  padding: 50px 40px;
  border-radius: 20px;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.3);
  width: 420px;
  position: relative;
  z-index: 1;
  animation: slideUp 0.5s ease-out;
}

@keyframes slideUp {
  from {
    opacity: 0;
    transform: translateY(30px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.login-header {
  text-align: center;
  margin-bottom: 40px;
}

.logo-icon {
  width: 80px;
  height: 80px;
  margin: 0 auto 20px;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  border-radius: 20px;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 10px 30px rgba(102, 126, 234, 0.4);
}

.logo-icon i {
  font-size: 40px;
  color: #fff;
}

.login-header h2 {
  font-size: 28px;
  font-weight: bold;
  color: #333;
  margin-bottom: 10px;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}

.subtitle {
  color: #909399;
  font-size: 14px;
  margin: 0;
}

.login-form {
  margin-top: 30px;
}

.login-form ::v-deep .el-input__inner {
  height: 50px;
  border-radius: 10px;
  border: 2px solid #e4e7ed;
  transition: all 0.3s;
}

.login-form ::v-deep .el-input__inner:focus {
  border-color: #667eea;
  box-shadow: 0 0 0 3px rgba(102, 126, 234, 0.1);
}

.login-form ::v-deep .el-input__prefix {
  left: 15px;
}

.login-form ::v-deep .el-input__icon {
  color: #909399;
  font-size: 18px;
}

.login-btn {
  width: 100%;
  height: 50px;
  border-radius: 10px;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  border: none;
  font-size: 16px;
  font-weight: bold;
  box-shadow: 0 10px 30px rgba(102, 126, 234, 0.4);
  transition: all 0.3s;
}

.login-btn:hover {
  transform: translateY(-2px);
  box-shadow: 0 15px 40px rgba(102, 126, 234, 0.5);
}

.login-btn:active {
  transform: translateY(0);
}

.register-link {
  text-align: center;
  margin-top: 20px;
  color: #909399;
  font-size: 14px;
}

.link-btn {
  color: #667eea;
  font-weight: bold;
  padding: 0 5px;
}

.link-btn:hover {
  color: #764ba2;
}

.login-tabs >>> .el-tabs__header { margin-bottom: 22px; }
.login-tabs >>> .el-tabs__item { font-size: 15px; }
.code-btn { padding: 0 12px; font-size: 13px; }
.tip-line { text-align: center; font-size: 12px; color: #909399; margin-top: 6px; }
</style>

