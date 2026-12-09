import Vue from 'vue'
import Vuex from 'vuex'
import createPersistedState from 'vuex-persistedstate'
import api from '../api'

Vue.use(Vuex)

export default new Vuex.Store({
  state: {
    user: {
      token: null,
      info: null
    }
  },
  mutations: {
    SET_TOKEN(state, token) {
      state.user.token = token
    },
    SET_USER_INFO(state, userInfo) {
      state.user.info = userInfo
    },
    CLEAR_USER(state) {
      state.user.token = null
      state.user.info = null
    }
  },
  actions: {
    async login({ commit }, { username, password }) {
      const res = await api.post('/user/login', { username, password })
      if (res.code === 200) {
        commit('SET_TOKEN', res.data.token)
        commit('SET_USER_INFO', res.data.user)
        return true
      }
      return false
    },
    async sendSmsCode(_ctx, { phone, scene }) {
      const res = await api.post('/user/sms/send', { phone, scene })
      if (res.code === 200) return true
      throw new Error(res.message || '验证码发送失败')
    },
    async merchantPhoneLogin({ commit }, { phone, code }) {
      const res = await api.post('/user/merchant/phone/login', { phone, code })
      if (res.code === 200) {
        commit('SET_TOKEN', res.data.token)
        commit('SET_USER_INFO', res.data.user)
        return true
      }
      throw new Error(res.message || '登录失败')
    },
    async merchantPhoneRegister({ commit }, { phone, code, password }) {
      const res = await api.post('/user/merchant/phone/register', { phone, code, password })
      if (res.code === 200) {
        commit('SET_TOKEN', res.data.token)
        commit('SET_USER_INFO', res.data.user)
        return true
      }
      throw new Error(res.message || '注册失败')
    },
    async getUserInfo({ commit }) {
      const res = await api.get('/user/info')
      if (res.code === 200) {
        commit('SET_USER_INFO', res.data)
      }
    },
    logout({ commit }) {
      commit('CLEAR_USER')
    }
  },
  plugins: [createPersistedState()]
})



