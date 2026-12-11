import { defineStore } from 'pinia'

const STORAGE_KEY = 'reservoir-auth'

function loadPersisted() {
  try {
    return JSON.parse(localStorage.getItem(STORAGE_KEY)) || {}
  } catch {
    return {}
  }
}

export const useUserStore = defineStore('user', {
  state: () => {
    const persisted = loadPersisted()
    return {
      token: persisted.token || '',
      userInfo: persisted.userInfo || null,
    }
  },
  getters: {
    isLoggedIn: (state) => Boolean(state.token),
    roleCode: (state) => state.userInfo?.roleCode || '',
    realName: (state) => state.userInfo?.realName || '',
  },
  actions: {
    setAuth(token, userInfo) {
      this.token = token
      this.userInfo = userInfo
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ token, userInfo }))
    },
    clear() {
      this.token = ''
      this.userInfo = null
      localStorage.removeItem(STORAGE_KEY)
    },
  },
})
