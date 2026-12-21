<template>
  <div class="psirt-dashboard">
    <!-- 顶部态势概览条 -->
    <div class="dash-header-bar">
      <div class="dash-title-wrap">
        <h2 class="dash-title">安全态势总览</h2>
        <span class="dash-meta tabular-nums">
          存量漏洞 <b>{{ vulnTotal.toLocaleString() }}</b> · 纳管资产 <b>{{ assetTotal }}</b>
        </span>
      </div>
      <div class="dash-actions">
        <a-button size="small" :loading="loading" @click="loadAll">
          <template #icon><icon-refresh /></template>
          刷新
        </a-button>
        <a-button type="primary" size="small" @click="goVulns({ severity: 'EMERGENCY,CRITICAL', verificationStatus: 'NONE' })">
          进入待分析队列
        </a-button>
      </div>
    </div>

    <!-- 4 张核心 PSIRT 可下钻 KPI 卡 -->
    <div class="kpi-grid">
      <button
        class="kpi-card"
        @click="goVulns({ severity: 'EMERGENCY,CRITICAL', verificationStatus: 'NONE' })"
      >
        <div class="kpi-top">
          <span class="kpi-label">范围内待分析 (E+C)</span>
          <span :class="['kpi-dot', psirt.ecUnanalyzed > 0 ? 'dot-red' : 'dot-green']"></span>
        </div>
        <div :class="['kpi-value tabular-nums', psirt.ecUnanalyzed > 0 ? 'val-danger' : 'val-ok']">
          {{ psirt.ecUnanalyzed.toLocaleString() }}
        </div>
        <div class="kpi-sub tabular-nums">
          E+C 共 {{ psirt.ecTotal.toLocaleString() }} 条 · 整体分析率 {{ overallEcRate }}%
        </div>
      </button>

      <button
        class="kpi-card"
        @click="goVulns({ verificationStatus: 'AFFECTED' })"
      >
        <div class="kpi-top">
          <span class="kpi-label">受影响待修复</span>
          <span :class="['kpi-dot', psirt.affectedActive > 0 ? 'dot-amber' : 'dot-green']"></span>
        </div>
        <div :class="['kpi-value tabular-nums', psirt.affectedActive > 0 ? 'val-warn' : '']">
          {{ psirt.affectedActive.toLocaleString() }}
        </div>
        <div class="kpi-sub tabular-nums">
          未关闭/未解决的受影响漏洞（E+C 受影响 {{ psirt.ecAffected }} 条）
        </div>
      </button>

      <button
        class="kpi-card"
        @click="goVulns({ kev: 'true' })"
      >
        <div class="kpi-top">
          <span class="kpi-label">KEV 在野利用</span>
          <span class="kpi-dot dot-red"></span>
        </div>
        <div class="kpi-value tabular-nums">{{ psirt.kevTotal.toLocaleString() }}</div>
        <div class="kpi-sub tabular-nums">
          其中未分析 <b :style="{ color: psirt.kevUnanalyzed > 0 ? '#dc2626' : '#16a34a' }">{{ psirt.kevUnanalyzed }}</b> 条 · 最高优先处置
        </div>
      </button>

      <button
        class="kpi-card"
        @click="goVulns({ recentDays: '7' })"
      >
        <div class="kpi-top">
          <span class="kpi-label">近 7 天新增</span>
          <span class="kpi-dot dot-blue"></span>
        </div>
        <div class="kpi-value tabular-nums">{{ psirt.recent7DaysTotal.toLocaleString() }}</div>
        <div class="kpi-sub">{{ recentChannelSummary }}</div>
      </button>
    </div>

    <!-- 核心矩阵：各资产 CRA (E+C) 分析进度 -->
    <section class="dash-card progress-card">
      <div class="card-head">
        <div class="card-head-left">
          <h3>各资产分析进度（紧急 + 严重）</h3>
          <span class="card-hint">点击任意数字直接下钻对应漏洞清单</span>
        </div>
        <span class="rate-summary-chip tabular-nums">
          总计 {{ psirt.ecAnalyzed }} / {{ psirt.ecTotal }}（{{ overallEcRate }}%）
        </span>
      </div>

      <div v-if="psirt.assetProgress.length === 0" class="empty-block">暂无范围内漏洞数据</div>
      <div v-else class="progress-table-wrap">
        <table class="progress-table tabular-nums">
          <thead>
            <tr>
              <th style="text-align:left;">资产</th>
              <th>范围内 (E+C)</th>
              <th>已分析</th>
              <th>受影响</th>
              <th>不受影响</th>
              <th>误报</th>
              <th>未分析</th>
              <th style="width: 200px; text-align:left;">分析率</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in psirt.assetProgress" :key="row.assetId">
              <td style="text-align:left;">
                <button class="tbl-asset-link" @click="goVulns({ assetId: String(row.assetId) })">
                  {{ row.assetName }}
                </button>
              </td>
              <td>
                <button class="tbl-num-btn" @click="goVulns({ assetId: String(row.assetId), severity: 'EMERGENCY,CRITICAL' })">
                  {{ row.ecTotal }}
                </button>
              </td>
              <td>{{ row.analyzed }}</td>
              <td>
                <button
                  v-if="row.affected > 0"
                  class="tbl-num-btn num-warn"
                  @click="goVulns({ assetId: String(row.assetId), severity: 'EMERGENCY,CRITICAL', verificationStatus: 'AFFECTED' })"
                >
                  {{ row.affected }}
                </button>
                <span v-else class="num-muted">0</span>
              </td>
              <td class="num-muted">{{ row.notAffected }}</td>
              <td class="num-muted">{{ row.falsePositive }}</td>
              <td>
                <button
                  v-if="row.unanalyzed > 0"
                  class="tbl-num-btn num-danger"
                  @click="goVulns({ assetId: String(row.assetId), severity: 'EMERGENCY,CRITICAL', verificationStatus: 'NONE' })"
                >
                  {{ row.unanalyzed }}
                </button>
                <span v-else class="num-done">0</span>
              </td>
              <td style="text-align:left;">
                <div class="rate-bar-cell">
                  <div class="rate-track">
                    <div
                      class="rate-fill"
                      :class="{ full: row.rate === 100 }"
                      :style="{ width: row.rate + '%' }"
                    ></div>
                  </div>
                  <span :class="['rate-pct', { full: row.rate === 100 }]">{{ row.rate }}%</span>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <!-- 图表双栏：漏洞趋势 + CRA Band 分布 -->
    <div class="two-col-grid">
      <section class="dash-card">
        <div class="card-head">
          <h3>漏洞趋势</h3>
          <a-radio-group v-model="trendPeriod" type="button" size="mini">
            <a-radio value="7d">7天</a-radio>
            <a-radio value="30d">30天</a-radio>
            <a-radio value="90d">90天</a-radio>
          </a-radio-group>
        </div>
        <div class="chart-box" ref="trendChartRef"></div>
      </section>

      <section class="dash-card">
        <div class="card-head">
          <h3>严重程度分布</h3>
          <span class="card-hint">点击柱条筛选对应级别</span>
        </div>
        <div class="band-bars-wrap tabular-nums">
          <div
            v-for="item in bandDistribution"
            :key="item.severity"
            class="band-bar-row"
            @click="goVulns({ severity: item.severity })"
          >
            <div class="band-row-top">
              <span :class="['plane-badge', `sev-${item.severity}`]">
                <span class="plane-dot"></span>{{ item.label }}
              </span>
              <span class="band-row-nums">
                <b>{{ item.count.toLocaleString() }}</b>
                <span class="band-row-pct">{{ item.percentage.toFixed(1) }}%</span>
              </span>
            </div>
            <div class="band-track">
              <div
                class="band-fill"
                :style="{ width: Math.max(item.count > 0 ? 1.5 : 0, item.percentage) + '%', background: item.barColor }"
              ></div>
            </div>
          </div>
        </div>
      </section>
    </div>

    <!-- 运维双栏：Dependency-Track 同步 + 最近动态 -->
    <div class="two-col-grid">
      <section class="dash-card">
        <div class="card-head">
          <h3>Dependency-Track 同步动态</h3>
          <a-link v-if="isAdmin" @click="goToSyncDetail">同步日志</a-link>
        </div>
        <div class="sync-body">
          <template v-if="syncDash.lastSync">
            <div class="sync-status-line">
              <span :class="['sync-dot', syncDash.lastSync.failed > 0 ? 'err' : 'ok']"></span>
              <span class="sync-time tabular-nums">{{ formatSyncDashTime(syncDash.lastSync.time) }}</span>
              <span class="sync-trigger">{{ syncDash.lastSync.triggerType === 'AUTO' ? '定时同步' : '手动同步' }}</span>
            </div>
            <div class="sync-stats-row tabular-nums">
              <div class="sync-stat"><span class="num">{{ syncDash.lastSync.added }}</span><span class="lbl">新增</span></div>
              <div class="sync-stat"><span class="num">{{ syncDash.lastSync.updated }}</span><span class="lbl">更新</span></div>
              <div class="sync-stat"><span class="num">{{ syncDash.lastSync.resolved }}</span><span class="lbl">置已解决</span></div>
              <div class="sync-stat"><span class="num" :class="{ 'err-num': syncDash.lastSync.failed > 0 }">{{ syncDash.lastSync.failed }}</span><span class="lbl">失败</span></div>
            </div>
            <div v-if="syncDash.bandAlerts.length" class="sync-alerts">
              <div class="sync-alerts-title">Band 升级告警（{{ syncDash.bandAlerts.length }}）</div>
              <div v-for="a in syncDash.bandAlerts.slice(0, 4)" :key="a.cve + a.asset" class="sync-alert-item">
                <span class="alert-cve tabular-nums">{{ a.cve }}</span>
                <span class="alert-asset">{{ a.asset }}</span>
                <span class="alert-band">{{ a.from }} → <b class="alert-to">{{ a.to }}</b></span>
                <span class="alert-reason">{{ a.reason }}</span>
              </div>
            </div>
            <div v-else class="sync-no-alert">无 Band 升级告警</div>
            <div v-if="syncDash.perAsset.length" class="sync-per-asset tabular-nums">
              <div v-for="pa in syncDash.perAsset" :key="pa.asset" class="per-asset-row">
                <span class="pa-name">{{ pa.asset }}</span>
                <span class="pa-stats">新增 {{ pa.added }} · 更新 {{ pa.updated }} · 解决 {{ pa.resolved }}</span>
              </div>
            </div>
          </template>
          <div v-else class="empty-block">
            暂无同步记录
            <a-button v-if="isAdmin" size="mini" style="margin-left: 8px;" @click="goToSyncDetail">去配置</a-button>
          </div>
        </div>
      </section>

      <section class="dash-card">
        <div class="card-head">
          <h3>最近更新漏洞</h3>
          <a-link @click="router.push('/vulnerabilities')">查看全部</a-link>
        </div>
        <div class="activity-list">
          <div v-if="activities.length === 0" class="empty-block">暂无最近活动</div>
          <button
            v-else
            v-for="activity in activities"
            :key="activity.id"
            class="activity-row"
            @click="openActivityVuln(activity)"
          >
            <span :class="['plane-dot', `dot-sev-${activity.severity || 'LOW'}`]"></span>
            <span class="activity-title">{{ activity.title || activity.description }}</span>
            <span class="activity-time tabular-nums">{{ formatTime(activity.timestamp || activity.time || activity.createdTime) }}</span>
          </button>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import dayjs from 'dayjs'
import { Message } from '@arco-design/web-vue'
import { IconRefresh } from '@arco-design/web-vue/es/icon'
import { useAuthStore } from '@/stores/auth'
import {
  getDashboardStats,
  getVulnerabilityTrend,
  getSeverityDistribution,
  getRecentActivities,
  getPsirtSummary,
  type VulnerabilityTrendData,
  type SeverityDistribution,
  type PsirtSummary
} from '@/api/dashboard'

const router = useRouter()
const authStore = useAuthStore()
const isAdmin = computed(() => authStore.user?.role === 'ADMIN')

const loading = ref(false)
const trendPeriod = ref('30d')
const vulnTotal = ref(0)
const assetTotal = ref(0)

const psirt = ref<PsirtSummary>({
  ecTotal: 0,
  ecAnalyzed: 0,
  ecUnanalyzed: 0,
  ecAffected: 0,
  affectedActive: 0,
  kevTotal: 0,
  kevUnanalyzed: 0,
  recent7DaysTotal: 0,
  recent7DaysByChannel: {},
  assetProgress: []
})

const trendData = ref<VulnerabilityTrendData[]>([])
const severityData = ref<SeverityDistribution[]>([])
const activities = ref<any[]>([])
const syncDash = ref<any>({ lastSync: null, bandAlerts: [], perAsset: [] })

const trendChartRef = ref<HTMLElement>()
let trendChart: echarts.ECharts | null = null
const handleChartResize = () => trendChart?.resize()

const overallEcRate = computed(() => {
  if (!psirt.value.ecTotal) return 100
  return Math.round((psirt.value.ecAnalyzed * 100) / psirt.value.ecTotal)
})

const CHANNEL_LABEL: Record<string, string> = {
  SCA: '组件分析',
  SCANNER: '漏洞扫描',
  PENTEST: '渗透测试',
  CUSTOMER_FEEDBACK: '客户反馈',
  INTERNAL_REPORT: '内部反馈',
  EXTERNAL_REPORT: '外部报告',
  ADVISORY: '通告监测',
  MANUAL_REVIEW: '安全排查',
  UNKNOWN: '未标注'
}

const recentChannelSummary = computed(() => {
  const entries = Object.entries(psirt.value.recent7DaysByChannel || {})
    .filter(([, n]) => n > 0)
    .sort((a, b) => b[1] - a[1])
  if (!entries.length) return '近 7 天无新增漏洞'
  return entries
    .slice(0, 3)
    .map(([k, n]) => `${CHANNEL_LABEL[k] || k} ${n}`)
    .join(' · ')
})

const BAND_META = [
  { severity: 'EMERGENCY', label: '紧急', barColor: 'var(--sev-emergency)' },
  { severity: 'CRITICAL', label: '严重', barColor: 'var(--sev-critical)' },
  { severity: 'HIGH', label: '高危', barColor: 'var(--sev-high)' },
  { severity: 'MEDIUM', label: '中危', barColor: 'var(--sev-medium)' },
  { severity: 'LOW', label: '低危', barColor: 'var(--sev-low)' }
]

const bandDistribution = computed(() => {
  const map = new Map(severityData.value.map(x => [x.severity, x]))
  return BAND_META.map(m => {
    const found = map.get(m.severity)
    return {
      ...m,
      count: found?.count || 0,
      percentage: found?.percentage || 0
    }
  })
})

const goVulns = (query: Record<string, string>) => {
  router.push({ path: '/vulnerabilities', query })
}

const openActivityVuln = (a: any) => {
  const rawId = String(a.id || '').replace(/^vuln-/, '')
  if (rawId && /^\d+$/.test(rawId)) {
    router.push({ path: '/vulnerabilities', query: { vulnId: rawId } })
  } else {
    router.push('/vulnerabilities')
  }
}

const goToSyncDetail = () => {
  router.push('/settings').then(() => {
    window.sessionStorage.setItem('goto_sync_tab', '1')
    window.dispatchEvent(new Event('goto-sync-tab'))
  })
}

const formatSyncDashTime = (t: string) => (t ? t.replace('T', ' ').slice(0, 16) : '-')
const formatTime = (t: any) => (t ? dayjs(t).format('MM-DD HH:mm') : '')

const initTrendChart = () => {
  if (!trendChartRef.value) return
  if (!trendChart) {
    trendChart = echarts.init(trendChartRef.value)
  }
  const dates = trendData.value.map(i => dayjs(i.date).format('MM-DD'))
  const discovered = trendData.value.map(i => i.discovered)
  const resolved = trendData.value.map(i => i.resolved)

  trendChart.setOption({
    tooltip: {
      trigger: 'axis',
      backgroundColor: '#ffffff',
      borderColor: '#e6e8ec',
      textStyle: { color: '#111827', fontSize: 12 }
    },
    legend: {
      top: 0,
      right: 4,
      icon: 'circle',
      itemWidth: 8,
      itemHeight: 8,
      textStyle: { color: '#6b7280', fontSize: 12 },
      data: ['新增漏洞', '修复漏洞']
    },
    grid: { left: 10, right: 12, top: 30, bottom: 8, containLabel: true },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: dates.length ? dates : ['-'],
      axisLine: { lineStyle: { color: '#e6e8ec' } },
      axisLabel: { color: '#9ca3af', fontSize: 11 }
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: '#f1f3f5', type: 'dashed' } },
      axisLabel: { color: '#9ca3af', fontSize: 11 }
    },
    series: [
      {
        name: '新增漏洞',
        type: 'line',
        smooth: true,
        symbol: 'none',
        lineStyle: { width: 2, color: '#ef4444' },
        itemStyle: { color: '#ef4444' },
        areaStyle: { color: 'rgba(239, 68, 68, 0.07)' },
        data: discovered.length ? discovered : [0]
      },
      {
        name: '修复漏洞',
        type: 'line',
        smooth: true,
        symbol: 'none',
        lineStyle: { width: 2, color: '#10b981' },
        itemStyle: { color: '#10b981' },
        areaStyle: { color: 'rgba(16, 185, 129, 0.07)' },
        data: resolved.length ? resolved : [0]
      }
    ]
  })
}

const loadTrend = async () => {
  const days = trendPeriod.value === '7d' ? 7 : trendPeriod.value === '30d' ? 30 : 90
  try {
    trendData.value = await getVulnerabilityTrend(days)
    await nextTick()
    initTrendChart()
  } catch { /* ignore */ }
}

const loadAll = async () => {
  loading.value = true
  try {
    const [statsRes, psirtRes, sevRes, actRes] = await Promise.all([
      getDashboardStats(),
      getPsirtSummary(),
      getSeverityDistribution(),
      getRecentActivities(10)
    ])
    vulnTotal.value = statsRes?.vulnerabilities?.total || 0
    assetTotal.value = statsRes?.assets?.total || 0
    if (psirtRes) psirt.value = psirtRes
    severityData.value = sevRes || []
    activities.value = actRes || []

    try {
      const { getSyncDashboard } = await import('@/api/sync')
      syncDash.value = await getSyncDashboard()
    } catch { /* ignore */ }

    await loadTrend()
  } catch (e) {
    Message.error('加载态势数据失败')
  } finally {
    loading.value = false
  }
}

watch(trendPeriod, loadTrend)

onMounted(() => {
  loadAll()
  window.addEventListener('resize', handleChartResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleChartResize)
  trendChart?.dispose()
  trendChart = null
})
</script>

<style scoped>
.psirt-dashboard {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.dash-header-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.dash-title-wrap {
  display: flex;
  align-items: baseline;
  gap: 12px;
}
.dash-title {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
  color: var(--text-primary);
  letter-spacing: -0.015em;
}
.dash-meta {
  font-size: 12.5px;
  color: var(--text-muted);
}
.dash-meta b {
  color: var(--text-secondary);
  font-weight: 600;
}
.dash-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

/* 4 张核心 KPI 卡 */
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}
.kpi-card {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-xl);
  padding: 15px 17px;
  text-align: left;
  cursor: pointer;
  transition: border-color var(--transition-fast), box-shadow var(--transition-fast);
  box-shadow: var(--shadow-xs);
}
.kpi-card:hover {
  border-color: var(--primary-300);
  box-shadow: var(--shadow-sm);
}
.kpi-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}
.kpi-label {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--text-muted);
}
.kpi-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}
.dot-red { background: #ef4444; }
.dot-amber { background: #f59e0b; }
.dot-green { background: #10b981; }
.dot-blue { background: #2563eb; }

.kpi-value {
  font-size: 26px;
  font-weight: 700;
  line-height: 1.15;
  color: var(--text-primary);
  letter-spacing: -0.02em;
  margin-bottom: 6px;
}
.val-danger { color: #dc2626; }
.val-warn { color: #d97706; }
.val-ok { color: #16a34a; }

.kpi-sub {
  font-size: 12px;
  color: var(--text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* 通用卡片 */
.dash-card {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-xl);
  padding: 16px 18px;
  box-shadow: var(--shadow-xs);
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
}
.card-head-left {
  display: flex;
  align-items: baseline;
  gap: 10px;
}
.card-head h3 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
}
.card-hint {
  font-size: 12px;
  color: var(--text-muted);
}
.rate-summary-chip {
  font-size: 12px;
  font-weight: 500;
  color: var(--text-secondary);
  background: var(--bg-subtle);
  border: 1px solid var(--border-subtle);
  padding: 2px 9px;
  border-radius: 999px;
}

/* CRA 进度矩阵表 */
.progress-table-wrap {
  overflow-x: auto;
}
.progress-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
.progress-table th {
  text-align: right;
  font-size: 12px;
  font-weight: 600;
  color: var(--text-muted);
  padding: 8px 10px;
  border-bottom: 1px solid var(--border);
  background: #fafbfc;
}
.progress-table td {
  text-align: right;
  padding: 9px 10px;
  border-bottom: 1px solid var(--border-subtle);
  color: var(--text-primary);
}
.progress-table tbody tr:last-child td {
  border-bottom: none;
}
.progress-table tbody tr:hover td {
  background: #f8fafc;
}
.tbl-asset-link {
  border: none;
  background: transparent;
  padding: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  cursor: pointer;
}
.tbl-asset-link:hover {
  color: var(--primary-600);
}
.tbl-num-btn {
  border: none;
  background: transparent;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 13px;
  font-weight: 600;
  color: var(--primary-600);
  cursor: pointer;
}
.tbl-num-btn:hover {
  background: var(--primary-50);
}
.num-warn { color: #d97706; }
.num-warn:hover { background: #fff7ed; }
.num-danger { color: #dc2626; }
.num-danger:hover { background: #fef2f2; }
.num-muted { color: var(--text-muted); }
.num-done { color: #16a34a; font-weight: 600; }

.rate-bar-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}
.rate-track {
  flex: 1;
  height: 6px;
  background: #eef0f3;
  border-radius: 999px;
  overflow: hidden;
}
.rate-fill {
  height: 100%;
  background: var(--primary-500);
  border-radius: 999px;
  transition: width 0.3s ease;
}
.rate-fill.full {
  background: #10b981;
}
.rate-pct {
  width: 38px;
  text-align: right;
  font-size: 12px;
  font-weight: 600;
  color: var(--text-secondary);
}
.rate-pct.full {
  color: #16a34a;
}

/* 双栏布局 */
.two-col-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.chart-box {
  height: 240px;
}

/* CRA Band 分布横条图 */
.band-bars-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding-top: 6px;
}
.band-bar-row {
  cursor: pointer;
  padding: 4px 6px;
  margin: -4px -6px;
  border-radius: 6px;
  transition: background var(--transition-fast);
}
.band-bar-row:hover {
  background: #f8fafc;
}
.band-row-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}
.band-row-nums {
  display: inline-flex;
  align-items: baseline;
  gap: 8px;
  font-size: 13px;
  color: var(--text-primary);
}
.band-row-pct {
  font-size: 11.5px;
  color: var(--text-muted);
  min-width: 40px;
  text-align: right;
}
.band-track {
  height: 7px;
  background: #f1f3f5;
  border-radius: 999px;
  overflow: hidden;
}
.band-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 0.3s ease;
}

/* 同步动态 */
.sync-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.sync-status-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
}
.sync-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}
.sync-dot.ok { background: #10b981; }
.sync-dot.err { background: #ef4444; }
.sync-time { font-weight: 600; color: var(--text-primary); }
.sync-trigger { color: var(--text-muted); font-size: 12px; }
.sync-stats-row {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
}
.sync-stat {
  background: #fafbfc;
  border: 1px solid var(--border-subtle);
  border-radius: 7px;
  padding: 8px 6px;
  text-align: center;
}
.sync-stat .num {
  display: block;
  font-size: 18px;
  font-weight: 700;
  color: var(--text-primary);
}
.sync-stat .num.err-num { color: #dc2626; }
.sync-stat .lbl { font-size: 11px; color: var(--text-muted); }
.sync-alerts {
  border-top: 1px solid var(--border-subtle);
  padding-top: 8px;
}
.sync-alerts-title {
  font-size: 12px;
  font-weight: 600;
  color: #dc2626;
  margin-bottom: 6px;
}
.sync-alert-item {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
  margin-bottom: 4px;
  align-items: center;
}
.alert-cve { font-weight: 600; color: var(--text-primary); }
.alert-asset { color: var(--text-muted); background: var(--bg-subtle); padding: 0 5px; border-radius: 4px; }
.alert-band { color: var(--text-secondary); }
.alert-to { color: #dc2626; }
.alert-reason { color: var(--primary-600); font-size: 11.5px; }
.sync-no-alert {
  font-size: 12px;
  color: #16a34a;
  border-top: 1px solid var(--border-subtle);
  padding-top: 8px;
}
.sync-per-asset {
  border-top: 1px solid var(--border-subtle);
  padding-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.per-asset-row {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
}
.pa-name { font-weight: 500; color: var(--text-primary); }
.pa-stats { color: var(--text-muted); }

/* 最近更新列表 */
.activity-list {
  display: flex;
  flex-direction: column;
  max-height: 280px;
  overflow-y: auto;
}
.activity-row {
  width: 100%;
  border: none;
  background: transparent;
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 8px 6px;
  border-bottom: 1px solid var(--border-subtle);
  cursor: pointer;
  text-align: left;
  border-radius: 5px;
  transition: background var(--transition-fast);
}
.activity-row:last-child { border-bottom: none; }
.activity-row:hover { background: #f8fafc; }
.activity-title {
  flex: 1;
  min-width: 0;
  font-size: 12.5px;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.activity-time {
  font-size: 11.5px;
  color: var(--text-muted);
  flex-shrink: 0;
}
.dot-sev-EMERGENCY { background: var(--sev-emergency); }
.dot-sev-CRITICAL { background: var(--sev-critical); }
.dot-sev-HIGH { background: var(--sev-high); }
.dot-sev-MEDIUM { background: var(--sev-medium); }
.dot-sev-LOW { background: var(--sev-low); }

.empty-block {
  text-align: center;
  padding: 28px 0;
  color: var(--text-muted);
  font-size: 13px;
}

@media (max-width: 1080px) {
  .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .two-col-grid { grid-template-columns: 1fr; }
}
@media (max-width: 640px) {
  .kpi-grid { grid-template-columns: 1fr; }
}
</style>
