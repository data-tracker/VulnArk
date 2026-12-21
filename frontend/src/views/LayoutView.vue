<template>
  <div class="plane-shell">
    <!-- Plane 风格极简左侧栏 -->
    <aside :class="['plane-sidebar', { collapsed }]">
      <!-- 顶部工作区标识 + 折叠按钮 -->
      <div class="sidebar-header">
        <div class="workspace-brand" @click="router.push('/dashboard')">
          <div class="brand-mark">V</div>
          <template v-if="!collapsed">
            <span class="brand-name">VulnArk</span>
            <span class="brand-pill">PSIRT</span>
          </template>
        </div>
        <button
          class="collapse-btn"
          :title="collapsed ? '展开侧栏' : '收起侧栏'"
          @click="collapsed = !collapsed"
        >
          <icon-menu-unfold v-if="collapsed" />
          <icon-menu-fold v-else />
        </button>
      </div>

      <!-- 快捷搜索触发器 (Ctrl+K / Cmd+K) -->
      <div class="sidebar-search-wrap">
        <button class="sidebar-search-btn" @click="openCmdPalette" :title="collapsed ? '快捷搜索 CVE (Ctrl+K)' : ''">
          <icon-search class="search-ic" />
          <template v-if="!collapsed">
            <span class="search-placeholder">搜索 CVE / 漏洞...</span>
            <kbd class="kbd-hint">Ctrl K</kbd>
          </template>
        </button>
      </div>

      <!-- 主导航 -->
      <nav class="sidebar-nav">
        <div v-if="!collapsed" class="nav-section-label">工作台</div>
        <button
          v-for="item in primaryNav"
          :key="item.path"
          :class="['nav-item', { active: isNavActive(item.path) }]"
          :title="collapsed ? item.label : ''"
          @click="router.push(item.path)"
        >
          <component :is="item.icon" class="nav-icon" />
          <span v-if="!collapsed" class="nav-label">{{ item.label }}</span>
        </button>

        <!-- 资产快捷入口（Plane Projects 风格） -->
        <template v-if="!collapsed && quickAssets.length > 0">
          <div class="nav-section-label" style="margin-top: 14px;">
            <span>资产视图</span>
            <span class="nav-section-count">{{ quickAssets.length }}</span>
          </div>
          <div class="quick-assets-list">
            <button
              v-for="asset in quickAssets"
              :key="asset.id"
              :class="['nav-item asset-nav-item', { active: isAssetActive(asset.id) }]"
              @click="goToAssetVulns(asset.id)"
            >
              <span class="asset-dot" :style="{ background: assetDotColor(asset.importance) }"></span>
              <span class="nav-label asset-name-ellipsis">{{ asset.name }}</span>
              <span v-if="asset.vulnerabilityCount" class="asset-count tabular-nums">
                {{ asset.vulnerabilityCount }}
              </span>
            </button>
          </div>
        </template>

        <div v-if="!collapsed" class="nav-section-label" style="margin-top: 14px;">管理与文档</div>
        <button
          v-for="item in secondaryNav"
          :key="item.path"
          :class="['nav-item', { active: isNavActive(item.path) }]"
          :title="collapsed ? item.label : ''"
          @click="router.push(item.path)"
        >
          <component :is="item.icon" class="nav-icon" />
          <span v-if="!collapsed" class="nav-label">{{ item.label }}</span>
        </button>
      </nav>

      <!-- 底部用户卡片 -->
      <div class="sidebar-footer">
        <a-dropdown position="tl" trigger="click">
          <button class="user-card-btn">
            <div class="user-avatar-sm">
              {{ (authStore.user?.fullName || authStore.user?.username || 'U').charAt(0).toUpperCase() }}
            </div>
            <div v-if="!collapsed" class="user-meta">
              <div class="user-display-name">{{ authStore.user?.fullName || authStore.user?.username }}</div>
              <div class="user-role-text">{{ roleLabel(authStore.user?.role) }}</div>
            </div>
          </button>
          <template #content>
            <a-doption @click="router.push('/settings')">
              <template #icon><icon-settings /></template>
              个人与系统设置
            </a-doption>
            <a-doption @click="handleLogout">
              <template #icon><icon-poweroff /></template>
              退出登录
            </a-doption>
          </template>
        </a-dropdown>
      </div>
    </aside>

    <!-- 主内容区 -->
    <div class="plane-main">
      <!-- 紧凑 48px 顶栏 -->
      <header class="plane-topbar">
        <div class="topbar-left">
          <span class="topbar-crumb-root">VulnArk</span>
          <span class="topbar-sep">/</span>
          <span class="topbar-title">{{ currentPageTitle }}</span>
          <span v-if="activeAssetLabel" class="topbar-asset-chip">
            {{ activeAssetLabel }}
          </span>
        </div>
      </header>

      <!-- 路由视图 -->
      <main class="plane-content">
        <router-view />
      </main>
    </div>

    <!-- 全局 Ctrl+K 命令搜索面板 -->
    <a-modal
      v-model:visible="cmdVisible"
      :footer="false"
      :closable="false"
      width="580px"
      modal-class="plane-cmd-modal"
      @close="cmdQuery = ''"
    >
      <div class="cmd-wrap">
        <div class="cmd-input-row">
          <icon-search class="cmd-search-icon" />
          <input
            ref="cmdInputRef"
            v-model="cmdQuery"
            class="cmd-input"
            placeholder="输入 CVE 编号、组件名或漏洞标题快速跳转..."
            @keydown.down.prevent="moveCmdCursor(1)"
            @keydown.up.prevent="moveCmdCursor(-1)"
            @keydown.enter.prevent="selectActiveCmd"
            @keydown.esc="cmdVisible = false"
          />
          <kbd class="kbd-hint">ESC</kbd>
        </div>

        <div class="cmd-results">
          <div v-if="cmdLoading" class="cmd-empty">搜索中...</div>
          <template v-else-if="cmdResults.length > 0">
            <div class="cmd-group-title">匹配漏洞（回车直达详情抽屉）</div>
            <button
              v-for="(item, idx) in cmdResults"
              :key="item.id"
              :class="['cmd-item', { active: idx === cmdCursor }]"
              @mouseenter="cmdCursor = idx"
              @click="openVulnFromCmd(item)"
            >
              <span :class="['plane-dot', `dot-${item.severity}`]"></span>
              <span class="cmd-item-title">{{ item.title }}</span>
              <span v-if="item.assetId && assetNameMap[item.assetId]" class="cmd-item-asset">
                {{ assetNameMap[item.assetId] }}
              </span>
              <span :class="['plane-badge', `vs-${item.verificationStatus || 'NONE'}`]">
                {{ verificationLabel(item.verificationStatus) }}
              </span>
            </button>
          </template>
          <div v-else-if="cmdQuery.trim()" class="cmd-empty">
            未找到包含 “{{ cmdQuery.trim() }}” 的漏洞
          </div>
          <div v-else class="cmd-hints">
            <div class="cmd-group-title">快捷跳转</div>
            <button class="cmd-item" @click="goCmdRoute('/vulnerabilities')">
              <icon-bug class="cmd-nav-ic" />
              <span class="cmd-item-title">漏洞管理工作台</span>
            </button>
            <button class="cmd-item" @click="goCmdRoute('/assets')">
              <icon-desktop class="cmd-nav-ic" />
              <span class="cmd-item-title">资产管理</span>
            </button>
            <button class="cmd-item" @click="goCmdRoute('/dashboard')">
              <icon-dashboard class="cmd-nav-ic" />
              <span class="cmd-item-title">安全仪表板</span>
            </button>
          </div>
        </div>
      </div>
    </a-modal>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import {
  IconDashboard,
  IconDesktop,
  IconBug,
  IconUser,
  IconSettings,
  IconQuestionCircleFill,
  IconPoweroff,
  IconSearch,
  IconMenuFold,
  IconMenuUnfold
} from '@arco-design/web-vue/es/icon'
import { useAuthStore } from '@/stores/auth'
import { assetApi, type Asset } from '@/api/asset'
import { vulnerabilityApi, type Vulnerability } from '@/api/vulnerability'

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()

const collapsed = ref(false)
const isAdmin = computed(() => authStore.user?.role === 'ADMIN')
const currentPageTitle = computed(() => (route.meta?.title as string) || '首页')

const primaryNav = [
  { path: '/dashboard', label: '仪表板', icon: IconDashboard },
  { path: '/vulnerabilities', label: '漏洞管理', icon: IconBug },
  { path: '/assets', label: '资产管理', icon: IconDesktop }
]

const secondaryNav = computed(() => {
  const list = [
    { path: '/settings', label: '系统设置', icon: IconSettings },
    { path: '/help', label: '帮助中心', icon: IconQuestionCircleFill }
  ]
  if (isAdmin.value) {
    list.unshift({ path: '/users', label: '用户管理', icon: IconUser })
  }
  return list
})

// 侧栏资产快捷入口
const quickAssets = ref<Asset[]>([])
const assetNameMap = computed<Record<number, string>>(() => {
  const m: Record<number, string> = {}
  quickAssets.value.forEach(a => {
    if (a.id) m[a.id] = a.name
  })
  return m
})

const activeAssetLabel = computed(() => {
  if (route.path !== '/vulnerabilities' || !route.query.assetId) return ''
  const id = Number(route.query.assetId)
  return assetNameMap.value[id] || ''
})

const isNavActive = (path: string) => {
  if (path === '/vulnerabilities' && route.path === '/vulnerabilities' && route.query.assetId) {
    return false
  }
  return route.path === path
}

const isAssetActive = (assetId?: number) => {
  if (!assetId) return false
  return route.path === '/vulnerabilities' && Number(route.query.assetId) === assetId
}

const goToAssetVulns = (assetId?: number) => {
  if (!assetId) return
  router.push({ path: '/vulnerabilities', query: { assetId: String(assetId) } })
}

const assetDotColor = (imp?: string) => {
  switch (imp) {
    case 'CRITICAL': return '#dc2626'
    case 'HIGH': return '#f59e0b'
    case 'MEDIUM': return '#3b82f6'
    default: return '#94a3b8'
  }
}

const roleLabel = (role?: string) => {
  const map: Record<string, string> = {
    ADMIN: '管理员',
    MANAGER: '安全经理',
    ANALYST: '安全分析员',
    VIEWER: '只读访客'
  }
  return map[role || ''] || role || ''
}

const loadQuickAssets = async () => {
  try {
    const list = await assetApi.getAllAssets()
    quickAssets.value = (list || [])
      .filter(a => a.status !== 'DECOMMISSIONED')
      .sort((a, b) => (b.vulnerabilityCount || 0) - (a.vulnerabilityCount || 0))
      .slice(0, 8)
  } catch {
    // 忽略静默失败
  }
}

// ===== Ctrl+K / Cmd+K 全局命令搜索 =====
const cmdVisible = ref(false)
const cmdQuery = ref('')
const cmdLoading = ref(false)
const cmdResults = ref<Vulnerability[]>([])
const cmdCursor = ref(0)
const cmdInputRef = ref<HTMLInputElement | null>(null)
let cmdTimer: number | undefined

const openCmdPalette = () => {
  cmdVisible.value = true
  cmdCursor.value = 0
  nextTick(() => cmdInputRef.value?.focus())
}

watch(cmdQuery, (val) => {
  window.clearTimeout(cmdTimer)
  const q = val.trim()
  if (!q) {
    cmdResults.value = []
    cmdLoading.value = false
    return
  }
  cmdLoading.value = true
  cmdTimer = window.setTimeout(async () => {
    try {
      const res = await vulnerabilityApi.getVulnerabilities({ keyword: q, page: 0, size: 8 })
      cmdResults.value = res.content || []
      cmdCursor.value = 0
    } catch {
      cmdResults.value = []
    } finally {
      cmdLoading.value = false
    }
  }, 220)
})

const moveCmdCursor = (delta: number) => {
  if (!cmdResults.value.length) return
  cmdCursor.value = (cmdCursor.value + delta + cmdResults.value.length) % cmdResults.value.length
}

const selectActiveCmd = () => {
  const target = cmdResults.value[cmdCursor.value]
  if (target) openVulnFromCmd(target)
}

const openVulnFromCmd = (v: Vulnerability) => {
  cmdVisible.value = false
  router.push({ path: '/vulnerabilities', query: { vulnId: String(v.id) } })
}

const goCmdRoute = (path: string) => {
  cmdVisible.value = false
  router.push(path)
}

const verificationLabel = (vs?: string) => {
  const m: Record<string, string> = { AFFECTED: '受影响', NOT_AFFECTED: '不受影响', FALSE_POSITIVE: '误报' }
  return vs ? (m[vs] || vs) : '未分析'
}

const onGlobalKeydown = (e: KeyboardEvent) => {
  if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    if (cmdVisible.value) {
      cmdVisible.value = false
    } else {
      openCmdPalette()
    }
  }
}

const handleLogout = () => {
  authStore.logout()
  Message.success('退出登录成功')
  router.push('/login')
}

onMounted(() => {
  document.documentElement.setAttribute('data-theme', 'light')
  window.addEventListener('keydown', onGlobalKeydown)
  loadQuickAssets()
})

onUnmounted(() => {
  window.removeEventListener('keydown', onGlobalKeydown)
  window.clearTimeout(cmdTimer)
})
</script>

<style scoped>
.plane-shell {
  display: flex;
  min-height: 100vh;
  background: var(--bg-canvas);
}

/* ===== 左侧边栏 ===== */
.plane-sidebar {
  width: 228px;
  flex-shrink: 0;
  background: var(--bg-sidebar);
  border-right: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  height: 100vh;
  position: sticky;
  top: 0;
  transition: width var(--transition-normal);
  user-select: none;
}
.plane-sidebar.collapsed {
  width: 60px;
}

.sidebar-header {
  height: 48px;
  padding: 0 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid var(--border-subtle);
}
.workspace-brand {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  overflow: hidden;
}
.brand-mark {
  width: 26px;
  height: 26px;
  border-radius: 6px;
  background: linear-gradient(135deg, #1d4ed8, #3b82f6);
  color: #ffffff;
  font-weight: 700;
  font-size: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.brand-name {
  font-size: 14.5px;
  font-weight: 700;
  color: var(--text-primary);
  letter-spacing: -0.02em;
}
.brand-pill {
  font-size: 10px;
  font-weight: 600;
  color: var(--primary-700);
  background: var(--primary-50);
  border: 1px solid var(--primary-200);
  padding: 0 5px;
  border-radius: 4px;
  line-height: 16px;
}

.collapse-btn {
  width: 26px;
  height: 26px;
  border: none;
  background: transparent;
  color: var(--text-muted);
  border-radius: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: var(--transition-fast);
}
.collapse-btn:hover {
  background: #e9ecf0;
  color: var(--text-primary);
}

/* 侧栏搜索按钮 */
.sidebar-search-wrap {
  padding: 10px 10px 4px;
}
.sidebar-search-btn {
  width: 100%;
  height: 32px;
  padding: 0 9px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 6px;
  display: flex;
  align-items: center;
  gap: 7px;
  color: var(--text-muted);
  font-size: 12.5px;
  cursor: pointer;
  transition: var(--transition-fast);
}
.plane-sidebar.collapsed .sidebar-search-btn {
  justify-content: center;
  padding: 0;
}
.sidebar-search-btn:hover {
  border-color: var(--border-hover);
  color: var(--text-secondary);
}
.search-placeholder {
  flex: 1;
  text-align: left;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.kbd-hint {
  font-family: var(--font-mono);
  font-size: 10.5px;
  color: var(--text-muted);
  background: var(--bg-subtle);
  border: 1px solid var(--border);
  border-radius: 4px;
  padding: 0 5px;
  line-height: 18px;
}

/* 导航分组与项 */
.sidebar-nav {
  flex: 1;
  overflow-y: auto;
  padding: 10px 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.nav-section-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 10px 4px;
  font-size: 11px;
  font-weight: 600;
  color: var(--text-muted);
  letter-spacing: 0.03em;
}
.nav-section-count {
  font-weight: 500;
  font-size: 11px;
  color: #9ca3af;
}
.nav-item {
  width: 100%;
  height: 33px;
  padding: 0 10px;
  border: 1px solid transparent;
  background: transparent;
  border-radius: 6px;
  display: flex;
  align-items: center;
  gap: 9px;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: var(--transition-fast);
  text-align: left;
}
.plane-sidebar.collapsed .nav-item {
  justify-content: center;
  padding: 0;
}
.nav-item:hover {
  background: #eceff3;
  color: var(--text-primary);
}
.nav-item.active {
  background: var(--surface);
  color: var(--text-primary);
  border-color: var(--border);
  box-shadow: var(--shadow-xs);
  font-weight: 600;
}
.nav-icon {
  font-size: 15px;
  flex-shrink: 0;
  color: var(--text-muted);
}
.nav-item.active .nav-icon {
  color: var(--primary-600);
}
.nav-label {
  flex: 1;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.quick-assets-list {
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.asset-nav-item {
  height: 30px;
  font-size: 12.5px;
  font-weight: 450;
}
.asset-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
}
.asset-count {
  font-size: 11px;
  color: var(--text-muted);
  background: #eceef2;
  padding: 0 6px;
  border-radius: 999px;
  line-height: 17px;
}
.asset-nav-item.active .asset-count {
  background: var(--primary-50);
  color: var(--primary-700);
}

/* 底部用户区 */
.sidebar-footer {
  padding: 8px;
  border-top: 1px solid var(--border-subtle);
}
.user-card-btn {
  width: 100%;
  padding: 6px 8px;
  border: 1px solid transparent;
  background: transparent;
  border-radius: 7px;
  display: flex;
  align-items: center;
  gap: 9px;
  cursor: pointer;
  transition: var(--transition-fast);
  text-align: left;
}
.plane-sidebar.collapsed .user-card-btn {
  justify-content: center;
  padding: 6px 0;
}
.user-card-btn:hover {
  background: #eceff3;
}
.user-avatar-sm {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: linear-gradient(135deg, #2563eb, #4f46e5);
  color: #ffffff;
  font-size: 12px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.user-meta {
  min-width: 0;
  flex: 1;
}
.user-display-name {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  line-height: 1.25;
}
.user-role-text {
  font-size: 11px;
  color: var(--text-muted);
  line-height: 1.25;
}

/* ===== 主区域与顶栏 ===== */
.plane-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.plane-topbar {
  height: 48px;
  padding: 0 20px;
  background: var(--surface);
  border-bottom: 1px solid var(--border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  position: sticky;
  top: 0;
  z-index: 20;
}
.topbar-left {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
}
.topbar-crumb-root {
  color: var(--text-muted);
  font-weight: 500;
}
.topbar-sep {
  color: #d1d5db;
}
.topbar-title {
  color: var(--text-primary);
  font-weight: 600;
}
.topbar-asset-chip {
  font-size: 12px;
  font-weight: 500;
  color: var(--primary-700);
  background: var(--primary-50);
  border: 1px solid var(--primary-200);
  padding: 1px 8px;
  border-radius: 999px;
}

.topbar-cmd-pill {
  height: 30px;
  padding: 0 10px;
  border: 1px solid var(--border);
  background: var(--bg-canvas);
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  color: var(--text-muted);
  cursor: pointer;
  transition: var(--transition-fast);
}
.topbar-cmd-pill:hover {
  border-color: var(--border-hover);
  color: var(--text-primary);
  background: var(--surface);
}
.topbar-cmd-pill kbd {
  font-family: var(--font-mono);
  font-size: 10.5px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 4px;
  padding: 0 4px;
}

.plane-content {
  flex: 1;
  min-width: 0;
  padding: 16px 20px 24px;
}

/* ===== Ctrl+K 命令面板 ===== */
.cmd-wrap {
  margin: -16px -20px;
}
.cmd-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--border);
}
.cmd-search-icon {
  font-size: 16px;
  color: var(--text-muted);
}
.cmd-input {
  flex: 1;
  border: none;
  outline: none;
  font-size: 14px;
  color: var(--text-primary);
  background: transparent;
}
.cmd-results {
  max-height: 360px;
  overflow-y: auto;
  padding: 8px;
}
.cmd-group-title {
  font-size: 11px;
  font-weight: 600;
  color: var(--text-muted);
  padding: 4px 10px 6px;
}
.cmd-item {
  width: 100%;
  padding: 8px 10px;
  border: none;
  background: transparent;
  border-radius: 6px;
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  text-align: left;
  transition: var(--transition-fast);
}
.cmd-item:hover,
.cmd-item.active {
  background: var(--bg-subtle);
}
.cmd-item-title {
  flex: 1;
  font-size: 13px;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cmd-item-asset {
  font-size: 11.5px;
  color: var(--text-muted);
  background: #eceef2;
  padding: 1px 6px;
  border-radius: 4px;
  flex-shrink: 0;
}
.cmd-nav-ic {
  color: var(--text-muted);
  font-size: 14px;
}
.cmd-empty {
  padding: 28px 16px;
  text-align: center;
  color: var(--text-muted);
  font-size: 13px;
}
.dot-EMERGENCY { background: var(--sev-emergency); }
.dot-CRITICAL { background: var(--sev-critical); }
.dot-HIGH { background: var(--sev-high); }
.dot-MEDIUM { background: var(--sev-medium); }
.dot-LOW { background: var(--sev-low); }
</style>
