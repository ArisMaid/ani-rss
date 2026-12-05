<template>
  <el-dialog
      :model-value="modelValue"
      :title="campaignForm.id ? '编辑自动订阅任务' : '新增自动订阅任务'"
      center
      @update:model-value="v => $emit('update:modelValue', v)">
    <el-scrollbar class="dialog-scroll" always>
      <div class="dialog-body">
        <el-form label-width="auto">
          <el-form-item label="任务名称">
            <el-input v-model="campaignForm.name" aria-label="订阅名称" placeholder="例如：自动追当季新番 / 2026 年秋季动画"/>
          </el-form-item>
          <el-form-item label="范围模式">
            <el-radio-group v-model="campaignForm.scopeMode" @change="$emit('change-scope-mode')">
              <el-radio-button value="CURRENT_SEASON">自动追当季</el-radio-button>
              <el-radio-button value="QUARTER">指定季度</el-radio-button>
              <el-radio-button value="DATE_RANGE">自定义时间段</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="执行策略">
            <el-radio-group v-model="campaignForm.actionMode">
              <el-radio value="AUTO_UPGRADE">持续自动洗版（完结降频洗终版）</el-radio>
              <el-radio value="ARCHIVE_ONCE">仅下载最优一次（不反复洗版）</el-radio>
            </el-radio-group>
          </el-form-item>

          <template v-if="campaignForm.scopeMode === 'CURRENT_SEASON' || campaignForm.scopeMode === 'QUARTER'">
            <el-form-item v-if="campaignForm.scopeMode === 'QUARTER'" label="年份与季度">
              <div class="season-controls">
                <el-select v-model="campaignForm.mikanYear" aria-label="订阅年份" placeholder="选择年份" filterable :loading="seasonLoading" @change="$emit('change-mikan-year')">
                  <el-option v-for="year in mikanYears" :key="year" :label="`${year} 年`" :value="year"/>
                </el-select>
                <el-select v-model="campaignForm.mikanSeason" aria-label="订阅季度" placeholder="选择季度" :loading="seasonLoading" @change="$emit('load-mikan-preview')">
                  <el-option v-for="s in mikanQuarters" :key="s.season" :label="seasonLabels[s.season]" :value="s.season"/>
                </el-select>
                <el-button bg text :loading="seasonLoading" @click="$emit('load-mikan-seasons')">刷新目录</el-button>
              </div>
            </el-form-item>
            <el-form-item v-else label="当季跟随">
              <div class="inline-row">
                <el-text size="small" type="info">
                  随 Mikan 换季自动纳入新番{{ campaignForm.mikanYear && campaignForm.mikanSeason ? `（当前：${campaignForm.mikanYear} 年${campaignForm.mikanSeason}季）` : '' }}
                </el-text>
                <el-button bg text size="small" :loading="seasonLoading" @click="$emit('load-mikan-seasons')">刷新当季</el-button>
              </div>
            </el-form-item>
            <el-alert v-if="seasonError" :title="seasonError" :type="editingUnchangedQuarter ? 'warning' : 'error'" :closable="false" show-icon/>
          </template>

          <template v-else>
            <el-form-item label="日期范围">
              <div class="season-controls">
                <el-date-picker v-model="campaignForm.startDate" aria-label="开始日期" value-format="YYYY-MM-DD" placeholder="开始日期" @change="$emit('sync-date-action')"/>
                <el-date-picker v-model="campaignForm.endDate" aria-label="结束日期" value-format="YYYY-MM-DD" placeholder="结束日期" @change="$emit('sync-date-action')"/>
              </div>
            </el-form-item>
            <el-form-item label="作品类型">
              <el-select v-model="campaignForm.allowedTypes" multiple clearable placeholder="留空表示不限类型">
                <el-option v-for="t in subjectTypeOptions" :key="t" :value="t" :label="t"/>
              </el-select>
            </el-form-item>
          </template>

          <el-form-item label="质量规则">
            <el-select v-model="campaignForm.policyId" clearable placeholder="使用全局默认规则">
              <el-option v-for="p in policyRows" :key="p.id" :label="p.name" :value="p.id"/>
            </el-select>
          </el-form-item>
          <el-alert v-if="missingEffectivePolicy" title="请先选择质量规则，或在“质量规则”页保存并设为全局默认。" type="warning" :closable="false" show-icon/>

          <el-form-item label="输出目标">
            <el-select v-model="campaignForm.libraryId" aria-label="输出目标">
              <el-option value="LOCAL" label="本地媒体目录（无需 Emby）"/>
              <el-option v-for="id in settings?.libraryIds || []" :key="id" :value="id" :label="`Emby 库：${id}`"/>
              <el-option value="UNASSIGNED" label="仅订阅监测（暂不下载）"/>
            </el-select>
          </el-form-item>
          <el-alert v-if="campaignForm.libraryId === 'LOCAL' && !hasLocalRoots" title="尚未配置本地根目录，请先在“基础设置”中保存 TV / 剧场版根目录。" type="error" :closable="false" show-icon/>

          <el-form-item label="启用任务">
            <el-switch v-model="campaignForm.enabled"/>
          </el-form-item>
        </el-form>

        <el-collapse>
          <el-collapse-item
              v-if="campaignForm.scopeMode === 'CURRENT_SEASON' || campaignForm.scopeMode === 'QUARTER'"
              :title="`Mikan 季度目录挑选（已选 ${selectedSeasonCount} / ${seasonEntries.length} 部）`"
              name="preview">
            <div v-loading="previewLoading" class="preview-box">
              <el-alert v-if="previewError" :title="previewError" type="warning" :closable="false"/>
              <el-table v-else :data="seasonEntries" row-key="mikanId" size="small" max-height="260" empty-text="刷新目录后可逐部取消勾选不需要的番剧">
                <el-table-column label="订阅" width="64">
                  <template #default="{ row }">
                    <el-checkbox
                        :model-value="!isMikanTitleExcluded(row.mikanId)"
                        :aria-label="`订阅${row.title}`"
                        :disabled="busy"
                        @change="value => $emit('set-campaign-title', row, value)"/>
                  </template>
                </el-table-column>
                <el-table-column prop="title" label="作品" min-width="180" show-overflow-tooltip/>
                <el-table-column prop="category" label="更新日" width="96"/>
                <el-table-column label="来源" width="76">
                  <template #default="{ row }"><a :href="row.url" target="_blank" rel="noopener noreferrer" class="source-link">Mikan</a></template>
                </el-table-column>
              </el-table>
            </div>
          </el-collapse-item>
          <el-collapse-item title="高级选项（Bangumi 补充与任务优先级）" name="advanced">
            <el-form label-width="auto">
              <el-form-item v-if="campaignForm.scopeMode !== 'DATE_RANGE'" label="叠加 Bangumi 补充">
                <el-switch v-model="campaignForm.includeBangumiSupplement"/>
                <el-text size="small" type="info" class="ml-8">默认关闭；仅按 Mikan 季度番表精准托管</el-text>
              </el-form-item>
              <el-form-item label="任务优先级">
                <el-input-number v-model="campaignForm.priority"/>
                <el-text size="small" type="info" class="ml-8">数值越大越优先归属同一番剧</el-text>
              </el-form-item>
            </el-form>
          </el-collapse-item>
        </el-collapse>
      </div>
    </el-scrollbar>
    <template #footer>
      <el-button :disabled="busy" @click="$emit('update:modelValue', false)">取消</el-button>
      <el-button :loading="busy" type="primary" :disabled="!canSaveCampaign" @click="$emit('save')">保存订阅</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { seasonLabels, subjectTypeOptions } from '@/js/upgrade.js'

defineProps({
  modelValue: { type: Boolean, default: false },
  campaignForm: { type: Object, required: true },
  settings: { type: Object, default: null },
  policyRows: { type: Array, default: () => [] },
  mikanYears: { type: Array, default: () => [] },
  mikanQuarters: { type: Array, default: () => [] },
  seasonEntries: { type: Array, default: () => [] },
  selectedSeasonCount: { type: Number, default: 0 },
  seasonLoading: { type: Boolean, default: false },
  previewLoading: { type: Boolean, default: false },
  seasonError: { type: String, default: '' },
  previewError: { type: String, default: '' },
  editingUnchangedQuarter: { type: Boolean, default: false },
  missingEffectivePolicy: { type: Boolean, default: false },
  hasLocalRoots: { type: Boolean, default: false },
  canSaveCampaign: { type: Boolean, default: false },
  isMikanTitleExcluded: { type: Function, required: true },
  busy: { type: Boolean, default: false }
})

defineEmits([
  'update:modelValue', 'change-scope-mode', 'change-mikan-year',
  'load-mikan-seasons', 'load-mikan-preview', 'sync-date-action',
  'set-campaign-title', 'save'
])
</script>

<style scoped>
.dialog-scroll { max-height: 66vh; }
.dialog-body { padding: 4px 12px 12px 4px; display: flex; flex-direction: column; gap: 12px; }
.season-controls { display: flex; flex-wrap: wrap; gap: 8px; width: 100%; }
.season-controls :deep(.el-select), .season-controls :deep(.el-date-editor) { flex: 1; min-width: 140px; }
.inline-row { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; width: 100%; }
.preview-box { padding-top: 4px; }
.source-link { color: var(--el-color-primary); text-decoration: none; }
.source-link:hover { text-decoration: underline; }
.ml-8 { margin-left: 8px; }
</style>
