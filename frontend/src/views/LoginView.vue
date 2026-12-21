<template>
  <div class="login-container">
    <div class="login-card">
      <div class="login-header">
        <div class="login-brand-row">
          <div class="login-brand-mark">V</div>
          <span class="login-brand-name">VulnArk</span>
          <span class="login-brand-pill">PSIRT</span>
        </div>
        <h1 class="login-title">登录安全工作台</h1>
        <p class="login-subtitle">产品安全漏洞跟踪与合规研判平台</p>
      </div>
      
      <div class="login-form">
        <a-form
          :model="form"
          :rules="rules"
          @submit="handleSubmit"
          layout="vertical"
          size="large"
        >
          <a-form-item field="username" label="用户名">
            <a-input
              v-model="form.username"
              placeholder="请输入用户名"
              :prefix="IconUser"
            />
          </a-form-item>
          
          <a-form-item field="password" label="密码">
            <a-input-password
              v-model="form.password"
              placeholder="请输入密码"
              :prefix="IconLock"
            />
          </a-form-item>
          
          <a-form-item>
            <a-button
              type="primary"
              html-type="submit"
              long
              :loading="loading"
              class="login-button"
            >
              登录
            </a-button>
          </a-form-item>
        </a-form>
        
        <div v-if="registerEnabled" class="login-footer">
          <span>还没有账号？</span>
          <a-link @click="$router.push('/register')">立即注册</a-link>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { IconUser, IconLock } from '@arco-design/web-vue/es/icon'
import { useAuthStore } from '@/stores/auth'
import { getRegisterStatus } from '@/api/auth'
import type { LoginRequest } from '@/types/auth'

const router = useRouter()
const authStore = useAuthStore()

const loading = ref(false)
const registerEnabled = ref(false)

onMounted(async () => {
  try {
    const res = await getRegisterStatus()
    registerEnabled.value = !!res?.registerEnabled
  } catch {
    registerEnabled.value = false
  }
})
const form = reactive<LoginRequest>({
  username: '',
  password: ''
})

const rules = {
  username: [
    { required: true, message: '请输入用户名' }
  ],
  password: [
    { required: true, message: '请输入密码' },
    { min: 6, message: '密码至少6位' }
  ]
}

const handleSubmit = async () => {
  loading.value = true
  try {
    await authStore.login(form)
    Message.success('登录成功')
    const redirect = sessionStorage.getItem('login_redirect')
    if (redirect) { sessionStorage.removeItem('login_redirect'); router.push(redirect) }
    else router.push('/dashboard')
  } catch (error: any) {
    Message.error(error.message || '登录失败')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-container {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: #f8f9fb;
  background-image: radial-gradient(#e2e6ee 1px, transparent 1px);
  background-size: 20px 20px;
  padding: var(--spacing-lg);
}

.login-card {
  width: 100%;
  max-width: 400px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 12px;
  box-shadow: 0 8px 30px rgba(15, 23, 42, 0.06);
  padding: 32px 30px 26px;
}

.login-header {
  margin-bottom: 24px;
}

.login-brand-row {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 16px;
}

.login-brand-mark {
  width: 28px;
  height: 28px;
  border-radius: 7px;
  background: linear-gradient(135deg, #1d4ed8, #3b82f6);
  color: #ffffff;
  font-weight: 700;
  font-size: 15px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.login-brand-name {
  font-size: 16px;
  font-weight: 700;
  color: var(--text-primary);
  letter-spacing: -0.02em;
}

.login-brand-pill {
  font-size: 10.5px;
  font-weight: 600;
  color: var(--primary-700);
  background: var(--primary-50);
  border: 1px solid var(--primary-200);
  padding: 0 6px;
  border-radius: 4px;
  line-height: 18px;
}

.login-title {
  font-size: 20px;
  font-weight: 600;
  color: var(--text-primary);
  margin: 0 0 4px 0;
  letter-spacing: -0.015em;
}

.login-subtitle {
  color: var(--text-muted);
  font-size: 13px;
  margin: 0;
}

.login-form {
  margin-bottom: 12px;
}

.login-button {
  height: 40px;
  font-weight: 500;
  background: var(--primary-600);
  border: none;
  border-radius: 7px;
  transition: background-color var(--transition-fast);
}

.login-button:hover {
  background: var(--primary-700);
}

.login-footer {
  text-align: center;
  color: var(--text-secondary);
  padding-top: var(--spacing-lg);
  border-top: 1px solid var(--border);
}

.login-footer a {
  color: var(--primary-600);
  font-weight: 500;
  margin-left: var(--spacing-xs);
}

@media (max-width: 480px) {
  .login-container {
    padding: var(--spacing-md);
  }
  
  .login-card {
    padding: var(--spacing-xl);
  }
  
  .login-title {
    font-size: 1.5rem;
  }
}
</style> 