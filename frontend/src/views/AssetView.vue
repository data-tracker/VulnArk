<template>
  <div class="asset-view">
    <div class="plane-page-shell">
      <!-- 1. Plane 风格顶部标题与主操作栏 -->
      <div class="plane-page-header">
        <div class="header-title-group">
          <h2 class="page-title">资产管理</h2>
          <span class="total-pill tabular-nums">{{ pagination.total.toLocaleString() }} 个</span>
        </div>
        <div class="header-actions">
          <a-button size="small" @click="handleExport">
            <template #icon><icon-export /></template>
            导出
          </a-button>
          <a-button v-if="canWrite" type="primary" size="small" @click="handleAdd">
            <template #icon><icon-plus /></template>
            新增资产
          </a-button>
        </div>
      </div>

      <!-- 2. Plane 风格快捷视图标签 -->
      <div class="quick-views-bar">
        <button
          v-for="tab in ASSET_QUICK_VIEWS"
          :key="tab.key"
          :class="['qv-tab', { active: activeQuickView === tab.key }]"
          @click="applyAssetQuickView(tab.key)"
        >
          <span v-if="tab.dot" class="qv-dot" :style="{ background: tab.dot }"></span>
          <span>{{ tab.label }}</span>
        </button>
      </div>

      <!-- 3. 紧凑单行搜索 + 筛选控制栏 -->
      <div class="plane-toolbar">
        <div class="toolbar-left">
          <a-input
            v-model="searchForm.name"
            class="toolbar-search-input"
            size="small"
            placeholder="搜索资产名称，回车查询..."
            allow-clear
            @press-enter="handleSearch"
            @clear="handleSearch"
          >
            <template #prefix><icon-search /></template>
          </a-input>

          <a-button
            size="small"
            :class="['filter-toggle-btn', { active: filtersExpanded || assetFilterChips.length > 0 }]"
            @click="filtersExpanded = !filtersExpanded"
          >
            <template #icon><icon-filter /></template>
            筛选
            <span v-if="assetFilterChips.length > 0" class="filter-count-badge tabular-nums">
              {{ assetFilterChips.length }}
            </span>
          </a-button>

          <a-button v-if="assetFilterChips.length > 0 || searchForm.name" size="small" type="text" @click="handleReset">
            <template #icon><icon-refresh /></template>
            重置
          </a-button>
        </div>
        <div class="toolbar-right">
          <a-button size="small" @click="handleSearch">查询</a-button>
        </div>
      </div>

      <!-- 4. 已激活筛选条件胶囊条 -->
      <div v-if="assetFilterChips.length > 0" class="active-chips-bar">
        <span class="chips-label">已筛选：</span>
        <span v-for="chip in assetFilterChips" :key="chip.key" class="filter-chip">
          <span class="chip-field">{{ chip.label }}</span>
          <span class="chip-val">{{ chip.valueText }}</span>
          <button class="chip-close" title="移除条件" @click="removeAssetFilterChip(chip.key)">×</button>
        </span>
        <button class="chips-clear-all" @click="handleReset">清空全部</button>
      </div>

      <!-- 5. 折叠展开的筛选网格 -->
      <div v-show="filtersExpanded" class="plane-filter-panel">
        <a-row :gutter="[10, 10]">
          <a-col :xs="12" :sm="8" :md="6" :lg="5">
            <a-select v-model="searchForm.type" size="small" placeholder="资产类型" allow-clear @change="onAssetFilterChange">
              <a-option value="SERVER">服务器</a-option>
              <a-option value="WORKSTATION">工作站</a-option>
              <a-option value="NETWORK_DEVICE">网络设备</a-option>
              <a-option value="DATABASE">数据库</a-option>
              <a-option value="WEB_APPLICATION">Web应用</a-option>
              <a-option value="MOBILE_APPLICATION">移动应用</a-option>
              <a-option value="IOT_DEVICE">物联网设备</a-option>
              <a-option value="CLOUD_SERVICE">云服务</a-option>
              <a-option value="OTHER">其他</a-option>
            </a-select>
          </a-col>
          <a-col :xs="12" :sm="8" :md="6" :lg="5">
            <a-select v-model="searchForm.status" size="small" placeholder="状态" allow-clear @change="onAssetFilterChange">
              <a-option value="ACTIVE">活跃</a-option>
              <a-option value="INACTIVE">非活跃</a-option>
              <a-option value="MAINTENANCE">维护中</a-option>
              <a-option value="DECOMMISSIONED">已退役</a-option>
            </a-select>
          </a-col>
          <a-col :xs="12" :sm="8" :md="6" :lg="5">
            <a-select v-model="searchForm.importance" size="small" placeholder="重要性" allow-clear @change="onAssetFilterChange">
              <a-option value="LOW">低</a-option>
              <a-option value="MEDIUM">中</a-option>
              <a-option value="HIGH">高</a-option>
              <a-option value="CRITICAL">关键</a-option>
            </a-select>
          </a-col>
        </a-row>
      </div>

      <!-- 6. 选中行时的浮动批量操作条 -->
      <div v-if="isAdmin && selectedRowKeys.length > 0" class="batch-action-bar">
        <span class="batch-count">已选 <b class="tabular-nums">{{ selectedRowKeys.length }}</b> 项</span>
        <a-space size="small">
          <a-button size="mini" status="danger" @click="handleBatchDelete">
            <template #icon><icon-delete /></template>
            批量删除
          </a-button>
          <a-button size="mini" type="text" @click="selectedRowKeys = []">取消选择</a-button>
        </a-space>
      </div>

      <!-- 7. Plane 风格数据表格 -->
      <div class="plane-table-wrap">
        <a-table
          :columns="columns"
          :data="assets"
          :bordered="false"
          :pagination="pagination"
          :loading="loading"
          v-model:selectedKeys="selectedRowKeys"
          :row-selection="isAdmin ? { type: 'checkbox', showCheckedAll: true } : undefined"
          :scroll="{ x: 'max-content' }"
          row-key="id"
          size="medium"
          @selection-change="onSelectionChange"
          @page-change="onPageChange"
          @page-size-change="onPageSizeChange"
        >
          <template #name="{ record }">
            <span class="asset-name-link" @click="handleView(record)">{{ record.name }}</span>
          </template>
          <template #type="{ record }">
            <span class="asset-type-pill">{{ getTypeText(record.type) }}</span>
          </template>
          <template #status="{ record }">
            <span :class="['plane-badge', `ast-${record.status}`]">
              <span class="plane-dot"></span>
              {{ getStatusText(record.status) }}
            </span>
          </template>
          <template #importance="{ record }">
            <span :class="['plane-badge', `imp-${record.importance}`]">
              <span class="plane-dot"></span>
              {{ getImportanceText(record.importance) }}
            </span>
          </template>
          <template #owner="{ record }">
            <div v-if="record.ownerId" class="owner-cell">
              <span class="mini-avatar">{{ getUserName(record.ownerId).charAt(0).toUpperCase() }}</span>
              <span>{{ getUserName(record.ownerId) }}</span>
            </div>
            <span v-else class="unassigned-text">未分配</span>
          </template>
          <template #vulnerabilityCount="{ record }">
            <span v-if="!record.vulnerabilityCount || record.vulnerabilityCount === 0" class="vuln-zero tabular-nums">
              0
            </span>
            <button v-else class="vuln-count-link tabular-nums" @click="handleViewVulnerabilities(record)">
              {{ record.vulnerabilityCount.toLocaleString() }}
            </button>
          </template>
          <template #operations="{ record }">
            <a-space :size="2">
              <a-button type="text" size="mini" @click="handleView(record)">详情</a-button>
              <a-button v-if="canWrite" type="text" size="mini" @click="handleEdit(record)">编辑</a-button>
              <a-button v-if="isAdmin" type="text" size="mini" status="danger" @click="handleDelete(record)">删除</a-button>
            </a-space>
          </template>
        </a-table>
      </div>
    </div>

    <!-- Plane 风格右侧分组抽屉：新增/编辑资产 -->
    <a-drawer
      v-model:visible="modalVisible"
      :width="580"
      placement="right"
      :unmount-on-close="false"
      class="plane-asset-drawer"
      @cancel="handleCancel"
    >
      <template #title>
        <div class="drawer-header-bar">
          <div class="drawer-title-left">
            <span class="drawer-mode-chip">{{ editingAsset ? '编辑资产' : '新增资产' }}</span>
            <span class="drawer-title-text">{{ formData.name || (editingAsset ? '未命名资产' : '录入纳管资产') }}</span>
          </div>
          <span v-if="formData.importance" :class="['plane-badge', `imp-${formData.importance}`]">
            <span class="plane-dot"></span>{{ getImportanceText(formData.importance) }}
          </span>
        </div>
      </template>

      <div class="asset-form-scroll">
        <a-form :model="formData" :rules="rules" ref="formRef" layout="vertical">
          <!-- 分组 1：基础标识 -->
          <section class="form-group-card">
            <div class="form-group-title">基础标识</div>
            <a-row :gutter="12">
              <a-col :span="14">
                <a-form-item label="资产名称" field="name" required>
                  <a-input v-model="formData.name" placeholder="例如：DAP855 / AP-11BE" />
                </a-form-item>
              </a-col>
              <a-col :span="10">
                <a-form-item label="资产类型" field="type" required>
                  <a-select v-model="formData.type" placeholder="请选择类型">
                    <a-option value="SERVER">服务器</a-option>
                    <a-option value="WORKSTATION">工作站</a-option>
                    <a-option value="NETWORK_DEVICE">网络设备</a-option>
                    <a-option value="DATABASE">数据库</a-option>
                    <a-option value="WEB_APPLICATION">Web应用</a-option>
                    <a-option value="MOBILE_APPLICATION">移动应用</a-option>
                    <a-option value="IOT_DEVICE">物联网设备</a-option>
                    <a-option value="CLOUD_SERVICE">云服务</a-option>
                    <a-option value="OTHER">其他</a-option>
                  </a-select>
                </a-form-item>
              </a-col>
            </a-row>
            <a-row :gutter="12">
              <a-col :span="editingAsset ? 8 : 12">
                <a-form-item label="重要性" field="importance" style="margin-bottom: 0">
                  <a-select v-model="formData.importance" placeholder="重要性">
                    <a-option value="LOW">低</a-option>
                    <a-option value="MEDIUM">中</a-option>
                    <a-option value="HIGH">高</a-option>
                    <a-option value="CRITICAL">关键</a-option>
                  </a-select>
                </a-form-item>
              </a-col>
              <a-col v-if="editingAsset" :span="8">
                <a-form-item label="状态" field="status" style="margin-bottom: 0">
                  <a-select v-model="formData.status">
                    <a-option value="ACTIVE">活跃</a-option>
                    <a-option value="MAINTENANCE">维护中</a-option>
                    <a-option value="INACTIVE">非活跃</a-option>
                    <a-option value="DECOMMISSIONED">已退役</a-option>
                  </a-select>
                </a-form-item>
              </a-col>
              <a-col :span="editingAsset ? 8 : 12">
                <a-form-item label="负责人" field="ownerId" style="margin-bottom: 0">
                  <a-select v-model="formData.ownerId" placeholder="未分配" allow-clear>
                    <a-option v-for="option in userOptions" :key="option.value" :value="option.value">
                      {{ option.label }}
                    </a-option>
                  </a-select>
                </a-form-item>
              </a-col>
            </a-row>
          </section>

          <!-- 分组 2：网络与系统 -->
          <section class="form-group-card">
            <div class="form-group-title">网络与系统</div>
            <a-row :gutter="12">
              <a-col :span="12">
                <a-form-item label="IP 地址" field="ipAddress" required>
                  <a-input v-model="formData.ipAddress" placeholder="例如：192.168.20.100" />
                </a-form-item>
              </a-col>
              <a-col :span="12">
                <a-form-item label="域名" field="domain">
                  <a-input v-model="formData.domain" placeholder="可选" />
                </a-form-item>
              </a-col>
            </a-row>
            <a-row :gutter="12">
              <a-col :span="8">
                <a-form-item label="端口" field="port">
                  <a-input-number v-model="formData.port" placeholder="1-65535" :min="1" :max="65535" style="width: 100%" />
                </a-form-item>
              </a-col>
              <a-col :span="8">
                <a-form-item label="协议" field="protocol">
                  <a-input v-model="formData.protocol" placeholder="如 HTTPS / SSH" />
                </a-form-item>
              </a-col>
              <a-col :span="8">
                <a-form-item label="服务" field="service">
                  <a-input v-model="formData.service" placeholder="可选" />
                </a-form-item>
              </a-col>
            </a-row>
            <a-row :gutter="12">
              <a-col :span="12">
                <a-form-item label="操作系统" field="operatingSystem" style="margin-bottom: 0">
                  <a-input v-model="formData.operatingSystem" placeholder="如 OpenWrt / Linux 5.4" />
                </a-form-item>
              </a-col>
              <a-col :span="12">
                <a-form-item label="固件 / 软件版本" field="version" style="margin-bottom: 0">
                  <a-input v-model="formData.version" placeholder="如 5.0.6" />
                </a-form-item>
              </a-col>
            </a-row>
          </section>

          <!-- 分组 3：归属与说明 -->
          <section class="form-group-card">
            <div class="form-group-title">归属与说明</div>
            <a-row :gutter="12">
              <a-col :span="12">
                <a-form-item label="供应商" field="vendor">
                  <a-input v-model="formData.vendor" placeholder="可选" />
                </a-form-item>
              </a-col>
              <a-col :span="12">
                <a-form-item label="物理位置" field="location">
                  <a-input v-model="formData.location" placeholder="可选" />
                </a-form-item>
              </a-col>
            </a-row>
            <a-form-item label="标签" field="tags">
              <a-input v-model="formData.tags" placeholder="多个标签用英文逗号分隔，如 WiFi7, Industrial" />
            </a-form-item>
            <a-form-item label="描述" field="description">
              <a-textarea v-model="formData.description" placeholder="产品定位、固件分支或安全边界说明" :auto-size="{ minRows: 3, maxRows: 8 }" />
            </a-form-item>
            <a-form-item label="备注" field="notes" style="margin-bottom: 0">
              <a-textarea v-model="formData.notes" placeholder="补充备注信息" :auto-size="{ minRows: 2, maxRows: 6 }" />
            </a-form-item>
          </section>
        </a-form>
      </div>

      <template #footer>
        <div class="drawer-form-footer">
          <span class="footer-hint">带 * 为必填项</span>
          <a-space size="small">
            <a-button size="small" @click="handleCancel">取消</a-button>
            <a-button type="primary" size="small" :loading="savingForm" @click="handleSave">
              {{ editingAsset ? '保存修改' : '创建资产' }}
            </a-button>
          </a-space>
        </div>
      </template>
    </a-drawer>

    <!-- Plane 风格右侧双栏抽屉：资产详情（含产品安全分析画像） -->
    <a-drawer
      v-model:visible="viewModalVisible"
      :width="assetDetailDrawerWidth"
      placement="right"
      :footer="false"
      :unmount-on-close="false"
      class="plane-asset-drawer"
    >
      <template #title>
        <div v-if="viewingAsset" class="drawer-header-bar">
          <div class="drawer-title-left">
            <span class="drawer-title-text">{{ viewingAsset.name }}</span>
            <span class="asset-type-pill">{{ getTypeText(viewingAsset.type) }}</span>
            <span :class="['plane-badge', `ast-${viewingAsset.status}`]">
              <span class="plane-dot"></span>{{ getStatusText(viewingAsset.status) }}
            </span>
          </div>
          <div class="drawer-title-actions">
            <a-button
              v-if="viewingAsset.vulnerabilityCount && viewingAsset.vulnerabilityCount > 0"
              size="mini"
              @click="handleViewVulnerabilities(viewingAsset)"
            >
              <template #icon><icon-eye /></template>
              查看全部漏洞
            </a-button>
            <a-button v-if="canWrite" type="primary" size="mini" @click="handleEditFromView">
              <template #icon><icon-edit /></template>
              编辑资产
            </a-button>
          </div>
        </div>
      </template>

      <div v-if="viewingAsset" class="drawer-split-body">
        <!-- 左侧主区：安全态势画像 + 描述 + 备注 + 标签 -->
        <div class="drawer-main-col">
          <!-- 产品安全分析概览卡 -->
          <section class="drawer-section asset-security-card">
            <div class="section-head">
              <h4>漏洞与分析进展（紧急 + 严重）</h4>
              <span v-if="viewingAssetProgress" class="sec-rate-pill tabular-nums" :class="{ full: viewingAssetProgress.rate === 100 }">
                分析率 {{ viewingAssetProgress.rate }}%
              </span>
            </div>

            <div class="asset-kpi-row tabular-nums">
              <button class="asset-kpi-item" @click="goAssetVulns(viewingAsset.id!)">
                <span class="ak-label">总漏洞数</span>
                <span class="ak-val">{{ (viewingAsset.vulnerabilityCount || 0).toLocaleString() }}</span>
              </button>
              <button
                class="asset-kpi-item"
                @click="goAssetVulns(viewingAsset.id!, { severity: 'EMERGENCY,CRITICAL', verificationStatus: 'NONE' })"
              >
                <span class="ak-label">E+C 未分析</span>
                <span class="ak-val" :class="{ danger: (viewingAssetProgress?.unanalyzed || 0) > 0, ok: viewingAssetProgress && viewingAssetProgress.unanalyzed === 0 }">
                  {{ viewingAssetProgress ? viewingAssetProgress.unanalyzed : '-' }}
                </span>
              </button>
              <button
                class="asset-kpi-item"
                @click="goAssetVulns(viewingAsset.id!, { severity: 'EMERGENCY,CRITICAL', verificationStatus: 'AFFECTED' })"
              >
                <span class="ak-label">E+C 受影响</span>
                <span class="ak-val" :class="{ warn: (viewingAssetProgress?.affected || 0) > 0 }">
                  {{ viewingAssetProgress ? viewingAssetProgress.affected : '-' }}
                </span>
              </button>
              <button
                class="asset-kpi-item"
                @click="goAssetVulns(viewingAsset.id!, { severity: 'EMERGENCY,CRITICAL' })"
              >
                <span class="ak-label">E+C 总计</span>
                <span class="ak-val">{{ viewingAssetProgress ? viewingAssetProgress.ecTotal : '-' }}</span>
              </button>
            </div>

            <div v-if="viewingAssetProgress" class="asset-progress-bar-wrap">
              <div class="asset-progress-track">
                <div
                  class="asset-progress-fill"
                  :class="{ full: viewingAssetProgress.rate === 100 }"
                  :style="{ width: viewingAssetProgress.rate + '%' }"
                ></div>
              </div>
              <div class="asset-progress-legend tabular-nums">
                <span>已分析 {{ viewingAssetProgress.analyzed }}</span>
                <span>不受影响 {{ viewingAssetProgress.notAffected }}</span>
                <span>误报 {{ viewingAssetProgress.falsePositive }}</span>
              </div>
            </div>
          </section>

          <section class="drawer-section">
            <div class="section-head"><h4>资产描述</h4></div>
            <div class="drawer-text-box" :class="{ empty: !viewingAsset.description }">
              {{ viewingAsset.description || '暂无资产描述' }}
            </div>
          </section>

          <section class="drawer-section">
            <div class="section-head"><h4>备注</h4></div>
            <div class="drawer-text-box" :class="{ empty: !viewingAsset.notes }">
              {{ viewingAsset.notes || '暂无备注信息' }}
            </div>
          </section>

          <section class="drawer-section">
            <div class="section-head"><h4>标签</h4></div>
            <div v-if="viewingAsset.tags && viewingAsset.tags.trim()" class="asset-tags-wrap">
              <span
                v-for="tag in viewingAsset.tags.split(',').map(t => t.trim()).filter(Boolean)"
                :key="tag"
                class="asset-tag-chip"
              >
                {{ tag }}
              </span>
            </div>
            <div v-else class="drawer-text-box empty">暂无标签</div>
          </section>
        </div>

        <!-- 右侧属性栏（浅灰底：归属与系统 + 网络 + 时间） -->
        <aside class="drawer-props-col">
          <div class="props-group" style="border-top: none; padding-top: 0;">
            <div class="props-group-title">归属与系统</div>
            <div class="prop-row">
              <span class="props-label">重要性</span>
              <span :class="['plane-badge', `imp-${viewingAsset.importance}`]">
                <span class="plane-dot"></span>{{ getImportanceText(viewingAsset.importance) }}
              </span>
            </div>
            <div class="prop-row">
              <span class="props-label">负责人</span>
              <div v-if="viewingAsset.ownerId" class="owner-cell">
                <span class="mini-avatar">{{ getUserName(viewingAsset.ownerId).charAt(0).toUpperCase() }}</span>
                <span class="props-val">{{ getUserName(viewingAsset.ownerId) }}</span>
              </div>
              <span v-else class="unassigned-text">未分配</span>
            </div>
            <div class="prop-row">
              <span class="props-label">操作系统</span>
              <span class="props-val">{{ viewingAsset.operatingSystem || '-' }}</span>
            </div>
            <div class="prop-row">
              <span class="props-label">版本</span>
              <span class="props-val mono-val">{{ viewingAsset.version || '-' }}</span>
            </div>
            <div class="prop-row">
              <span class="props-label">供应商</span>
              <span class="props-val">{{ viewingAsset.vendor || '-' }}</span>
            </div>
            <div class="prop-row">
              <span class="props-label">物理位置</span>
              <span class="props-val">{{ viewingAsset.location || '-' }}</span>
            </div>
          </div>

          <div class="props-group">
            <div class="props-group-title">网络信息</div>
            <div class="prop-row">
              <span class="props-label">IP 地址</span>
              <span class="props-val mono-val tabular-nums">{{ viewingAsset.ipAddress || '-' }}</span>
            </div>
            <div class="prop-row">
              <span class="props-label">域名</span>
              <span class="props-val mono-val">{{ viewingAsset.domain || '-' }}</span>
            </div>
            <div class="prop-row">
              <span class="props-label">端口</span>
              <span class="props-val tabular-nums">{{ viewingAsset.port || '-' }}</span>
            </div>
            <div class="prop-row">
              <span class="props-label">协议</span>
              <span class="props-val">{{ viewingAsset.protocol || '-' }}</span>
            </div>
            <div class="prop-row">
              <span class="props-label">服务</span>
              <span class="props-val">{{ viewingAsset.service || '-' }}</span>
            </div>
          </div>

          <div class="props-group">
            <div class="props-group-title">时间记录</div>
            <div class="prop-row">
              <span class="props-label">创建时间</span>
              <span class="props-val tabular-nums">{{ viewingAsset.createdTime || '-' }}</span>
            </div>
            <div class="prop-row">
              <span class="props-label">更新时间</span>
              <span class="props-val tabular-nums">{{ viewingAsset.updatedTime || '-' }}</span>
            </div>
          </div>
        </aside>
      </div>
    </a-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted, computed } from 'vue'
import { useRouter } from 'vue-router'
import { Message, Modal } from '@arco-design/web-vue'
import {
  IconPlus,
  IconDelete,
  IconExport,
  IconSearch,
  IconRefresh,
  IconEdit,
  IconEye,
  IconFilter
} from '@arco-design/web-vue/es/icon'
import { assetApi, type Asset, type AssetQueryParams } from '@/api/asset'
import { getPsirtSummary, type AssetCraProgress } from '@/api/dashboard'
import { userApi, type User } from '@/api/user'
import { useAuthStore } from '@/stores/auth'

// 路由与权限
const router = useRouter()
const authStore = useAuthStore()
const isAdmin = computed(() => authStore.user?.role === 'ADMIN')
const canWrite = computed(() => ['ADMIN', 'MANAGER', 'ANALYST'].includes(authStore.user?.role || ''))

// 响应式数据
const loading = ref(false)
const assets = ref<Asset[]>([])
const users = ref<User[]>([])
const userMap = ref<Record<number, User>>({})
const selectedRowKeys = ref<number[]>([])
const modalVisible = ref(false)
const viewModalVisible = ref(false)
const editingAsset = ref<Asset | null>(null)
const viewingAsset = ref<Asset | null>(null)
const savingForm = ref(false)
const assetProgressMap = ref<Record<number, AssetCraProgress>>({})

const assetDetailDrawerWidth = computed(() => {
  if (typeof window === 'undefined') return 780
  return Math.min(820, Math.max(660, Math.round(window.innerWidth * 0.62)))
})

const viewingAssetProgress = computed<AssetCraProgress | null>(() => {
  if (!viewingAsset.value?.id) return null
  return assetProgressMap.value[viewingAsset.value.id] || null
})

const loadAssetProgressMap = async () => {
  try {
    const s = await getPsirtSummary()
    const map: Record<number, AssetCraProgress> = {}
    for (const item of s?.assetProgress || []) {
      map[item.assetId] = item
    }
    assetProgressMap.value = map
  } catch { /* ignore */ }
}

const goAssetVulns = (assetId: number, extra: Record<string, string> = {}) => {
  viewModalVisible.value = false
  router.push({
    path: '/vulnerabilities',
    query: { assetId: String(assetId), ...extra }
  })
}
const userOptions = ref<{label: string, value: number}[]>([])

// 搜索表单
const searchForm = reactive<AssetQueryParams>({
  name: '',
  type: '',
  status: '',
  importance: '',
  page: 0,
  size: 10,
  sortBy: 'createdTime',
  sortDir: 'desc'
})

// 分页信息
const pagination = reactive({
  current: 1,
  pageSize: 10,
  total: 0,
  showTotal: true,
  showPageSize: true
})

// 表单数据
const formData = reactive<Partial<Asset>>({
  name: '',
  description: '',
  type: 'SERVER',
  status: 'ACTIVE',
  ipAddress: '',
  domain: '',
  port: undefined,
  protocol: '',
  service: '',
  version: '',
  operatingSystem: '',
  importance: 'MEDIUM',
  projectId: 1,
  ownerId: null,
  location: '',
  vendor: '',
  tags: '',
  notes: ''
})

// 表单验证规则
const rules = {
  name: [{ required: true, message: '请输入资产名称' }],
  type: [{ required: true, message: '请选择资产类型' }],
  ipAddress: [
    { required: true, message: '请输入IP地址' },
    { 
      validator: (value: string, cb: any) => {
        if (!value) return cb('IP地址不能为空');
        const ipPattern = /^(?:(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\.){3}(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$/;
        if (!ipPattern.test(value)) {
          return cb('IP地址格式不正确');
        }
        return cb();
      }
    }
  ],
  port: [
    {
      validator: (value: number, cb: any) => {
        if (!value) return cb(); // 允许为空
        if (value < 1 || value > 65535) {
          return cb('端口号必须在1-65535之间');
        }
        return cb();
      }
    }
  ]
}

// 表单引用
const formRef = ref()

// 计算属性
const modalTitle = computed(() => editingAsset.value ? '编辑资产' : '新增资产')

// 表格列定义
const columns = [
  { title: '资产名称', dataIndex: 'name', slotName: 'name', ellipsis: true, tooltip: true, width: 200, minWidth: 150 },
  { title: 'IP地址', dataIndex: 'ipAddress', width: 140 },
  { title: '类型', dataIndex: 'type', slotName: 'type', width: 110 },
  { title: '状态', dataIndex: 'status', slotName: 'status', width: 96 },
  { title: '重要性', dataIndex: 'importance', slotName: 'importance', width: 92 },
  { title: '负责人', dataIndex: 'ownerId', slotName: 'owner', width: 136 },
  { title: '漏洞数量', dataIndex: 'vulnerabilityCount', slotName: 'vulnerabilityCount', width: 96 },
  { title: '更新时间', dataIndex: 'updatedTime', width: 165 },
  { title: '操作', slotName: 'operations', width: 156, fixed: 'right' }
]

// Plane 风格快捷视图与筛选胶囊
const filtersExpanded = ref(false)
const activeQuickView = ref<string>('all')
const ASSET_QUICK_VIEWS = [
  { key: 'all', label: '全部资产', dot: '' },
  { key: 'active', label: '活跃', dot: '#16a34a' },
  { key: 'network', label: '网络设备', dot: '#d97706' },
  { key: 'server', label: '服务器', dot: '#2563eb' },
  { key: 'high_imp', label: '高 / 关键重要性', dot: '#dc2626' }
]

const applyAssetQuickView = (key: string) => {
  activeQuickView.value = key
  searchForm.name = ''
  searchForm.type = ''
  searchForm.status = ''
  searchForm.importance = ''
  switch (key) {
    case 'active':
      searchForm.status = 'ACTIVE'
      break
    case 'network':
      searchForm.type = 'NETWORK_DEVICE'
      break
    case 'server':
      searchForm.type = 'SERVER'
      break
    case 'high_imp':
      searchForm.importance = 'HIGH'
      break
    default:
      break
  }
  pagination.current = 1
  loadAssets()
}

const onAssetFilterChange = () => {
  activeQuickView.value = ''
  pagination.current = 1
  loadAssets()
}

const assetFilterChips = computed(() => {
  const chips: Array<{ key: 'type' | 'status' | 'importance'; label: string; valueText: string }> = []
  if (searchForm.type) chips.push({ key: 'type', label: '资产类型', valueText: getTypeText(searchForm.type) })
  if (searchForm.status) chips.push({ key: 'status', label: '状态', valueText: getStatusText(searchForm.status) })
  if (searchForm.importance) chips.push({ key: 'importance', label: '重要性', valueText: getImportanceText(searchForm.importance) })
  return chips
})

const removeAssetFilterChip = (key: 'type' | 'status' | 'importance') => {
  searchForm[key] = ''
  activeQuickView.value = ''
  pagination.current = 1
  loadAssets()
}

// 方法定义
const loadAssets = async () => {
  try {
    loading.value = true
    
    // 构建查询参数
    const params = {
      page: pagination.current - 1,
      size: pagination.pageSize,
      name: searchForm.name || undefined,
      type: searchForm.type || undefined,
      status: searchForm.status || undefined,
      importance: searchForm.importance || undefined,
      ipAddress: searchForm.ipAddress || undefined,
      domain: searchForm.domain || undefined,
      keyword: searchForm.keyword || undefined,
      sortBy: searchForm.sortBy || 'createdTime',
      sortDir: searchForm.sortDir || 'desc',
      _t: new Date().getTime() // 添加时间戳防止缓存
    }
    
    // 先尝试获取所有资产，确保数据完整性
    let allAssets = []
    try {
      allAssets = await assetApi.getAllAssets()
    } catch (e) {
      // 忽略错误，继续使用分页查询
    }
    
    // 执行分页查询
    const result = await assetApi.getAssets(params)
    
    // 更新数据
    assets.value = result.content
    pagination.total = result.totalElements
    
    // 加载用户列表，用于显示负责人信息
    await loadUsers()
  } catch (error) {
    Message.error('加载资产列表失败')
  } finally {
    loading.value = false
  }
}

const loadUsers = async () => {
  try {
    const allUsers = await userApi.getUserOptions()
    
    // 保存用户列表
    users.value = allUsers
    
    // 构建用户映射
    userMap.value = {}
    allUsers.forEach(user => {
      userMap.value[user.id] = user
    })
    
    // 构建用户选项
    userOptions.value = allUsers.map(user => ({
      label: user.fullName || user.username,
      value: user.id
    }))
  } catch (error) {
    Message.error('加载用户列表失败')
  }
}

// 事件处理
const handleAdd = () => {
  editingAsset.value = null
  resetFormData()
  modalVisible.value = true
}

const handleEdit = (asset) => {
  editingAsset.value = asset
  
  // 复制资产数据到表单
  formData.name = asset.name
  formData.description = asset.description
  formData.type = asset.type
  formData.status = asset.status
  formData.ipAddress = asset.ipAddress
  formData.domain = asset.domain
  formData.port = asset.port
  formData.protocol = asset.protocol
  formData.service = asset.service
  formData.version = asset.version
  formData.operatingSystem = asset.operatingSystem
  formData.importance = asset.importance
  formData.projectId = asset.projectId
  
  // 确保ownerId是数字类型或null
  formData.ownerId = asset.ownerId ? Number(asset.ownerId) : null
  
  formData.location = asset.location
  formData.vendor = asset.vendor
  formData.tags = asset.tags
  formData.notes = asset.notes
  
  modalVisible.value = true
}

const handleView = (asset: Asset) => {
  viewingAsset.value = asset
  viewModalVisible.value = true
  if (Object.keys(assetProgressMap.value).length === 0) {
    loadAssetProgressMap()
  }
}

const handleDelete = (asset: Asset) => {
  Modal.confirm({
    title: '确认删除',
    content: `确定要删除资产"${asset.name}"吗？`,
    onOk: async () => {
      try {
        await assetApi.deleteAsset(asset.id!)
        Message.success('删除成功')
        loadAssets()
      } catch (error) {
        Message.error('删除失败')
      }
    }
  })
}

const handleBatchDelete = () => {
  Modal.confirm({
    title: '确认批量删除',
    content: `确定要删除选中的 ${selectedRowKeys.value.length} 个资产吗？`,
    onOk: async () => {
      try {
        await assetApi.batchDeleteAssets(selectedRowKeys.value)
        Message.success('批量删除成功')
        selectedRowKeys.value = []
        loadAssets()
      } catch (error) {
        Message.error('批量删除失败')
      }
    }
  })
}

const handleSave = async () => {
  try {
    const errors = await formRef.value.validate()
    if (errors) return
    savingForm.value = true
    
    // 创建提交数据的副本，移除undefined值
    const submitData = { ...formData }
    
    // 特殊处理ownerId字段，确保它是数字或null，而不是undefined或空字符串
    if (submitData.ownerId === undefined || submitData.ownerId === '' || submitData.ownerId === 0) {
      submitData.ownerId = null;
    } else if (typeof submitData.ownerId === 'string') {
      // 如果是字符串，转换为数字
      submitData.ownerId = parseInt(submitData.ownerId, 10);
    }
    
    // 确保ownerId字段始终存在于请求中，即使是null
    if (!('ownerId' in submitData)) {
      submitData.ownerId = null;
    }
    
    // 移除其他undefined或空字符串值
    Object.keys(submitData).forEach(key => {
      if (submitData[key] === undefined || (submitData[key] === '' && key !== 'ownerId')) {
        delete submitData[key]
      }
    })
    
    // 确保必填字段存在
    if (!submitData.name) {
      Message.error('资产名称不能为空');
      return;
    }
    
    if (!submitData.type) {
      Message.error('资产类型不能为空');
      return;
    }
    
    if (!submitData.ipAddress) {
      Message.error('IP地址不能为空');
      return;
    }
    
    // 确保projectId存在
    if (!submitData.projectId) {
      submitData.projectId = 1; // 设置默认项目ID
    }
    
    if (editingAsset.value) {
      await assetApi.updateAsset(editingAsset.value.id!, submitData)
      Message.success('更新成功')
      modalVisible.value = false
    } else {
      const createdAsset = await assetApi.createAsset(submitData as Omit<Asset, 'id'>)
      Message.success('创建成功')
      modalVisible.value = false
    }
    
    // 重置搜索条件并跳转到第一页
    Object.assign(searchForm, {
      name: '',
      type: '',
      status: '',
      importance: '',
      ipAddress: '',
      domain: '',
      keyword: '',
      page: 0,
      size: 10,
      sortBy: 'createdTime',
      sortDir: 'desc'
    });
    
    pagination.current = 1
    
    // 强制刷新资产列表
    loading.value = true
    
    // 先清空当前列表，确保视觉上有刷新效果
    assets.value = []
    
    // 延迟加载，确保后端数据已更新
    setTimeout(async () => {
      try {
        // 重新加载资产列表
        const params = {
          page: 0,
          size: pagination.pageSize,
          sortBy: 'createdTime',
          sortDir: 'desc',
          _t: new Date().getTime()
        }
        const result = await assetApi.getAssets(params)
        assets.value = result.content
        pagination.total = result.totalElements
      } catch (error) {
        // 错误处理
      } finally {
        loading.value = false
      }
    }, 1000); // 延长延迟时间到1秒
  } catch (error) {
    let errorMessage = '操作失败';
    
    if (error.response) {
      // 服务器响应错误
      if (error.response.data && error.response.data.message) {
        errorMessage = error.response.data.message;
      } else if (error.response.status === 400) {
        errorMessage = '请求参数错误，请检查输入';
      } else if (error.response.status === 500) {
        errorMessage = '服务器内部错误';
      }
    } else if (error.message) {
      errorMessage = error.message;
    }
    
    Message.error(editingAsset.value ? `更新失败: ${errorMessage}` : `创建失败: ${errorMessage}`)
  } finally {
    savingForm.value = false
  }
}

const handleCancel = () => {
  modalVisible.value = false
  resetFormData()
}

const handleSearch = () => {
  pagination.current = 1
  loadAssets()
}

const handleReset = () => {
  // 完全重置所有搜索条件
  Object.assign(searchForm, {
    name: '',
    type: '',
    status: '',
    importance: '',
    ipAddress: '',
    domain: '',
    keyword: '',
    page: 0,
    size: 50, // 增大分页大小
    sortBy: 'createdTime',
    sortDir: 'desc'
  })
  activeQuickView.value = 'all'
  pagination.current = 1
  
  // 强制刷新
  loading.value = true
  assets.value = [] // 先清空列表
  
  // 延迟加载以确保视觉上有刷新效果
  setTimeout(() => {
    loadAssets()
  }, 100)
}

const handleExport = async () => {
  try {
    const assets = await assetApi.exportAssets(selectedRowKeys.value.length > 0 ? selectedRowKeys.value : undefined)
    
    // 创建并下载文件
    const dataStr = JSON.stringify(assets, null, 2)
    const blob = new Blob([dataStr], { type: 'application/json' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `assets_${new Date().toISOString().split('T')[0]}.json`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)
    
    Message.success('导出成功')
  } catch (error) {
    // 拦截器已统一弹出具体错误信息，避免重复提示
    console.error('导出资产失败:', error)
  }
}

const onSelectionChange = (selectedKeys: number[]) => {
  selectedRowKeys.value = selectedKeys
}

const onPageChange = (page: number) => {
  pagination.current = page
  loadAssets()
}

const onPageSizeChange = (pageSize: number) => {
  pagination.pageSize = pageSize
  pagination.current = 1
  loadAssets()
}

const resetFormData = () => {
  Object.assign(formData, {
    name: '',
    description: '',
    type: 'SERVER',
    status: 'ACTIVE',
    ipAddress: '',
    domain: '',
    port: undefined,
    protocol: '',
    service: '',
    version: '',
    operatingSystem: '',
    importance: 'MEDIUM',
    projectId: 1,
    ownerId: null,
    location: '',
    vendor: '',
    tags: '',
    notes: ''
  })
}

// 样式辅助函数
const getTypeColor = (type: string) => {
  const colors: Record<string, string> = {
    SERVER: 'blue',
    WORKSTATION: 'green',
    NETWORK_DEVICE: 'orange',
    DATABASE: 'purple',
    WEB_APPLICATION: 'cyan',
    MOBILE_APPLICATION: 'lime',
    IOT_DEVICE: 'gold',
    CLOUD_SERVICE: 'geekblue',
    OTHER: 'gray'
  }
  return colors[type] || 'gray'
}

const getTypeText = (type: string) => {
  const texts: Record<string, string> = {
    SERVER: '服务器',
    WORKSTATION: '工作站',
    NETWORK_DEVICE: '网络设备',
    DATABASE: '数据库',
    WEB_APPLICATION: 'Web应用',
    MOBILE_APPLICATION: '移动应用',
    IOT_DEVICE: '物联网设备',
    CLOUD_SERVICE: '云服务',
    OTHER: '其他'
  }
  return texts[type] || type
}

const getStatusColor = (status: string) => {
  const colors: Record<string, string> = {
    ACTIVE: 'green',
    INACTIVE: 'gray',
    MAINTENANCE: 'orange',
    DECOMMISSIONED: 'red'
  }
  return colors[status] || 'gray'
}

const getStatusText = (status: string) => {
  const texts: Record<string, string> = {
    ACTIVE: '活跃',
    INACTIVE: '非活跃',
    MAINTENANCE: '维护中',
    DECOMMISSIONED: '已退役'
  }
  return texts[status] || status
}

const getImportanceColor = (importance: string) => {
  const colors: Record<string, string> = {
    LOW: 'gray',
    MEDIUM: 'blue',
    HIGH: 'orange',
    CRITICAL: 'red'
  }
  return colors[importance] || 'gray'
}

const getImportanceText = (importance: string) => {
  const texts: Record<string, string> = {
    LOW: '低',
    MEDIUM: '中',
    HIGH: '高',
    CRITICAL: '关键'
  }
  return texts[importance] || importance
}

const getUserName = (userId: number) => {
  if (!userId) return '未分配'
  const user = userMap.value[userId]
  return user ? (user.fullName || user.username) : '未知用户'
}

// 跳转到漏洞页面
const handleViewVulnerabilities = (asset: Asset) => {
  router.push({
    path: '/vulnerabilities',
    query: {
      assetId: asset.id
    }
  })
}

// 从查看界面切换到编辑界面
const handleEditFromView = () => {
  if (viewingAsset.value) {
    editingAsset.value = viewingAsset.value
    Object.assign(formData, viewingAsset.value)
    viewModalVisible.value = false
    modalVisible.value = true
  }
}

// 生命周期钩子
onMounted(async () => {
  // 先加载用户数据
  await loadUsers()
  
  // 再加载资产数据
  await loadAssets()
})
</script>

<style scoped>
.asset-view {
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
  padding: 14px 18px 10px;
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
  letter-spacing: -0.015em;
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
.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.quick-views-bar {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 8px 18px;
  border-bottom: 1px solid var(--border-subtle);
  background: #fbfcfd;
  overflow-x: auto;
}
.qv-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 11px;
  border-radius: 6px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition: var(--transition-fast);
}
.qv-tab:hover {
  background: #eef1f5;
  color: var(--text-primary);
}
.qv-tab.active {
  background: var(--surface);
  color: var(--primary-700);
  border-color: var(--border);
  box-shadow: var(--shadow-xs);
  font-weight: 600;
}
.qv-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.plane-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 18px;
  border-bottom: 1px solid var(--border-subtle);
  flex-wrap: wrap;
}
.toolbar-left {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  flex: 1;
}
.toolbar-search-input {
  width: 260px;
  max-width: 100%;
}
.filter-toggle-btn.active {
  border-color: var(--primary-300);
  background: var(--primary-50);
  color: var(--primary-700);
}
.filter-count-badge {
  margin-left: 5px;
  background: var(--primary-600);
  color: #ffffff;
  font-size: 11px;
  line-height: 16px;
  padding: 0 5px;
  border-radius: 999px;
}

.active-chips-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  padding: 7px 18px;
  background: #fafbfc;
  border-bottom: 1px solid var(--border-subtle);
  font-size: 12px;
}
.chips-label {
  color: var(--text-muted);
}
.filter-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 999px;
  padding: 1px 6px 1px 9px;
  line-height: 20px;
}
.chip-field {
  color: var(--text-muted);
}
.chip-val {
  color: var(--text-primary);
  font-weight: 500;
}
.chip-close {
  border: none;
  background: transparent;
  color: var(--text-muted);
  cursor: pointer;
  font-size: 14px;
  line-height: 1;
  padding: 0 2px;
  border-radius: 50%;
}
.chip-close:hover {
  color: var(--error-500);
  background: #fee2e2;
}
.chips-clear-all {
  border: none;
  background: transparent;
  color: var(--primary-600);
  font-size: 12px;
  cursor: pointer;
  padding: 0 6px;
}
.chips-clear-all:hover {
  text-decoration: underline;
}

.plane-filter-panel {
  padding: 12px 18px;
  background: #fafbfc;
  border-bottom: 1px solid var(--border-subtle);
}

.batch-action-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 18px;
  background: var(--primary-50);
  border-bottom: 1px solid var(--primary-200);
  font-size: 12.5px;
  color: var(--primary-800);
}

.plane-table-wrap {
  padding: 0 0 8px;
}
.asset-name-link {
  color: var(--text-primary);
  font-weight: 500;
  cursor: pointer;
  transition: color var(--transition-fast);
}
.asset-name-link:hover {
  color: var(--primary-600);
}
.asset-type-pill {
  display: inline-block;
  font-size: 12px;
  color: var(--text-secondary);
  background: var(--bg-subtle);
  border: 1px solid var(--border-subtle);
  padding: 1px 8px;
  border-radius: 5px;
}

/* 资产状态（无底圆点 + 深灰字）& 重要性（4px 清爽无框微色块） */
.ast-ACTIVE,
.ast-MAINTENANCE,
.ast-INACTIVE,
.ast-DECOMMISSIONED {
  background: transparent;
  border-color: transparent;
  color: #1f2937;
  padding: 2px 4px;
}
.ast-ACTIVE .plane-dot { background: #10b981; }
.ast-MAINTENANCE .plane-dot { background: #f59e0b; }
.ast-INACTIVE, .ast-DECOMMISSIONED { color: #6b7280; }
.ast-INACTIVE .plane-dot, .ast-DECOMMISSIONED .plane-dot { background: #9ca3af; }

.imp-CRITICAL { background: #fee2e2; color: #dc2626; border-color: transparent; font-weight: 600; }
.imp-CRITICAL .plane-dot { background: #ef4444; }
.imp-HIGH { background: #ffedd5; color: #ea580c; border-color: transparent; font-weight: 600; }
.imp-HIGH .plane-dot { background: #f97316; }
.imp-MEDIUM { background: #e0f2fe; color: #0284c7; border-color: transparent; }
.imp-MEDIUM .plane-dot { background: #0ea5e9; }
.imp-LOW { background: #f1f5f9; color: #64748b; border-color: transparent; }
.imp-LOW .plane-dot { background: #94a3b8; }

.owner-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
}
.mini-avatar {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: #e0e7ff;
  color: #3730a3;
  font-size: 11px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.unassigned-text {
  font-size: 12px;
  color: var(--text-muted);
}
.vuln-zero {
  color: var(--text-muted);
  font-size: 12.5px;
}
.vuln-count-link {
  border: none;
  background: transparent;
  color: var(--primary-600);
  font-weight: 600;
  font-size: 13px;
  padding: 0;
  cursor: pointer;
}
.vuln-count-link:hover {
  text-decoration: underline;
}

:deep(.arco-upload-drag) {
  border: 1px dashed #d9d9d9;
  border-radius: 6px;
  background: #fafafa;
  text-align: center;
  padding: 20px;
}
:deep(.arco-upload-drag:hover) {
  border-color: var(--primary-500);
}
:deep(.arco-table-container) {
  width: 100%;
}
:deep(.arco-table-element) {
  width: 100%;
  table-layout: auto;
}

.asset-detail {
  padding: 0;
}

/* ===== Plane 资产抽屉（详情双栏 + 新增/编辑分组） ===== */
.drawer-header-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding-right: 12px;
}
.drawer-title-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1;
}
.drawer-mode-chip {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--text-secondary);
  background: var(--bg-subtle);
  border: 1px solid var(--border);
  padding: 1px 8px;
  border-radius: 5px;
  flex-shrink: 0;
}
.drawer-title-text {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.drawer-title-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

/* 新增/编辑单栏分组抽屉 */
.asset-form-scroll {
  height: calc(100vh - 110px);
  overflow-y: auto;
  padding: 16px 20px 24px;
  background: #fafbfc;
}
.form-group-card {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 14px 16px 16px;
  margin-bottom: 14px;
}
.form-group-card:last-child {
  margin-bottom: 0;
}
.form-group-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--text-muted);
  margin-bottom: 12px;
  letter-spacing: 0.02em;
}
.drawer-form-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 20px;
}
.footer-hint {
  font-size: 12px;
  color: var(--text-muted);
}

/* 资产详情双栏抽屉 */
.drawer-split-body {
  display: flex;
  height: calc(100vh - 57px);
  overflow: hidden;
}
.drawer-main-col {
  flex: 1;
  min-width: 0;
  overflow-y: auto;
  padding: 18px 22px 28px;
  background: var(--surface);
}
.drawer-props-col {
  width: 272px;
  flex-shrink: 0;
  overflow-y: auto;
  padding: 16px;
  background: #fafbfc;
  border-left: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.drawer-section {
  margin-bottom: 18px;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}
.section-head h4 {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
}
.drawer-text-box {
  padding: 12px 14px;
  background: #f9fafb;
  border: 1px solid var(--border-subtle);
  border-radius: 8px;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13px;
  line-height: 1.65;
  color: var(--text-primary);
}
.drawer-text-box.empty {
  color: var(--text-muted);
  font-style: italic;
}

.asset-security-card {
  background: #fafbfc;
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 14px 16px;
}
.sec-rate-pill {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--primary-700);
  background: var(--primary-50);
  border: 1px solid var(--primary-200);
  padding: 1px 8px;
  border-radius: 999px;
}
.sec-rate-pill.full {
  color: #15803d;
  background: #dcfce7;
  border-color: #bbf7d0;
}
.asset-kpi-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  margin-top: 10px;
}
.asset-kpi-item {
  border: 1px solid var(--border-subtle);
  background: var(--surface);
  border-radius: 8px;
  padding: 10px 8px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  cursor: pointer;
  transition: border-color var(--transition-fast), box-shadow var(--transition-fast);
}
.asset-kpi-item:hover {
  border-color: var(--primary-400);
  box-shadow: var(--shadow-xs);
}
.ak-label {
  font-size: 11px;
  color: var(--text-muted);
}
.ak-val {
  font-size: 18px;
  font-weight: 700;
  color: var(--text-primary);
  line-height: 1.1;
}
.ak-val.danger { color: #dc2626; }
.ak-val.warn { color: #ea580c; }
.ak-val.ok { color: #16a34a; }

.asset-progress-bar-wrap {
  margin-top: 12px;
}
.asset-progress-track {
  height: 7px;
  background: #e5e7eb;
  border-radius: 999px;
  overflow: hidden;
}
.asset-progress-fill {
  height: 100%;
  background: var(--primary-500);
  border-radius: 999px;
  transition: width 0.3s ease;
}
.asset-progress-fill.full {
  background: #16a34a;
}
.asset-progress-legend {
  display: flex;
  gap: 14px;
  margin-top: 6px;
  font-size: 11.5px;
  color: var(--text-muted);
}

.asset-tags-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.asset-tag-chip {
  font-size: 12px;
  color: var(--text-secondary);
  background: var(--bg-subtle);
  border: 1px solid var(--border);
  padding: 2px 10px;
  border-radius: 999px;
}

.props-group {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-top: 12px;
  border-top: 1px solid var(--border-subtle);
}
.props-group-title {
  font-size: 11px;
  font-weight: 600;
  color: var(--text-muted);
  letter-spacing: 0.03em;
}
.prop-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 24px;
}
.props-label {
  font-size: 12.5px;
  color: var(--text-muted);
  flex-shrink: 0;
}
.props-val {
  font-size: 12.5px;
  color: var(--text-primary);
  font-weight: 500;
  text-align: right;
  word-break: break-all;
}
.mono-val {
  font-family: var(--font-mono);
  font-size: 12px;
}
</style> 