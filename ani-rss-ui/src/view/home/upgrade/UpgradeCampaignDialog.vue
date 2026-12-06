<template>
  <el-dialog
      :model-value="modelValue"
      :title="campaignForm.id ? '编辑自动订阅任务' : '新增自动订阅任务'"
      top="6vh"
      center
      @update:model-value="v => $emit('update:modelValue', v)">
    <el-scrollbar max-height="66vh" always>
      <div class="dialog-body">
        <el-form label-width="auto">
          <el-form-item label="任务名称">
            <el-input v-model="campaignForm.name" aria-label="订阅名称" placeholder="例如：2026 年夏秋番自动洗版"/>
          </el-form-item>
          <el-form-item label="范围模式">
            <el-radio-group v-model="campaignForm.scopeMode" @change="$emit('change-scope-mode')">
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

          <template v-if="campaignForm.scopeMode === 'QUARTER'">
            <el-form-item label="选择季度">
              <div class="season-controls">
                <el-select
                    :model-value="selectedQuarterKeys"
                    multiple
                    filterable
                    collapse-tags
                    collapse-tags-tooltip
                    :max-collapse-tags="3"
                    aria-label="订阅季度"
                    placeholder="可多选一个或多个季度"
                    :loading="seasonLoading"
                    class="quarter-select"
                    @change="keys => $emit('change-quarters', keys)">
                  <el-option
                      v-for="opt in quarterOptions"
                      :key="opt.key"
                      :value="opt.key"
                      :label="opt.label"/>
                </el-select>
                <el-button bg text :loading="seasonLoading" @click="$emit('load-mikan-seasons')">刷新目录</el-button>
              </div>
            </el-form-item>
            <el-alert v-if="seasonError" :title="seasonError" :type="editingUnchangedQuarter ? 'warning' : 'error'" :closable="false" show-icon/>

            <el-form-item label="季度目录挑选">
              <div class="catalog-summary" v-loading="previewLoading">
                <div class="catalog-summary-info">
                  <el-tag size="small" type="primary">已选 {{ selectedSeasonCount }} / {{ seasonEntries.length }} 部</el-tag>
                  <el-tag v-if="seasonEntries.length - selectedSeasonCount > 0" size="small" type="warning">
                    已排除 {{ seasonEntries.length - selectedSeasonCount }} 部
                  </el-tag>
                  <el-text v-if="previewError" size="small" type="warning">{{ previewError }}</el-text>
                  <el-text v-else-if="!seasonEntries.length" size="small" type="info">选择季度后可按季度、更新日与关键词批量挑选</el-text>
                </div>
                <el-button
                    bg
                    text
                    type="primary"
                    size="small"
                    :disabled="!seasonEntries.length"
                    @click="catalogPickerDialog = true">
                  展开目录挑选
                </el-button>
              </div>
            </el-form-item>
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

  <el-dialog
      v-model="catalogPickerDialog"
      title="Mikan 季度目录挑选"
      class="el-dialog-auto-width"
      top="5vh"
      append-to-body
      center>
    <div class="picker-toolbar">
      <el-input
          v-model="pickerKeyword"
          clearable
          size="small"
          placeholder="搜索番剧名称..."
          class="picker-search"/>
      <div class="picker-status-pills">
        <el-button
            v-for="st in statusTabs"
            :key="st.key"
            size="small"
            :type="pickerStatus === st.key ? 'primary' : ''"
            :bg="pickerStatus !== st.key"
            :text="pickerStatus !== st.key"
            @click="pickerStatus = st.key">
          {{ st.label }}
        </el-button>
      </div>
      <div class="picker-batch-actions">
        <el-button bg text size="small" :disabled="busy || !filteredEntries.length" @click="batchSetVisible(true)">全选当前 ({{ filteredEntries.length }})</el-button>
        <el-button bg text size="small" type="warning" :disabled="busy || !filteredEntries.length" @click="batchSetVisible(false)">取消当前</el-button>
      </div>
    </div>

    <div v-if="quarterTags.length > 1" class="picker-day-pills">
      <el-button
          size="small"
          :type="pickerQuarter === 'ALL' ? 'primary' : ''"
          :bg="pickerQuarter !== 'ALL'"
          :text="pickerQuarter !== 'ALL'"
          @click="pickerQuarter = 'ALL'">
        全部已选季度 ({{ seasonEntries.length }})
      </el-button>
      <el-button
          v-for="q in quarterTags"
          :key="q"
          size="small"
          :type="pickerQuarter === q ? 'primary' : ''"
          :bg="pickerQuarter !== q"
          :text="pickerQuarter !== q"
          @click="pickerQuarter = q">
        {{ q }}
      </el-button>
    </div>

    <div v-if="dayCategories.length > 1" class="picker-day-pills">
      <el-button
          size="small"
          :type="pickerDay === 'ALL' ? 'primary' : ''"
          :bg="pickerDay !== 'ALL'"
          :text="pickerDay !== 'ALL'"
          @click="pickerDay = 'ALL'">
        全部更新日
      </el-button>
      <el-button
          v-for="day in dayCategories"
          :key="day"
          size="small"
          :type="pickerDay === day ? 'primary' : ''"
          :bg="pickerDay !== day"
          :text="pickerDay !== day"
          @click="pickerDay = day">
        {{ day }}
      </el-button>
    </div>

    <el-scrollbar max-height="58vh" always>
      <div class="picker-scroll-body">
        <el-empty v-if="!filteredEntries.length" description="当前筛选条件下没有匹配的番剧"/>
        <div v-else class="catalog-grid">
          <div
              v-for="row in filteredEntries"
              :key="row.mikanId"
              class="catalog-item"
              :class="{ excluded: isMikanTitleExcluded(row.mikanId) }"
              @click="toggleEntry(row)">
            <el-checkbox
                :model-value="!isMikanTitleExcluded(row.mikanId)"
                :aria-label="`订阅${row.title}`"
                :disabled="busy"
                @click.stop
                @change="value => $emit('set-campaign-title', row, value)"/>
            <div class="catalog-item-main">
              <div class="catalog-item-title" :title="row.title">{{ row.title }}</div>
              <div class="catalog-item-meta">
                <div class="meta-tags">
                  <el-tag v-for="q in (row.quarterLabels || [])" :key="q" size="small" type="primary">{{ q }}</el-tag>
                  <el-tag v-if="row.category" size="small" type="info">{{ row.category }}</el-tag>
                </div>
                <a :href="row.url" target="_blank" rel="noopener noreferrer" class="source-link" @click.stop>Mikan ↗</a>
              </div>
            </div>
          </div>
        </div>
      </div>
    </el-scrollbar>

    <template #footer>
      <div class="picker-footer">
        <el-text size="small" type="info">
          共 {{ seasonEntries.length }} 部 · 已选 {{ selectedSeasonCount }} 部 · 已排除 {{ seasonEntries.length - selectedSeasonCount }} 部
        </el-text>
        <el-button type="primary" @click="catalogPickerDialog = false">完成挑选</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { subjectTypeOptions } from '@/js/upgrade.js'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  campaignForm: { type: Object, required: true },
  settings: { type: Object, default: null },
  policyRows: { type: Array, default: () => [] },
  quarterOptions: { type: Array, default: () => [] },
  selectedQuarterKeys: { type: Array, default: () => [] },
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

const emit = defineEmits([
  'update:modelValue', 'change-scope-mode', 'change-quarters',
  'load-mikan-seasons', 'sync-date-action', 'set-campaign-title', 'save'
])

const catalogPickerDialog = ref(false)
const pickerKeyword = ref('')
const pickerQuarter = ref('ALL')
const pickerDay = ref('ALL')
const pickerStatus = ref('ALL')

const statusTabs = [
  { key: 'ALL', label: '全部' },
  { key: 'SELECTED', label: '已选' },
  { key: 'EXCLUDED', label: '已排除' }
]

watch(() => props.modelValue, visible => {
  if (!visible) catalogPickerDialog.value = false
})

watch(catalogPickerDialog, visible => {
  if (visible) {
    pickerKeyword.value = ''
    pickerQuarter.value = 'ALL'
    pickerDay.value = 'ALL'
    pickerStatus.value = 'ALL'
  }
})

const quarterTags = computed(() => {
  const seen = []
  for (const item of props.seasonEntries || []) {
    for (const q of item.quarterLabels || []) {
      if (q && !seen.includes(q)) seen.push(q)
    }
  }
  return seen
})

const dayCategories = computed(() => {
  const seen = []
  for (const item of props.seasonEntries || []) {
    if (item.category && !seen.includes(item.category)) seen.push(item.category)
  }
  return seen
})

const filteredEntries = computed(() => {
  const q = pickerKeyword.value.trim().toLowerCase()
  return (props.seasonEntries || []).filter(row => {
    if (pickerQuarter.value !== 'ALL' && !(row.quarterLabels || []).includes(pickerQuarter.value)) return false
    if (pickerDay.value !== 'ALL' && row.category !== pickerDay.value) return false
    const excluded = props.isMikanTitleExcluded(row.mikanId)
    if (pickerStatus.value === 'SELECTED' && excluded) return false
    if (pickerStatus.value === 'EXCLUDED' && !excluded) return false
    if (!q) return true
    return (row.title || '').toLowerCase().includes(q)
  })
})

function toggleEntry(row) {
  if (props.busy) return
  emit('set-campaign-title', row, props.isMikanTitleExcluded(row.mikanId))
}

function batchSetVisible(included) {
  if (props.busy) return
  for (const row of filteredEntries.value) {
    const currentlyIncluded = !props.isMikanTitleExcluded(row.mikanId)
    if (currentlyIncluded !== included) {
      emit('set-campaign-title', row, included)
    }
  }
}
</script>

<style scoped>
.dialog-body { padding: 4px 14px 16px 4px; display: flex; flex-direction: column; gap: 12px; }
.season-controls { display: flex; flex-wrap: wrap; gap: 8px; width: 100%; }
.quarter-select { flex: 1; min-width: 220px; }
.season-controls :deep(.el-date-editor) { flex: 1; min-width: 140px; }
.catalog-summary { width: 100%; display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; padding: 10px 12px; border-radius: 8px; background: var(--el-fill-color-light); }
.catalog-summary-info { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.source-link { color: var(--el-color-primary); text-decoration: none; font-size: 12px; flex-shrink: 0; }
.source-link:hover { text-decoration: underline; }
.ml-8 { margin-left: 8px; }
.picker-toolbar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; margin-bottom: 10px; }
.picker-search { width: min(240px, 100%); }
.picker-status-pills, .picker-batch-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.picker-day-pills { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; margin-bottom: 10px; }
.picker-scroll-body { padding: 2px 14px 10px 2px; }
.catalog-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
.catalog-item { display: flex; align-items: flex-start; gap: 8px; padding: 10px 12px; border-radius: 8px; background: var(--el-fill-color-lighter); border: 1px solid var(--el-border-color-lighter); cursor: pointer; transition: border-color 0.15s, opacity 0.15s; }
.catalog-item:hover { border-color: var(--el-color-primary-light-5); }
.catalog-item.excluded { opacity: 0.55; }
.catalog-item-main { min-width: 0; flex: 1; display: flex; flex-direction: column; gap: 6px; }
.catalog-item-title { font-size: 13px; line-height: 1.4; font-weight: 500; overflow: hidden; text-overflow: ellipsis; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.catalog-item-meta { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
.meta-tags { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.picker-footer { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; width: 100%; }
@media (max-width: 960px) { .catalog-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 600px) { .catalog-grid { grid-template-columns: 1fr; } }
</style>
