<template>
  <div class="login">
    <div class="login-container">
      <h2>后台管理系统</h2>
      <el-tabs v-model="activeTab" type="border-card">
        <el-tab-pane label="账号密码" name="password">
          <el-form :model="form" :rules="rules" ref="loginForm" label-width="80px">
            <el-form-item label="用户名" prop="username">
              <el-input v-model="form.username" placeholder="请输入用户名"></el-input>
            </el-form-item>
            <el-form-item label="密码" prop="password">
              <el-input type="password" v-model="form.password" placeholder="请输入密码"></el-input>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleLogin" :loading="loading" style="width: 100%">登录</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <el-tab-pane label="手机号" name="phone">
          <el-form :model="phoneForm" :rules="phoneRules" ref="phoneForm" label-width="80px">
            <el-form-item label="手机号" prop="phone">
              <el-input v-model="phoneForm.phone" placeholder="请输入手机号" maxlength="11"></el-input>
            </el-form-item>
            <el-form-item label="验证码" prop="code">
              <el-input v-model="phoneForm.code" placeholder="6 位验证码" maxlength="6">
                <el-button slot="append" :disabled="countdown > 0 || !validPhone" @click="sendCode">
                  {{ countdown > 0 ? countdown + 's' : '获取验证码' }}
                </el-button>
              </el-input>
            </el-form-item>
            <el-form-item v-if="phoneMode === 'register'" label="密码" prop="password">
              <el-input type="password" v-model="phoneForm.password" placeholder="设置密码（至少 6 位）"></el-input>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handlePhoneAuth" :loading="loading" style="width: 100%">
                {{ phoneMode === 'login' ? '验证码登录' : '注册并登录' }}
              </el-button>
            </el-form-item>
          </el-form>
          <div class="phone-switch">
            <a v-if="phoneMode === 'login'" @click="phoneMode = 'register'">还没有商家账号？手机号注册</a>
            <a v-else @click="phoneMode = 'login'">已有账号？验证码登录</a>
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<script>
export default {
  name: 'Login',
  data() {
    return {
      activeTab: 'password',
      form: { username: '', password: '' },
      rules: {
        username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
        password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
      },
      phoneMode: 'login',   // login / register
      phoneForm: { phone: '', code: '', password: '' },
      phoneRules: {
        phone: [{ required: true, pattern: /^1\d{10}$/, message: '请输入 11 位手机号', trigger: 'blur' }],
        code: [{ required: true, pattern: /^\d{6}$/, message: '请输入 6 位验证码', trigger: 'blur' }],
        password: [{ required: true, min: 6, message: '密码至少 6 位', trigger: 'blur' }]
      },
      countdown: 0,
      loading: false
    }
  },
  computed: {
    validPhone() { return /^1\d{10}$/.test(this.phoneForm.phone) }
  },
  beforeDestroy() { if (this.timer) clearInterval(this.timer) },
  methods: {
    async handleLogin() {
      this.$refs.loginForm.validate(async (valid) => {
        if (!valid) return
        this.loading = true
        try {
          const success = await this.$store.dispatch('login', this.form)
          if (success) {
            const userInfo = this.$store.state.user.info
            if (userInfo && (userInfo.role === 1 || userInfo.role === 2)) {
              this.$message.success('登录成功')
              this.$router.push('/dashboard')
            } else {
              this.$message.error('无权限访问后台系统')
              this.$store.dispatch('logout')
            }
          } else {
            this.$message.error('用户名或密码错误')
          }
        } catch (e) {
          this.$message.error('登录失败')
        } finally {
          this.loading = false
        }
      })
    },
    async sendCode() {
      try {
        // 注册用 merchant-register 场景（与用户注册验证码隔离）；登录复用 login 场景
        const scene = this.phoneMode === 'register' ? 'merchant-register' : 'login'
        const res = await this.$store.dispatch('sendSmsCode', { phone: this.phoneForm.phone, scene })
        this.$message.success('验证码已发送')
        this.countdown = 60
        this.timer = setInterval(() => {
          if (--this.countdown <= 0) { clearInterval(this.timer); this.countdown = 0 }
        }, 1000)
      } catch (e) {
        this.$message.error(e.message || '验证码发送失败')
      }
    },
    async handlePhoneAuth() {
      // 只校验当前模式需要的字段
      const fields = this.phoneMode === 'login' ? ['phone', 'code'] : ['phone', 'code', 'password']
      for (const f of fields) {
        if (!this.phoneForm[f] || (f === 'phone' && !this.validPhone)) {
          this.$message.warning('请填写完整的手机号和验证码' + (f === 'password' ? '及密码' : ''))
          return
        }
      }
      this.loading = true
      try {
        const payload = this.phoneMode === 'login'
          ? { phone: this.phoneForm.phone, code: this.phoneForm.code }
          : { phone: this.phoneForm.phone, code: this.phoneForm.code, password: this.phoneForm.password }
        const action = this.phoneMode === 'login' ? 'merchantPhoneLogin' : 'merchantPhoneRegister'
        await this.$store.dispatch(action, payload)
        const userInfo = this.$store.state.user.info
        if (userInfo && (userInfo.role === 1 || userInfo.role === 2)) {
          this.$message.success(this.phoneMode === 'login' ? '登录成功' : '注册成功')
          this.$router.push('/dashboard')
        } else {
          this.$message.error('非商家账号，无权限访问')
          this.$store.dispatch('logout')
        }
      } catch (e) {
        this.$message.error(e.message || '操作失败')
      } finally {
        this.loading = false
      }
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
}

.login-container {
  background: #fff;
  padding: 40px;
  border-radius: 8px;
  box-shadow: 0 2px 12px rgba(0,0,0,.1);
  width: 440px;
}

.login-container h2 {
  text-align: center;
  margin-bottom: 24px;
  color: #409EFF;
}

.phone-switch { text-align: center; margin-top: 4px; }
.phone-switch a { color: #409EFF; cursor: pointer; font-size: 13px; }
</style>
