<template>
  <el-scrollbar class="upgrade-scrollbar" always>
    <div class="tab-scroll-content">
      <section class="mode-strip">
        <div class="mode-strip-main">
          <div class="mode-strip-title">
            <h3>运行模式</h3>
            <el-radio-group
                :model-value="currentMode"
                :disabled="busy"
                size="small"
                @change="value => $emit('set-mode', value)">
              <el-radio-button value="OFF">关闭</el-radio-button>
              <el-radio-button value="LEGACY">原版洗版</el-radio-button>
              <el-radio-button value="AUTOMATIC">自动洗版</el-radio-button>
            </el-radio-group>
            <el-tag v-if="status.commitInProgress" type="warning" size="small">文件提交收敛中</el-tag>
          </div>
          <div class="env-chips">
            <el-tag size="small" :type="settings?.mediaSourceMode === 'EMBY' ? 'primary' : 'info'">
              {{ settings?.mediaSourceMode === 'EMBY' ? 'Emby 增强' : '本地目录' }}
            </el-tag>
            <el-tag size="small" :type="hasLocalRoots || settings?.mediaSourceMode === 'EMBY' ? 'success' : 'warning'">
              {{ hasLocalRoots || settings?.mediaSourceMode === 'EMBY' ? '目录已就绪' : '待配置目录' }}
            </el-tag>
            <el-tag size="small" :type="defaultPolicyName ? 'success' : 'warning'">
              {{ defaultPolicyName ? `默认规则：${defaultPolicyName}` : '待设默认规则' }}
            </el-tag>
            <el-tag size="small" :type="status.dependencies?.ffprobe && status.dependencies?.ffmpeg ? 'success' : 'danger'">
              {{ status.dependencies?.ffprobe && status.dependencies?.ffmpeg ? 'ffprobe/ffmpeg 可用' : '缺少 ffprobe/ffmpeg' }}
            </el-tag>
            <el-tag v-if="status.aiEnabled" size="small" type="primary">
              AI 辅助 {{ status.aiUsage?.requests || 0 }}/{{ settings?.aiDailyRequests || 0 }}
            </el-tag>
          </div>
        </div>
        <div class="mode-strip-actions">
          <el-button bg text size="small" @click="$emit('open-diagnostics')">诊断与预演</el-button>
          <el-button v-if="!hasLocalRoots && settings?.mediaSourceMode !== 'EMBY'" type="primary" size="small" @click="$emit('goto-tab', 'settings')">
            前往配置目录
          </el-button>
        </div>
      </section>

      <el-alert
          v-if="currentMode === 'AUTOMATIC'"
          title="新版验证并安装成功后会自动删除被替换的旧版文件（无法从本地恢复）；可在作品详情中为特定文件开启保护。"
          type="warning"
          :closable="false"
          show-icon/>

      <div class="metric-grid">
        <div class="metric-item clickable" @click="$emit('goto-targets', 'ALL')">
          <div class="metric-icon icon-primary"><el-icon><Collection/></el-icon></div>
          <div>
            <el-text size="small" type="info">追踪作品</el-text>
            <div class="metric-value">{{ status.coverageMetrics?.totalTargets || 0 }}</div>
          </div>
        </div>
        <div class="metric-item clickable" @click="$emit('goto-jobs', 'ACTIVE')">
          <div class="metric-icon icon-info"><el-icon><Download/></el-icon></div>
          <div>
            <el-text size="small" type="info">进行中任务</el-text>
            <div class="metric-value">{{ activeJobCount }}</div>
          </div>
        </div>
        <div class="metric-item clickable" @click="$emit('goto-jobs', 'COMPLETED')">
          <div class="metric-icon icon-success"><el-icon><CircleCheck/></el-icon></div>
          <div>
            <el-text size="small" type="info">已完成洗版</el-text>
            <div class="metric-value">{{ status.jobs?.COMPLETED || 0 }}</div>
          </div>
        </div>
        <div class="metric-item clickable" @click="$emit('goto-jobs', 'ATTENTION')">
          <div class="metric-icon icon-warning"><el-icon><Warning/></el-icon></div>
          <div>
            <el-text size="small" type="info">待人工处理</el-text>
            <div class="metric-value">{{ attentionJobCount }}</div>
          </div>
        </div>
      </div>

      <section class="panel-section">
        <div class="section-heading">
          <div>
            <h3>自动订阅任务</h3>
            <el-text size="small" type="info">支持自动追当季、指定季度或自定义时间段；当季默认持续洗版，往季默认下载最优一次。</el-text>
          </div>
          <el-button type="primary" icon="Plus" @click="$emit('new-campaign')">新增订阅任务</el-button>
        </div>

        <el-empty v-if="!campaignRows.length" description="还没有自动订阅任务，点击下方按钮立即开启追番或自动洗版">
          <el-button type="primary" icon="Plus" @click="$emit('new-campaign')">新建首个自动订阅</el-button>
        </el-empty>

        <el-table v-else :data="campaignRows" class="native-table" stripe>
          <el-table-column prop="name" label="任务名称" min-width="160" show-overflow-tooltip/>
          <el-table-column label="订阅范围" min-width="180">
            <template #default="{ row }">{{ campaignScopeSummary(row) }}</template>
          </el-table-column>
          <el-table-column label="执行策略" width="145">
            <template #default="{ row }">
              <el-tag size="small" :type="effectiveActionMode(row) === 'AUTO_UPGRADE' ? 'primary' : 'info'">
                {{ actionModeLabels[effectiveActionMode(row)] || effectiveActionMode(row) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="输出目标" min-width="135" show-overflow-tooltip>
            <template #default="{ row }">{{ libraryLabel(row.libraryId) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="84">
            <template #default="{ row }">
              <el-tag size="small" :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '运行中' : '已暂停' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="210" align="right">
            <template #default="{ row }">
              <div class="row-actions">
                <el-button bg text size="small" :disabled="!row.enabled || busy" @click="$emit('scan-campaign', row)">扫描</el-button>
                <el-button bg text size="small" @click="$emit('edit-campaign', row)">编辑</el-button>
                <el-dropdown trigger="click" @command="cmd => handleCommand(cmd, row)">
                  <el-button bg text circle size="small" aria-label="更多操作">
                    <el-icon><MoreFilled/></el-icon>
                  </el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="toggle" :disabled="busy">{{ row.enabled ? '暂停任务' : '启用任务' }}</el-dropdown-item>
                      <el-dropdown-item command="delete" :disabled="busy" divided>
                        <el-text type="danger">删除任务</el-text>
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </section>
    </div>
  </el-scrollbar>
</template>

<script setup>
import { computed } from 'vue'
import { CircleCheck, Collection, Download, MoreFilled, Warning } from '@element-plus/icons-vue'
import { actionModeLabels, campaignScopeSummary, effectiveActionMode, libraryLabel } from '@/js/upgrade.js'

const props = defineProps({
  status: { type: Object, default: () => ({}) },
  settings: { type: Object, default: null },
  campaignRows: { type: Array, default: () => [] },
  policyRows: { type: Array, default: () => [] },
  hasLocalRoots: { type: Boolean, default: false },
  busy: { type: Boolean, default: false }
})

const emit = defineEmits([
  'set-mode', 'new-campaign', 'edit-campaign', 'scan-campaign',
  'toggle-campaign', 'delete-campaign', 'open-diagnostics',
  'goto-tab', 'goto-targets', 'goto-jobs'
])

const currentMode = computed(() => props.status?.mode?.mode || 'OFF')
const defaultPolicyName = computed(() => {
  const id = props.settings?.defaultPolicyId
  if (!id) return ''
  return props.policyRows.find(p => p.id === id)?.name || ''
})
const activeJobCount = computed(() => {
  const jobs = props.status?.jobs || {}
  return (jobs.QUEUED || 0) + (jobs.DOWNLOADING || 0) + (jobs.VERIFYING || 0) + (jobs.READY_TO_COMMIT || 0) + (jobs.INSTALLING || 0) + (jobs.CLEANING_OLD || 0)
})
const attentionJobCount = computed(() => {
  const jobs = props.status?.jobs || {}
  return (jobs.CLEANUP_PENDING || 0) + (jobs.NEEDS_REVIEW || 0) + (jobs.FAILED || 0)
})

function handleCommand(cmd, row) {
  if (cmd === 'toggle') emit('toggle-campaign', row)
  else if (cmd === 'delete') emit('delete-campaign', row)
}
</script>

<style scoped>
.upgrade-scrollbar { height: 100%; }
.tab-scroll-content { width: min(100%, 1180px); min-width: 0; margin: 0 auto; padding: 20px 24px 36px; display: flex; flex-direction: column; gap: 16px; }
.mode-strip { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; padding: 14px 16px; border-radius: 10px; background: var(--el-fill-color-light); }
.mode-strip-main { display: flex; flex-direction: column; gap: 8px; }
.mode-strip-title { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; }
.mode-strip-title h3 { margin: 0; font-size: 15px; font-weight: 600; }
.env-chips { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.mode-strip-actions { display: flex; align-items: center; gap: 8px; }
.metric-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.metric-item { display: flex; align-items: center; gap: 12px; padding: 14px; border-radius: 10px; background: var(--el-fill-color-lighter); border: 1px solid var(--el-border-color-lighter); transition: border-color 0.2s; }
.metric-item.clickable { cursor: pointer; }
.metric-item.clickable:hover { border-color: var(--el-color-primary-light-5); }
.metric-icon { width: 38px; height: 38px; border-radius: 10px; display: flex; align-items: center; justify-content: center; font-size: 18px; flex-shrink: 0; }
.icon-primary { background: var(--el-color-primary-light-9); color: var(--el-color-primary); }
.icon-info { background: var(--el-color-info-light-9); color: var(--el-color-info); }
.icon-success { background: var(--el-color-success-light-9); color: var(--el-color-success); }
.icon-warning { background: var(--el-color-warning-light-9); color: var(--el-color-warning); }
.metric-value { font-size: 22px; font-weight: 700; line-height: 1.25; margin-top: 2px; }
.panel-section { padding-top: 8px; }
.section-heading { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; margin-bottom: 14px; }
.section-heading h3 { margin: 0 0 2px; font-size: 15px; font-weight: 600; }
.native-table { border: 1px solid var(--el-border-color-lighter); border-radius: 10px; overflow: hidden; }
.row-actions { display: inline-flex; align-items: center; gap: 4px; }
@media (max-width: 900px) { .metric-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 700px) { .tab-scroll-content { padding: 16px 8px 28px; } }
</style>
