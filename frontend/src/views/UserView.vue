<template>
  <div class="user-page">
    <div class="plane-page-shell">
      <div class="plane-page-header">
        <div class="header-title-group">
          <h2 class="page-title">用户管理</h2>
          <span class="total-pill tabular-nums">{{ users.length }} 人</span>
        </div>
        <div class="header-actions">
          <a-button type="primary" size="small" @click="openCreateModal">
            <template #icon><icon-plus /></template>
            新建用户
          </a-button>
        </div>
      </div>

      <div class="plane-table-wrap">
        <a-table :data="users" :loading="loading" :bordered="false" :pagination="false">
          <template #columns>
            <a-table-column title="ID" data-index="id" :width="68" />
            <a-table-column title="用户" data-index="username" :width="190">
              <template #cell="{ record }">
                <div class="user-cell">
                  <span class="mini-avatar">{{ (record.fullName || record.username || 'U').charAt(0).toUpperCase() }}</span>
                  <div>
                    <div class="user-cell-name">{{ record.fullName || record.username }}</div>
                    <div class="user-cell-sub">@{{ record.username }}</div>
                  </div>
                </div>
              </template>
            </a-table-column>
            <a-table-column title="邮箱" data-index="email" :width="210" />
            <a-table-column title="最后活跃" :width="115">
              <template #cell="{ record }">
                <span v-if="record.lastActiveAt" class="active-cell">
                  <span :class="['plane-dot', isActive(record.lastActiveAt) ? 'dot-online' : 'dot-offline']"></span>
                  <span :style="{ color: isActive(record.lastActiveAt) ? '#15803d' : '#6b7280', fontSize: '12px' }">
                    {{ isActive(record.lastActiveAt) ? '在线' : timeAgo(record.lastActiveAt) }}
                  </span>
                </span>
                <span v-else style="color:#9ca3af;font-size:12px">从未登录</span>
              </template>
            </a-table-column>
            <a-table-column title="角色" data-index="role" :width="115">
              <template #cell="{ record }">
                <span :class="['plane-badge', `role-${record.role}`]">
                  {{ getRoleLabel(record.role) }}
                </span>
              </template>
            </a-table-column>
            <a-table-column title="状态" data-index="status" :width="95">
              <template #cell="{ record }">
                <span class="status-cell">
                  <span :class="['plane-dot', record.status === 'ACTIVE' ? 'dot-online' : 'dot-disabled']"></span>
                  <span :style="{ color: record.status === 'ACTIVE' ? '#1f2937' : '#6b7280', fontSize: '12.5px' }">
                    {{ getStatusLabel(record.status) }}
                  </span>
                </span>
              </template>
            </a-table-column>
            <a-table-column title="创建时间" data-index="createdTime" :width="155">
              <template #cell="{ record }">
                <span class="tabular-nums" style="color: var(--text-muted); font-size: 12.5px;">
                  {{ formatDate(record.createdTime) }}
                </span>
              </template>
            </a-table-column>
            <a-table-column title="操作" :width="180" fixed="right">
              <template #cell="{ record }">
                <a-space :size="2">
                  <a-button type="text" size="mini" @click="editUser(record)">编辑</a-button>
                  <a-button 
                    v-if="!isDefaultAdmin(record)"
                    type="text" 
                    size="mini" 
                    :status="record.status === 'ACTIVE' ? 'danger' : 'normal'"
                    @click="toggleUserStatus(record)"
                  >
                    {{ record.status === 'ACTIVE' ? '禁用' : '启用' }}
                  </a-button>
                  <a-button 
                    v-if="!isDefaultAdmin(record)"
                    type="text" 
                    size="mini" 
                    status="danger" 
                    @click="deleteUser(record)"
                  >
                    删除
                  </a-button>
                  <span v-if="isDefaultAdmin(record)" class="sys-admin-pill">系统内置</span>
                </a-space>
              </template>
            </a-table-column>
          </template>
        </a-table>
      </div>
    </div>

    <!-- 创建/编辑用户模态框 -->
    <a-modal 
      v-model:visible="modalVisible" 
      :title="isEditing ? '编辑用户' : '新建用户'"
      @ok="handleSave"
      @cancel="handleCancel"
      :confirm-loading="saveLoading"
    >
      <a-form :model="formData" layout="vertical" ref="formRef">
        <a-row :gutter="16">
          <a-col :span="12">
            <a-form-item 
              field="username" 
              label="用户名" 
              :rules="[{ required: true, message: '请输入用户名' }]"
            >
              <a-input v-model="formData.username" placeholder="请输入用户名" :disabled="isEditing" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item 
              field="fullName" 
              label="姓名"
              :rules="[{ required: true, message: '请输入姓名' }]"
            >
              <a-input v-model="formData.fullName" placeholder="请输入姓名" />
            </a-form-item>
          </a-col>
        </a-row>
        
        <a-row :gutter="16">
          <a-col :span="12">
            <a-form-item 
              field="email" 
              label="邮箱"
              :rules="[
                { required: true, message: '请输入邮箱' },
                { type: 'email', message: '请输入有效的邮箱地址' }
              ]"
            >
              <a-input v-model="formData.email" placeholder="请输入邮箱" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item 
              field="role" 
              label="角色"
              :rules="[{ required: true, message: '请选择角色' }]"
            >
              <a-select v-model="formData.role" placeholder="请选择角色">
                <a-option value="ADMIN">管理员</a-option>
                <a-option value="MANAGER">项目经理</a-option>
                <a-option value="ANALYST">安全分析师</a-option>
                <a-option value="VIEWER">查看者</a-option>
                <a-option value="USER">普通用户</a-option>
              </a-select>
            </a-form-item>
          </a-col>
        </a-row>

        <a-row :gutter="16">
          <a-col :span="12">
            <a-form-item 
              field="department" 
              label="部门"
            >
              <a-input v-model="formData.department" placeholder="请输入部门" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item 
              field="position" 
              label="职位"
            >
              <a-input v-model="formData.position" placeholder="请输入职位" />
            </a-form-item>
          </a-col>
        </a-row>

        <a-row :gutter="16">
          <a-col :span="12">
            <a-form-item 
              field="phone" 
              label="电话"
            >
              <a-input v-model="formData.phone" placeholder="请输入电话" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item 
              field="status" 
              label="状态"
            >
              <a-select v-model="formData.status" placeholder="请选择状态">
                <a-option value="ACTIVE">启用</a-option>
                <a-option value="INACTIVE">禁用</a-option>
                <a-option value="LOCKED">锁定</a-option>
              </a-select>
            </a-form-item>
          </a-col>
        </a-row>

        <a-form-item 
          v-if="!isEditing"
          field="password" 
          label="密码"
          :rules="[{ required: true, message: '请输入密码' }, { minLength: 6, message: '密码长度至少6位' }]"
        >
          <a-input-password v-model="formData.password" placeholder="请输入密码" />
        </a-form-item>
      </a-form>
    </a-modal>

    <!-- 重置密码模态框 -->
    <a-modal 
      v-model:visible="passwordModalVisible" 
      title="重置密码"
      @ok="handleResetPassword"
      @cancel="passwordModalVisible = false"
      :confirm-loading="resetPasswordLoading"
    >
      <a-form :model="passwordFormData" layout="vertical">
        <a-form-item 
          field="password" 
          label="新密码"
          :rules="[{ required: true, message: '请输入新密码' }, { minLength: 6, message: '密码长度至少6位' }]"
        >
          <a-input-password v-model="passwordFormData.password" placeholder="请输入新密码" />
        </a-form-item>
        <a-form-item 
          field="confirmPassword" 
          label="确认密码"
          :rules="[
            { required: true, message: '请确认密码' },
            { validator: validatePasswordConfirm }
          ]"
        >
          <a-input-password v-model="passwordFormData.confirmPassword" placeholder="请再次输入密码" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup lang="ts">

const isActive = (t: string) => new Date(t).getTime() > Date.now() - 5 * 60 * 1000
const timeAgo = (t: string) => {
  const m = Math.floor((Date.now() - new Date(t).getTime()) / 60000)
  if (m < 60) return m + ' 分钟前'
  if (m < 1440) return Math.floor(m / 60) + ' 小时前'
  return Math.floor(m / 1440) + ' 天前'
}
import { ref, onMounted, reactive } from 'vue'
import { IconPlus } from '@arco-design/web-vue/es/icon'
import { Message, Modal } from '@arco-design/web-vue'
import dayjs from 'dayjs'
import { userApi, type User, type UserRequest } from '../api/user'

// 响应式数据
const users = ref<User[]>([])
const loading = ref(false)
const modalVisible = ref(false)
const passwordModalVisible = ref(false)
const saveLoading = ref(false)
const resetPasswordLoading = ref(false)
const isEditing = ref(false)
const editingUserId = ref<number | null>(null)
const resetPasswordUserId = ref<number | null>(null)

// 表单数据
const formData = reactive<UserRequest>({
  username: '',
  email: '',
  fullName: '',
  role: 'VIEWER',
  status: 'ACTIVE',
  department: '',
  position: '',
  phone: '',
  password: ''
})

const passwordFormData = reactive({
  password: '',
  confirmPassword: ''
})

// 表单引用
const formRef = ref()

// 加载用户数据
const loadUsers = async () => {
  try {
    loading.value = true
    
    // 首先尝试获取所有用户
    const userData = await userApi.getAllUsers()
    
    if (Array.isArray(userData)) {
      users.value = userData
      Message.success(`成功加载 ${userData.length} 个用户`)
    } else {
      // 如果getAllUsers返回格式不对，尝试分页查询
      const fallbackData = await userApi.getUsers({ page: 0, size: 100 })
      
      if (fallbackData && fallbackData.content && Array.isArray(fallbackData.content)) {
        users.value = fallbackData.content
        Message.success(`成功加载 ${fallbackData.content.length} 个用户`)
      } else {
        Message.error('用户数据格式错误')
      }
    }
  } catch (error: any) {
    Message.error('加载用户数据失败: ' + (error.message || '未知错误'))
  } finally {
    loading.value = false
  }
}

// 打开创建模态框
const openCreateModal = () => {
  isEditing.value = false
  editingUserId.value = null
  resetFormData()
  modalVisible.value = true
}

// 编辑用户
const editUser = (user: User) => {
  isEditing.value = true
  editingUserId.value = user.id
  
  // 填充表单数据
  Object.assign(formData, {
    username: user.username,
    email: user.email,
    fullName: user.fullName || '',
    role: user.role,
    status: user.status,
    department: user.department || '',
    position: user.position || '',
    phone: user.phone || '',
    password: ''
  })
  
  modalVisible.value = true
}

// 重置表单数据
const resetFormData = () => {
  Object.assign(formData, {
    username: '',
    email: '',
    fullName: '',
    role: 'VIEWER',
    status: 'ACTIVE',
    department: '',
    position: '',
    phone: '',
    password: ''
  })
}

// 保存用户
const handleSave = async () => {
  try {
    // 表单验证（失败时 validate 会 reject，单独捕获给出明确提示）
    await formRef.value?.validate()
  } catch (validationError) {
    Message.warning('表单填写不完整，请检查红色标注的必填项')
    return
  }
  try {

    saveLoading.value = true

    if (isEditing.value && editingUserId.value) {
      // 编辑用户
      const updateData = { ...formData }
      delete updateData.password // 编辑时不包含密码
      await userApi.updateUser(editingUserId.value, updateData)
      Message.success('用户更新成功')
    } else {
      // 创建用户
      await userApi.createUser(formData)
      Message.success('用户创建成功')
    }

    modalVisible.value = false
    await loadUsers()
  } catch (error: any) {
    Message.error('保存失败: ' + (error.message || '未知错误'))
  } finally {
    saveLoading.value = false
  }
}

// 取消操作
const handleCancel = () => {
  modalVisible.value = false
  resetFormData()
}

// 切换用户状态
const toggleUserStatus = (user: User) => {
  if (isDefaultAdmin(user)) {
    Message.warning('默认管理员账户不能被禁用')
    return
  }

  let newStatus: 'ACTIVE' | 'INACTIVE' | 'LOCKED'
  let actionText: string
  
  if (user.status === 'ACTIVE') {
    newStatus = 'INACTIVE'
    actionText = '禁用'
  } else {
    newStatus = 'ACTIVE'
    actionText = '启用'
  }
  
  Modal.confirm({
    title: `确认${actionText}用户`,
    content: `确定要${actionText}用户 "${user.fullName || user.username}" 吗？`,
    onOk: async () => {
      try {
        await userApi.updateUserStatus(user.id, newStatus)
        Message.success(`用户${actionText}成功`)
        await loadUsers()
      } catch (error: any) {
        Message.error(`${actionText}失败: ` + (error.message || '未知错误'))
      }
    }
  })
}

// 删除用户
const deleteUser = (user: User) => {
  if (isDefaultAdmin(user)) {
    Message.warning('默认管理员账户不能被删除')
    return
  }

  Modal.confirm({
    title: '确认删除用户',
    content: `确定要删除用户 "${user.fullName || user.username}" 吗？此操作不可恢复。`,
    onOk: async () => {
      try {
        await userApi.deleteUser(user.id)
        Message.success('用户删除成功')
        await loadUsers()
      } catch (error: any) {
        Message.error('删除失败: ' + (error.message || '未知错误'))
      }
    }
  })
}

// 重置密码
const resetPassword = (user: User) => {
  resetPasswordUserId.value = user.id
  passwordFormData.password = ''
  passwordFormData.confirmPassword = ''
  passwordModalVisible.value = true
}

// 处理重置密码
const handleResetPassword = async () => {
  try {
    if (!passwordFormData.password || passwordFormData.password !== passwordFormData.confirmPassword) {
      Message.error('密码不匹配')
      return
    }

    resetPasswordLoading.value = true
    await userApi.resetUserPassword(resetPasswordUserId.value!, passwordFormData.password)
    Message.success('密码重置成功')
    passwordModalVisible.value = false
  } catch (error: any) {
    Message.error('重置密码失败: ' + (error.message || '未知错误'))
  } finally {
    resetPasswordLoading.value = false
  }
}

// 密码确认验证
const validatePasswordConfirm = (value: string, callback: Function) => {
  if (value && value !== passwordFormData.password) {
    callback('两次输入的密码不一致')
  } else {
    callback()
  }
}

// 工具函数
const isDefaultAdmin = (user: User) => {
  return user.id === 1 && user.username === 'admin' && user.role === 'ADMIN'
}

const getRoleColor = (role: string) => {
  const colors = {
    ADMIN: 'red',
    MANAGER: 'orange',
    ANALYST: 'blue',
    VIEWER: 'green',
    USER: 'cyan'
  }
  return colors[role as keyof typeof colors] || 'gray'
}

const getRoleLabel = (role: string) => {
  const labels = {
    ADMIN: '管理员',
    MANAGER: '项目经理',
    ANALYST: '安全分析师',
    VIEWER: '查看者',
    USER: '普通用户'
  }
  return labels[role as keyof typeof labels] || role
}

const getStatusColor = (status: string) => {
  const colors = {
    ACTIVE: 'green',
    INACTIVE: 'red',
    LOCKED: 'orange'
  }
  return colors[status as keyof typeof colors] || 'gray'
}

const getStatusLabel = (status: string) => {
  const labels = {
    ACTIVE: '启用',
    INACTIVE: '禁用',
    LOCKED: '锁定'
  }
  return labels[status as keyof typeof labels] || status
}

const formatDate = (date: string) => {
  return date ? dayjs(date).format('YYYY-MM-DD HH:mm') : ''
}

// 组件挂载时加载数据
onMounted(() => {
  loadUsers()
})
</script>

<style scoped>
.user-page {
  width: 100%;
  padding: 0;
}
.plane-page-shell {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-xl);
  overflow: hidden;
  box-shadow: var(--shadow-xs);
}
.plane-page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 18px 12px;
  border-bottom: 1px solid var(--border-subtle);
}
.header-title-group {
  display: flex;
  align-items: center;
  gap: 10px;
}
.page-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
}
.total-pill {
  font-size: 12px;
  font-weight: 500;
  color: var(--text-muted);
  background: var(--bg-subtle);
  border: 1px solid var(--border-subtle);
  padding: 1px 8px;
  border-radius: 999px;
}
.plane-table-wrap {
  padding: 0 0 8px;
}
.user-cell {
  display: flex;
  align-items: center;
  gap: 9px;
}
.mini-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: #e0e7ff;
  color: #3730a3;
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.user-cell-name {
  font-size: 13px;
  font-weight: 500;
  color: var(--text-primary);
  line-height: 1.25;
}
.user-cell-sub {
  font-size: 11.5px;
  color: var(--text-muted);
  line-height: 1.25;
}
.active-cell,
.status-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.dot-online { background: #10b981; }
.dot-offline { background: #cbd5e1; }
.dot-disabled { background: #9ca3af; }

.role-ADMIN { background: #fef2f2; color: #dc2626; }
.role-MANAGER { background: #eff6ff; color: #2563eb; }
.role-ANALYST { background: #f0fdf4; color: #15803d; }
.role-VIEWER,
.role-USER { background: #f3f4f6; color: #4b5563; }

.sys-admin-pill {
  font-size: 11.5px;
  color: var(--text-muted);
  background: var(--bg-subtle);
  border: 1px solid var(--border-subtle);
  padding: 1px 7px;
  border-radius: 4px;
}
</style> 