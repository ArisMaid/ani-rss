<template>
  <el-dialog
      :model-value="modelValue"
      :title="policyForm.id ? '编辑质量规则' : '新建质量规则'"
      center
      @update:model-value="v => $emit('update:modelValue', v)">
    <el-scrollbar class="dialog-scroll" always>
      <div class="dialog-body">
        <div class="quick-bar">
          <div class="quick-preset-row">
            <el-select v-model="selectedPreset" filterable placeholder="一键套用场景规则预设..." class="preset-select" @change="applySelectedPreset">
              <el-option v-for="p in presetCatalog.presets || []" :key="p.id" :value="p.id" :label="`${p.category ? `[${p.category}] ` : ''}${p.name}`"/>
            </el-select>
          </div>
          <div class="chip-groups">
            <div v-for="(items, groupName) in groupedParamPresets" :key="groupName" class="chip-group">
              <el-text size="small" type="info" class="chip-group-label">{{ groupName }}</el-text>
              <el-button
                  v-for="p in items"
                  :key="p.id"
                  bg
                  text
                  size="small"
                  :title="p.description"
                  @click="onApplyParam(p)">
                {{ p.name }}
              </el-button>
            </div>
          </div>
        </div>

        <el-form label-width="auto">
          <el-form-item label="规则名称">
            <el-input v-model="policyForm.name" placeholder="例如：当季追更 · 均衡默认"/>
          </el-form-item>

          <el-form-item label="基础硬条件">
            <div class="hard-grid">
              <el-select v-model="policyForm.minimumResolution" class="hard-select">
                <el-option v-for="opt in resolutionOptions" :key="opt.value" :value="opt.value" :label="opt.label"/>
              </el-select>
              <el-select v-model="policyForm.requiredLanguages" multiple collapse-tags collapse-tags-tooltip placeholder="必须包含字幕语言（可选）" class="hard-select">
                <el-option v-for="v in parameterOptions.requiredLanguages" :key="v" :value="v" :label="parameterLabel('requiredLanguages', v)"/>
              </el-select>
              <div class="hard-switches">
                <el-checkbox v-model="policyForm.requireChinese">必须含中文</el-checkbox>
                <el-checkbox v-model="policyForm.requireBilingual">必须双语同屏</el-checkbox>
              </div>
            </div>
          </el-form-item>

          <el-form-item label="比较维度顺序">
            <div class="dim-editor">
              <div class="dim-active-list">
                <div
                    v-for="(d, idx) in policyForm.dimensions"
                    :key="d"
                    class="dim-chip"
                    draggable="true"
                    @dragstart="dragIdx = idx"
                    @dragover.prevent
                    @drop.prevent="moveDim(dragIdx, idx)">
                  <span class="dim-rank">{{ idx + 1 }}</span>
                  <span>{{ dimensionLabels[d] || d }}</span>
                  <el-button text size="small" :disabled="idx === 0" @click="moveDim(idx, idx - 1)">↑</el-button>
                  <el-button text size="small" :disabled="idx === policyForm.dimensions.length - 1" @click="moveDim(idx, idx + 1)">↓</el-button>
                  <el-button text size="small" type="danger" :disabled="policyForm.dimensions.length <= 1" @click="toggleDimension(d, false)">×</el-button>
                </div>
              </div>
              <div v-if="unusedDimensions.length" class="dim-add-row">
                <el-text size="small" type="info">添加维度：</el-text>
                <el-button
                    v-for="d in unusedDimensions"
                    :key="d"
                    bg
                    text
                    size="small"
                    @click="toggleDimension(d, true)">
                  + {{ dimensionLabels[d] || d }}
                </el-button>
              </div>
            </div>
          </el-form-item>

          <el-form-item label="字幕组梯队">
            <div class="tier-editor">
              <div class="tier-toolbar">
                <el-button bg text size="small" :disabled="!presetCatalog.groups?.length" @click="fillFansubTiers">一键按生态填入 {{ presetCatalog.groups?.length || 0 }} 组（分梯队）</el-button>
                <el-button bg text size="small" @click="addTier">+ 新增梯队</el-button>
                <el-button v-if="policyForm.groupTiers?.length" bg text size="small" type="danger" @click="clearTiers">清空梯队</el-button>
              </div>
              <el-text size="small" type="info">同一梯队内的字幕组平级（不会互相洗版，继续比较画质与封装）；高梯队优先于低梯队。</el-text>
              <div v-for="(tier, tIdx) in policyForm.groupTiers" :key="tIdx" class="tier-row">
                <el-tag size="small" :type="tIdx === 0 ? 'primary' : 'info'" class="tier-badge">T{{ tIdx + 1 }}</el-tag>
                <el-select
                    v-model="policyForm.groupTiers[tIdx]"
                    multiple
                    filterable
                    allow-create
                    default-first-option
                    placeholder="搜索字幕组名称或别名..."
                    class="tier-select"
                    :filter-method="query => fansubQuery = query"
                    @visible-change="v => { if (!v) fansubQuery = '' }">
                  <el-option v-for="g in filteredFansubOptions" :key="g.name" :value="g.name" :label="g.name">
                    <span>{{ g.name }}</span>
                    <el-text v-if="g.category" size="small" type="info" class="ml-6">{{ g.category }}</el-text>
                  </el-option>
                </el-select>
                <el-button bg text size="small" type="danger" @click="removeTier(tIdx)">删</el-button>
              </div>
              <div class="allow-block-row">
                <el-select v-model="policyForm.allowedGroups" multiple filterable allow-create default-first-option placeholder="仅允许字幕组（白名单，留空不限）" class="half-select">
                  <el-option v-for="g in presetCatalog.groups || []" :key="g.name" :value="g.name" :label="g.name"/>
                </el-select>
                <el-select v-model="policyForm.blockedGroups" multiple filterable allow-create default-first-option placeholder="禁止字幕组（黑名单）" class="half-select">
                  <el-option v-for="g in presetCatalog.groups || []" :key="g.name" :value="g.name" :label="g.name"/>
                </el-select>
              </div>
            </div>
          </el-form-item>

          <el-form-item label="关键词过滤">
            <div class="keyword-editor">
              <el-select
                  v-model="policyForm.excludeKeywords"
                  multiple
                  filterable
                  allow-create
                  default-first-option
                  placeholder="排除关键词（输入后回车，支持 /正则/）">
                <el-option v-for="chip in quickExcludeChips" :key="chip" :value="chip" :label="chip"/>
              </el-select>
              <div class="quick-chips">
                <el-text size="small" type="info">常用排除：</el-text>
                <el-button
                    v-for="chip in quickExcludeChips"
                    :key="chip"
                    bg
                    text
                    size="small"
                    @click="toggleExcludeChip(chip)">
                  {{ policyForm.excludeKeywords?.includes(chip) ? `✓ ${chip}` : `+ ${chip}` }}
                </el-button>
              </div>
              <el-select
                  v-model="policyForm.includeKeywords"
                  multiple
                  filterable
                  allow-create
                  default-first-option
                  placeholder="必须包含关键词（可选，命中任意一条即通过，支持 /正则/）"/>
            </div>
          </el-form-item>
        </el-form>

        <el-collapse v-model="openPanels">
          <el-collapse-item title="高级维度排序、体积与合集控制" name="advanced">
            <el-form label-width="auto">
              <el-form-item v-for="field in advancedOrderFields" :key="field.key" :label="field.label">
                <el-select v-model="policyForm[field.key]" multiple filterable allow-create default-first-option class="full-width">
                  <el-option v-for="v in parameterOptions[field.key]" :key="v" :value="v" :label="parameterLabel(field.key, v)"/>
                </el-select>
              </el-form-item>
              <el-form-item label="单集体积区间 (MB)">
                <div class="size-row">
                  <el-input-number v-model="policyForm.minEpisodeSizeMb" :min="0" :step="50" placeholder="最小 MB"/>
                  <span>至</span>
                  <el-input-number v-model="policyForm.maxEpisodeSizeMb" :min="0" :step="100" placeholder="最大 MB（0 不限）"/>
                </div>
              </el-form-item>
              <el-form-item label="合集策略">
                <el-select v-model="policyForm.batchPreference" class="full-width">
                  <el-option v-for="(label, val) in batchPreferenceLabels" :key="val" :value="val" :label="label"/>
                </el-select>
              </el-form-item>
              <el-form-item label="允许容器">
                <el-select v-model="policyForm.containers" multiple filterable allow-create class="full-width">
                  <el-option v-for="v in parameterOptions.containers" :key="v" :value="v" :label="v.toUpperCase()"/>
                </el-select>
              </el-form-item>
              <el-form-item label="自定义字幕组别名">
                <div class="pair-editor">
                  <div v-for="(row, idx) in aliasRows" :key="idx" class="pair-row">
                    <el-input v-model="row.key" placeholder="标题中的别名" @input="syncAliases"/>
                    <span>→</span>
                    <el-input v-model="row.value" placeholder="标准字幕组名" @input="syncAliases"/>
                    <el-button bg text size="small" type="danger" @click="removeAliasRow(idx)">删</el-button>
                  </div>
                  <el-button bg text size="small" @click="addAliasRow">+ 添加别名映射</el-button>
                </div>
              </el-form-item>
            </el-form>
          </el-collapse-item>

          <el-collapse-item title="实时种子标题试跑器（粘贴真实标题验证解析与胜出）" name="simulator">
            <div class="sim-box">
              <el-input v-model="simExisting" clearable placeholder="可选：粘贴“当前已有版本”标题（留空按首次下载对比）"/>
              <el-input
                  v-model="simCandidatesText"
                  type="textarea"
                  :rows="4"
                  placeholder="每行粘贴一条候选种子标题，点击下方“运行试跑”查看真实解析结果与胜出排名"/>
              <div class="sim-actions">
                <el-button type="primary" size="small" :loading="simLoading" @click="runSimulate">运行试跑</el-button>
                <el-button bg text size="small" @click="fillSampleTitles">填入典型新番 / BD 示例</el-button>
              </div>
              <el-alert v-if="simError" :title="simError" type="error" :closable="false" show-icon/>
              <el-table v-if="simResult?.results?.length" :data="simResult.results" size="small" class="sim-table" stripe>
                <el-table-column label="排名" width="70">
                  <template #default="{ row }">
                    <el-tag v-if="row.index === simResult.winnerIndex" size="small" type="success">胜出</el-tag>
                    <el-tag v-else-if="row.rank" size="small" type="primary">#{{ row.rank }}</el-tag>
                    <el-tag v-else size="small" :type="statusTagType(row.verdict)">{{ jobLabels[row.verdict] || row.verdict }}</el-tag>
                  </template>
                </el-table-column>
                <el-table-column label="标题与解析标签" min-width="260">
                  <template #default="{ row }">
                    <div class="sim-title">{{ row.title }}</div>
                    <div class="sim-tags">
                      <el-tag v-if="row.parsed?.groups?.length" size="small" type="primary">{{ row.parsed.groups.join(' & ') }}</el-tag>
                      <el-tag v-if="row.parsed?.resolution" size="small" type="info">{{ row.parsed.resolution }}p</el-tag>
                      <el-tag v-if="row.parsed?.languages?.length" size="small" type="success">{{ row.parsed.languages.join('+') }}</el-tag>
                      <el-tag v-if="row.parsed?.sourceType" size="small" type="info">{{ row.parsed.sourceType }}</el-tag>
                      <el-tag v-if="row.parsed?.subtitlePackaging" size="small" type="info">{{ row.parsed.subtitlePackaging }}</el-tag>
                      <el-tag v-if="row.parsed?.subtitleFormat" size="small" type="info">{{ row.parsed.subtitleFormat }}</el-tag>
                      <el-tag v-if="row.parsed?.codec" size="small" type="info">{{ row.parsed.codec }}</el-tag>
                      <el-tag v-if="row.parsed?.bitDepth" size="small" type="info">{{ row.parsed.bitDepth }}</el-tag>
                    </div>
                  </template>
                </el-table-column>
                <el-table-column label="裁决说明" min-width="200">
                  <template #default="{ row }">{{ (row.explanation || []).join('；') }}</template>
                </el-table-column>
              </el-table>
            </div>
          </el-collapse-item>
        </el-collapse>
      </div>
    </el-scrollbar>
    <template #footer>
      <el-button :disabled="busy" @click="$emit('update:modelValue', false)">取消</el-button>
      <el-button :loading="busy" type="primary" @click="$emit('save')">保存规则</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import api from '@/js/api.js'
import {
  applyFansubPreference, applyParameterPreset, applyPolicyPreset,
  batchPreferenceLabels, dimensionLabels, jobLabels, moveDimension,
  objectToPairs, pairsToObject, parameterLabel, parameterOptions,
  parameterPresets, quickExcludeChips, resolutionOptions, statusTagType
} from '@/js/upgrade.js'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  policyForm: { type: Object, required: true },
  presetCatalog: { type: Object, default: () => ({ groups: [], presets: [] }) },
  busy: { type: Boolean, default: false }
})

const emit = defineEmits(['update:modelValue', 'update:policyForm', 'save'])

const selectedPreset = ref('')
const dragIdx = ref(-1)
const fansubQuery = ref('')
const openPanels = ref([])
const aliasRows = ref([])

const simExisting = ref('')
const simCandidatesText = ref('')
const simLoading = ref(false)
const simError = ref('')
const simResult = ref(null)

const advancedOrderFields = [
  { key: 'subtitles', label: '字幕组合排序' },
  { key: 'resolutions', label: '分辨率排序' },
  { key: 'sources', label: '来源类型排序' },
  { key: 'packaging', label: '字幕封装排序' },
  { key: 'subtitleFormats', label: '字幕格式排序' },
  { key: 'codecs', label: '视频编码排序' },
  { key: 'bitDepths', label: '色深排序' },
  { key: 'hdrFormats', label: '动态范围排序' },
  { key: 'audioCodecs', label: '音频编码排序' }
]

const groupedParamPresets = computed(() => {
  const map = {}
  for (const p of parameterPresets) {
    const g = p.group || '常用'
    if (!map[g]) map[g] = []
    map[g].push(p)
  }
  return map
})

const unusedDimensions = computed(() =>
  Object.keys(dimensionLabels).filter(d => !(props.policyForm.dimensions || []).includes(d))
)

const filteredFansubOptions = computed(() => {
  const q = fansubQuery.value.trim().toLowerCase()
  const groups = props.presetCatalog?.groups || []
  if (!q) return groups
  return groups.filter(g =>
    g.name.toLowerCase().includes(q)
    || (g.aliases || []).some(a => a.toLowerCase().includes(q))
    || (g.category || '').toLowerCase().includes(q)
  )
})

watch(() => props.modelValue, visible => {
  if (visible) {
    selectedPreset.value = ''
    simResult.value = null
    simError.value = ''
    aliasRows.value = objectToPairs(props.policyForm.groupAliases)
  }
})

function applySelectedPreset(id) {
  const preset = (props.presetCatalog?.presets || []).find(p => p.id === id)
  if (!preset) return
  const next = applyPolicyPreset(props.policyForm, preset)
  emit('update:policyForm', next)
  aliasRows.value = objectToPairs(next.groupAliases)
}

function onApplyParam(preset) {
  emit('update:policyForm', applyParameterPreset(props.policyForm, preset))
}

function moveDim(from, to) {
  props.policyForm.dimensions = moveDimension(props.policyForm.dimensions, from, to)
}

function toggleDimension(dim, enable) {
  const list = [...(props.policyForm.dimensions || [])]
  if (enable && !list.includes(dim)) list.push(dim)
  else if (!enable) {
    const idx = list.indexOf(dim)
    if (idx >= 0 && list.length > 1) list.splice(idx, 1)
  }
  props.policyForm.dimensions = list
}

function fillFansubTiers() {
  const next = applyFansubPreference(props.policyForm, props.presetCatalog?.groups || [], true)
  emit('update:policyForm', next)
  aliasRows.value = objectToPairs(next.groupAliases)
}

function addTier() {
  if (!Array.isArray(props.policyForm.groupTiers)) props.policyForm.groupTiers = []
  props.policyForm.groupTiers.push([])
  if (!props.policyForm.dimensions.includes('GROUP')) props.policyForm.dimensions.push('GROUP')
}

function removeTier(idx) {
  props.policyForm.groupTiers.splice(idx, 1)
}

function clearTiers() {
  props.policyForm.groupTiers = []
  props.policyForm.groups = []
}

function toggleExcludeChip(chip) {
  const list = [...(props.policyForm.excludeKeywords || [])]
  const idx = list.indexOf(chip)
  if (idx >= 0) list.splice(idx, 1)
  else list.push(chip)
  props.policyForm.excludeKeywords = list
}

function addAliasRow() { aliasRows.value.push({ key: '', value: '' }) }
function removeAliasRow(idx) { aliasRows.value.splice(idx, 1); syncAliases() }
function syncAliases() { props.policyForm.groupAliases = pairsToObject(aliasRows.value) }

function fillSampleTitles() {
  simExisting.value = '[ANi] 葬送的芙莉莲 - 01 [1080P][Baha][WEB-DL][AAC AVC][CHT].mp4'
  simCandidatesText.value = [
    '[桜都字幕组] 葬送的芙莉莲 / Sousou no Frieren [01][1080p][简日内封][HEVC 10bit][ASS].mkv',
    '[VCB-Studio] Sousou no Frieren [01][Ma10p_1080p][BDRip][x265_flac][简日双语内封].mkv',
    '[某搬运组] 葬送的芙莉莲 - 01 [1080p][60fps][AI超分][机翻].mp4'
  ].join('\n')
}

async function runSimulate() {
  const titles = simCandidatesText.value.split('\n').map(s => s.trim()).filter(Boolean)
  if (!titles.length) {
    simError.value = '请先粘贴至少一条候选种子标题'
    return
  }
  simLoading.value = true
  simError.value = ''
  try {
    const payload = {
      policy: props.policyForm,
      existingTitle: simExisting.value.trim() || undefined,
      candidateTitles: titles
    }
    simResult.value = (await api.post('/api/v2/upgrade/policies/simulate', payload)).data
  } catch (e) {
    simError.value = e?.message || '试跑失败，请检查规则配置'
  } finally {
    simLoading.value = false
  }
}
</script>

<style scoped>
.dialog-scroll { max-height: 68vh; }
.dialog-body { padding: 4px 12px 12px 4px; display: flex; flex-direction: column; gap: 14px; }
.quick-bar { padding: 12px; border-radius: 10px; background: var(--el-fill-color-light); display: flex; flex-direction: column; gap: 10px; }
.preset-select { width: 100%; }
.chip-groups { display: flex; flex-direction: column; gap: 6px; }
.chip-group { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.chip-group-label { min-width: 68px; flex-shrink: 0; }
.hard-grid { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; width: 100%; }
.hard-select { flex: 1; min-width: 170px; }
.hard-switches { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.dim-editor { width: 100%; display: flex; flex-direction: column; gap: 8px; }
.dim-active-list { display: flex; flex-wrap: wrap; gap: 6px; }
.dim-chip { display: inline-flex; align-items: center; gap: 4px; padding: 3px 8px; border-radius: 8px; background: var(--el-fill-color-light); border: 1px solid var(--el-border-color-lighter); font-size: 13px; cursor: grab; }
.dim-rank { font-weight: 600; color: var(--el-color-primary); margin-right: 2px; }
.dim-chip :deep(.el-button) { padding: 0 3px; margin: 0; height: 22px; }
.dim-add-row { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.tier-editor { width: 100%; display: flex; flex-direction: column; gap: 8px; }
.tier-toolbar { display: flex; flex-wrap: wrap; gap: 6px; }
.tier-row { display: flex; align-items: center; gap: 8px; width: 100%; }
.tier-badge { flex-shrink: 0; }
.tier-select { flex: 1; min-width: 0; }
.allow-block-row { display: flex; flex-wrap: wrap; gap: 8px; width: 100%; }
.half-select { flex: 1; min-width: 200px; }
.keyword-editor { width: 100%; display: flex; flex-direction: column; gap: 8px; }
.quick-chips { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.full-width { width: 100%; }
.size-row { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.pair-editor { width: 100%; display: flex; flex-direction: column; gap: 8px; }
.pair-row { display: flex; align-items: center; gap: 6px; width: 100%; }
.pair-row :deep(.el-input) { flex: 1; }
.sim-box { display: flex; flex-direction: column; gap: 10px; }
.sim-actions { display: flex; align-items: center; gap: 8px; }
.sim-table { border: 1px solid var(--el-border-color-lighter); border-radius: 8px; overflow: hidden; }
.sim-title { font-size: 13px; line-height: 1.4; margin-bottom: 4px; word-break: break-all; }
.sim-tags { display: flex; flex-wrap: wrap; gap: 4px; }
.ml-6 { margin-left: 6px; }
</style>
