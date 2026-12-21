<template>
  <div class="help-view">
    <div class="plane-page-shell">
      <div class="plane-page-header">
        <div class="header-title-group">
          <h2 class="page-title">帮助中心</h2>
          <span class="help-header-desc">了解平台的严重程度评级、分析流程与数据同步机制</span>
        </div>
      </div>

      <div class="help-tabs-body">
        <a-tabs v-model:active-key="activeTab" default-active-key="severity">
          <!-- 严重程度评级 -->
          <a-tab-pane key="severity" title="严重程度评级">
            <div class="tab-body">
              <h3>什么是严重程度？</h3>
              <p>每条漏洞的严重程度由系统根据三个风险信号<b>自动评定</b>，无需人工设置：</p>
              <table class="help-table">
                <thead>
                  <tr><th>信号</th><th>含义</th><th>数据来源</th></tr>
                </thead>
                <tbody>
                  <tr><td><b>CVSS 评分</b></td><td>技术严重性，0-10 分</td><td>NVD</td></tr>
                  <tr><td><b>EPSS 评分</b></td><td>未来 30 天内被利用的概率（0-1）</td><td>FIRST 组织</td></tr>
                  <tr><td><b>KEV</b></td><td>是否为已知在野利用漏洞</td><td>CISA 目录</td></tr>
                </tbody>
              </table>

              <h3>评级标准</h3>
              <div class="band-list">
                <div class="band-item" v-for="b in bands" :key="b.name">
                  <span :class="['plane-badge', 'help-band-badge', `sev-${b.name}`]">
                    <span class="plane-dot"></span>{{ b.label }}
                  </span>
                  <span class="band-desc">{{ b.desc }}</span>
                </div>
              </div>

              <div class="help-note">
                <b>评分变化会自动更新评级</b>：系统每天从 FIRST 和 CISA 获取最新的 EPSS 与 KEV 数据，
                并自动重新计算所有漏洞的严重程度。例如某条漏洞的 EPSS 从 0.3 升至 0.6，
                其严重程度可能从「中危」自动升至「高危」。
              </div>
            </div>
          </a-tab-pane>

          <!-- 发现渠道与工单 -->
          <a-tab-pane key="channel" title="发现渠道与工单">
            <div class="tab-body">
              <h3>什么是发现渠道？</h3>
              <p>每条漏洞都标记了它的<b>首次发现途径</b>，用于回答「这个漏洞是怎么被发现的」。
                渠道是历史事实，一旦记录不会被自动修改——即使后来被其他渠道也发现了。</p>
              <table class="help-table">
                <thead>
                  <tr><th>渠道</th><th>含义</th></tr>
                </thead>
                <tbody>
                  <tr v-for="c in channels" :key="c.name">
                    <td><b>{{ c.label }}</b></td><td>{{ c.desc }}</td>
                  </tr>
                </tbody>
              </table>

              <h3>与数据来源的区别</h3>
              <table class="help-table">
                <thead>
                  <tr><th>维度</th><th>发现渠道</th><th>数据来源</th></tr>
                </thead>
                <tbody>
                  <tr><td><b>回答什么</b></td><td>漏洞最早被谁/什么途径发现</td><td>记录由谁管理（平台同步/人工维护）</td></tr>
                  <tr><td><b>可否变化</b></td><td>不自动变（历史留痕）</td><td>人工录入被平台同步接管后自动升级</td></tr>
                  <tr><td><b>典型场景</b></td><td>客户反馈先于扫描器半年发现</td><td>客户反馈的漏洞后来同步也覆盖了</td></tr>
                </tbody>
              </table>

              <h3>工单关联</h3>
              <p>漏洞可关联工单编号（支持 Jira / PingCode 等任意工单系统）：</p>
              <div class="workflow-steps">
                <div class="step"><span class="step-num">1</span>在漏洞列表或右侧详情抽屉中查看/编辑工单编号，配置工单系统地址后可直接点击跳转</div>
                <div class="step"><span class="step-num">2</span>已判「受影响」且未关联工单的活跃漏洞，列表会提示「待建单」以防遗漏跟踪</div>
                <div class="step"><span class="step-num">3</span>勾选多条漏洞后点击底部浮动条的「批量填工单」，可一次为一个工单绑定多条漏洞</div>
              </div>

              <div class="help-note">
                <b>组件信息</b>：漏洞详情中的组件（如 linux kernel@5.4.213）来自 Dependency-Track 同步，
                同步来源的组件为只读（以 DTrack 为准）；人工录入的漏洞可手动填写组件。筛选器可按组件名模糊筛选（如搜「openssl」找出该组件的全部漏洞）。
              </div>
            </div>
          </a-tab-pane>

          <!-- 分析与状态 -->
          <a-tab-pane key="analysis" title="分析与状态">
            <div class="tab-body">
              <h3>两个独立的维度</h3>
              <p>漏洞管理中最重要的两个概念，各司其职：</p>
              <table class="help-table">
                <thead>
                  <tr><th>维度</th><th>分析结论</th><th>处置状态</th></tr>
                </thead>
                <tbody>
                  <tr><td><b>回答什么</b></td><td>这个漏洞是否真实影响产品？</td><td>修复处置推进到哪一步？</td></tr>
                  <tr><td><b>取值</b></td>
                    <td>未分析 / 受影响 / 不受影响 / 误报</td>
                    <td>待处理 → 处理中 → 已解决 → 已关闭</td>
                  </tr>
                  <tr><td><b>谁来确定</b></td><td>人工分析判定</td><td>人工推进（或自动置已解决）</td></tr>
                  <tr><td><b>会被同步覆盖吗</b></td><td>不会</td><td>仅「待处理」且 DTrack 不再报告时自动置为「已解决」</td></tr>
                </tbody>
              </table>

              <h3>典型工作流</h3>
              <div class="workflow-steps">
                <div class="step"><span class="step-num">1</span><b>导入/同步</b>：新漏洞进入系统，分析=未分析，状态=待处理</div>
                <div class="step"><span class="step-num">2</span><b>分析</b>：确认漏洞是否真实影响 → 受影响 / 不受影响 / 误报，并填写分析说明</div>
                <div class="step"><span class="step-num">3</span><b>分配与关联</b>：指定负责人跟进，受影响项关联研发工单</div>
                <div class="step"><span class="step-num">4</span><b>处置与记录</b>：升级组件或回移植补丁 → 状态改为处理中，并在修复记录中登记 Patch 详情</div>
                <div class="step"><span class="step-num">5</span><b>关闭</b>：确认发布/验证通过 → 已解决 → 已关闭</div>
              </div>

              <div class="help-note">
                <b>分析结论不会被自动修改</b>：无论数据同步如何运行，人工填写的分析判定（受影响/不受影响/误报）、分析说明与修复记录都不会被系统覆盖。
              </div>
            </div>
          </a-tab-pane>

          <!-- 数据同步 -->
          <a-tab-pane key="sync" title="数据同步">
            <div class="tab-body">
              <h3>同步机制</h3>
              <table class="help-table">
                <thead>
                  <tr><th>项目</th><th>说明</th></tr>
                </thead>
                <tbody>
                  <tr><td><b>同步频率</b></td><td>每天早上 9:00 自动执行，也可在系统设置中手动触发</td></tr>
                  <tr><td><b>数据来源</b></td><td>Dependency-Track（漏洞清单 + CVSS）+ FIRST（EPSS）+ CISA（KEV）</td></tr>
                  <tr><td><b>通知方式</b></td><td>同步完成后如有变更，自动发送邮件报告</td></tr>
                </tbody>
              </table>

              <h3>每次同步会做什么</h3>
              <div class="sync-actions">
                <div class="action add"><b>新增</b>：Dependency-Track 新发现的 CVE 自动录入</div>
                <div class="action update"><b>更新</b>：CVSS / EPSS / KEV 有变化时刷新并重算严重程度</div>
                <div class="action resolve"><b>置已解决</b>：DTrack 不再报告的待处理漏洞自动标记为已解决</div>
                <div class="action desc"><b>补全</b>：补充 DTrack 官方漏洞描述与组件信息</div>
              </div>

              <h3>受保护的人工字段（永不覆盖）</h3>
              <div class="protected-list">
                <span class="protected">分析结论（受影响 / 不受影响 / 误报）</span>
                <span class="protected">人工处置状态（处理中 / 已解决 / 已关闭）</span>
                <span class="protected">负责人与关联工单</span>
                <span class="protected">分析说明与修复记录</span>
              </div>
            </div>
          </a-tab-pane>

          <!-- 筛选技巧 -->
          <a-tab-pane key="tips" title="筛选与研判技巧">
            <div class="tab-body">
              <h3>常用筛选组合</h3>
              <table class="help-table">
                <thead>
                  <tr><th>场景</th><th>筛选条件</th></tr>
                </thead>
                <tbody>
                  <tr><td>优先处置队列</td><td>点击顶部「待分析 (E+C)」快捷视图，或筛选 严重程度=紧急+严重 + 分析=未分析</td></tr>
                  <tr><td>我的待办</td><td>点击「我的待办」快捷视图（负责人=当前用户 + 状态=待处理）</td></tr>
                  <tr><td>在野利用风险</td><td>KEV=Yes，或 EPSS≥0.5</td></tr>
                  <tr><td>同 CVE 跨资产同步</td><td>打开任意 CVE 抽屉，在「同 CVE 其他受影响资产」勾选同版本资产一键同步结论</td></tr>
                  <tr><td>连续研判快捷键</td><td>在漏洞详情抽屉中按 <code>J</code> 下一条 / <code>K</code> 上一条；任意页面按 <code>Ctrl+K</code> 快速搜索 CVE</td></tr>
                  <tr><td>某资产的全部漏洞</td><td>点击左侧栏「资产视图」中的目标资产，或从资产管理页点击漏洞数下钻</td></tr>
                  <tr><td>客户反馈的漏洞</td><td>点击「客户反馈」快捷视图</td></tr>
                  <tr><td>某组件的全部漏洞</td><td>在筛选栏搜索组件名（如 openssl——组件升级评估必备）</td></tr>
                </tbody>
              </table>

              <h3>筛选字段与列显示</h3>
              <p>工具栏提供<b>「筛选字段」</b>与<b>「列显示」</b>按钮，可按个人习惯自由开关 15 个筛选字段及 CVSS / EPSS / 工单 / 渠道 / 组件扩展列，配置自动保存在本地浏览器。</p>
            </div>
          </a-tab-pane>
        </a-tabs>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'

defineOptions({ name: 'HelpView' })
const activeTab = ref('severity')

const channels = [
  { name: 'SCA', label: '组件分析', desc: 'Dependency-Track 组件依赖分析自动发现（同步自动标记）' },
  { name: 'SCANNER', label: '漏洞扫描', desc: '各类扫描工具发现（Nessus / Goby 等，明细中记录工具名）' },
  { name: 'PENTEST', label: '渗透测试', desc: '内部或外部渗透测试报告' },
  { name: 'CUSTOMER_FEEDBACK', label: '客户反馈', desc: '客户上报的漏洞（明细中记录客户信息）' },
  { name: 'INTERNAL_REPORT', label: '内部反馈', desc: '员工/研发团队上报' },
  { name: 'EXTERNAL_REPORT', label: '外部报告', desc: '安全研究者、CNVD 等第三方通报' },
  { name: 'ADVISORY', label: '通告监测', desc: '主动跟踪厂商安全通告发现（如上游安全公告）' },
  { name: 'MANUAL_REVIEW', label: '安全排查', desc: '安全团队主动自查/代码审计发现' }
]

const bands = [
  { label: '紧急', name: 'EMERGENCY', desc: '已知在野利用（KEV），或 CVSS ≥ 9.0 且 EPSS > 0.5（双重高危信号）' },
  { label: '严重', name: 'CRITICAL', desc: 'CVSS ≥ 9.0 且 EPSS ≤ 0.5 且非 KEV（技术严重但利用概率较低）' },
  { label: '高危', name: 'HIGH', desc: 'CVSS 7.0–8.9，或 EPSS > 0.5（利用概率高）' },
  { label: '中危', name: 'MEDIUM', desc: 'CVSS 4.0–6.9 且 EPSS ≤ 0.5 且非 KEV' },
  { label: '低危', name: 'LOW', desc: 'CVSS < 4.0' }
]
</script>

<style scoped>
.help-view {
  padding: 0;
}
.plane-page-shell {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-xl);
  box-shadow: var(--shadow-xs);
  overflow: hidden;
}
.plane-page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 20px;
  border-bottom: 1px solid var(--border-subtle);
}
.header-title-group {
  display: flex;
  align-items: baseline;
  gap: 12px;
  flex-wrap: wrap;
}
.page-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
}
.help-header-desc {
  font-size: 12.5px;
  color: var(--text-muted);
}
.help-tabs-body {
  padding: 8px 20px 24px;
}
.tab-body {
  padding: 8px 4px;
  max-width: 820px;
}
.tab-body h3 {
  margin: 20px 0 10px 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
}
.tab-body h3:first-child {
  margin-top: 6px;
}
.tab-body p {
  font-size: 13px;
  color: var(--text-secondary);
  line-height: 1.7;
  margin: 0 0 10px 0;
}
.tab-body code {
  font-family: var(--font-mono);
  font-size: 11.5px;
  background: var(--bg-subtle);
  border: 1px solid var(--border);
  padding: 1px 5px;
  border-radius: 4px;
  color: var(--text-primary);
}
.help-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
  margin: 8px 0 14px;
  border: 1px solid var(--border);
  border-radius: 8px;
  overflow: hidden;
}
.help-table th {
  background: #fafbfc;
  padding: 9px 12px;
  text-align: left;
  border-bottom: 1px solid var(--border);
  color: var(--text-muted);
  font-size: 12px;
  font-weight: 600;
}
.help-table td {
  padding: 9px 12px;
  border-bottom: 1px solid var(--border-subtle);
  color: var(--text-secondary);
}
.help-table tbody tr:last-child td {
  border-bottom: none;
}
.band-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 10px 0 14px;
}
.band-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 6px 10px;
  border: 1px solid var(--border-subtle);
  border-radius: 6px;
  background: #fafbfc;
}
.help-band-badge {
  min-width: 64px;
  justify-content: center;
  flex-shrink: 0;
}
.band-desc {
  font-size: 13px;
  color: var(--text-secondary);
}
.help-note {
  background: #f8fafc;
  border: 1px solid var(--border);
  border-left: 3px solid var(--primary-600);
  border-radius: 6px;
  padding: 11px 14px;
  font-size: 12.5px;
  color: var(--text-secondary);
  margin: 14px 0;
  line-height: 1.65;
}
.workflow-steps {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 10px 0 14px;
}
.step {
  display: flex;
  align-items: baseline;
  gap: 10px;
  background: #fafbfc;
  border: 1px solid var(--border-subtle);
  border-radius: 6px;
  padding: 9px 14px;
  font-size: 13px;
  color: var(--text-secondary);
}
.step-num {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: var(--primary-50);
  color: var(--primary-600);
  font-size: 11px;
  font-weight: 600;
  flex-shrink: 0;
}
.sync-actions {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin: 10px 0 14px;
}
.action {
  padding: 8px 14px;
  font-size: 13px;
  color: var(--text-secondary);
  background: #fafbfc;
  border-radius: 6px;
  border-left: 3px solid transparent;
}
.action.add { border-left-color: var(--sev-emergency); }
.action.update { border-left-color: var(--sev-critical); }
.action.resolve { border-left-color: var(--sev-low); }
.action.desc { border-left-color: var(--sev-medium); }
.protected-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 10px 0;
}
.protected {
  background: #f0fdf4;
  border: 1px solid #bbf7d0;
  border-radius: 6px;
  padding: 5px 12px;
  font-size: 12.5px;
  color: #166534;
}
</style>
