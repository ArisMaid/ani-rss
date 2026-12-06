<template>
  <section class="upgrade-page app-page-layout" v-loading="loading">
    <PageHeaderView title="洗版" :subtitle="tabDescriptions[tab]">
      <template #actions>
        <el-button class="auto-button" icon="Refresh" :disabled="loading" @click="reload">刷新</el-button>
      </template>
    </PageHeaderView>

    <div class="upgrade-content app-page-content app-page-padding">
      <el-tabs v-model="tab" class="segmented-tabs upgrade-tabs">
        <el-tab-pane label="自动订阅" name="campaigns">
          <UpgradeCampaignsTab
              :status="status"
              :settings="settings"
              :campaign-rows="campaignRows"
              :policy-rows="policyRows"
              :has-local-roots="hasLocalRoots"
              :busy="busy"
              @set-mode="setMode"
              @new-campaign="newCampaign"
              @edit-campaign="editCampaign"
              @scan-campaign="row => action(`/campaigns/${row.id}/scan`)"
              @toggle-campaign="toggleCampaign"
              @delete-campaign="deleteCampaign"
              @open-diagnostics="diagnosticsDialog = true"
              @goto-tab="name => tab = name"
              @goto-targets="filter => { targetFilter = filter; tab = 'targets' }"
              @goto-jobs="jumpToJobs"/>
        </el-tab-pane>

        <el-tab-pane label="作品进度" name="targets">
          <UpgradeTargetsTab
              :target-page="targetPage"
              :target-offset="targetOffset"
              :campaign-rows="campaignRows"
              :filter="targetFilter"
              :busy="busy"
              @update:filter="v => targetFilter = v"
              @open-detail="showCandidates"
              @edit-target="editTarget"
              @takeover="takeoverTarget"
              @prev-page="targetOffset -= 50; loadTargets()"
              @next-page="targetOffset += 50; loadTargets()"/>
        </el-tab-pane>

        <el-tab-pane label="质量规则" name="policies">
          <UpgradePoliciesTab
              :policy-rows="policyRows"
              :default-policy-id="settings?.defaultPolicyId || ''"
              :preset-catalog="presetCatalog"
              :busy="busy"
              @new-policy="editPolicy()"
              @edit-policy="editPolicy"
              @duplicate-policy="duplicatePolicy"
              @set-default="setDefaultPolicy"
              @delete-policy="deletePolicy"
              @create-from-preset="createPolicyFromPreset"/>
        </el-tab-pane>

        <el-tab-pane label="执行记录" name="jobs">
          <UpgradeJobsTab
              :job-page="jobPage"
              :job-offset="jobOffset"
              :job-state-filter="jobStateFilter"
              :job-state-options="jobStateOptions"
              :busy="busy"
              @select-state="st => { jobStateFilter = st; jobOffset = 0; loadJobs() }"
              @show-job="showJob"
              @retry-job="row => action(`/jobs/${row.id}/retry`)"
              @cancel-job="row => action(`/jobs/${row.id}/cancel`)"
              @resolve-cleanup="row => resolveCleanup(row, 'KEEP_OLD')"
              @prev-page="jobOffset -= 50; loadJobs()"
              @next-page="jobOffset += 50; loadJobs()"/>
        </el-tab-pane>

        <el-tab-pane label="基础设置" name="settings">
          <UpgradeSettingsTab
              :settings="settings"
              :policy-rows="policyRows"
              :library-text="libraryText"
              :downloader-mapping-text="downloaderMappingText"
              :emby-mapping-text="embyMappingText"
              :saved-key-usable="savedKeyUsable"
              :ai-ready="aiReady"
              :connection-tested="connectionTested"
              :ai-busy="aiBusy"
              :ai-feedback="aiFeedback"
              :ai-error="aiError"
              :suggest-models="suggestModels"
              :busy="busy"
              @update:library-text="v => libraryText = v"
              @update:downloader-mapping-text="v => downloaderMappingText = v"
              @update:emby-mapping-text="v => embyMappingText = v"
              @save-settings="saveSettings"
              @test-local="testLocalRoots"
              @test-emby="testEmbyDraft"
              @sync-libraries="syncLibraries"
              @import-emby="importEmby"
              @probe-ai="probeAi"/>
        </el-tab-pane>
      </el-tabs>
    </div>

    <UpgradeCampaignDialog
        v-model="campaignDialog"
        :campaign-form="campaignForm"
        :settings="settings"
        :policy-rows="policyRows"
        :quarter-options="quarterOptions"
        :selected-quarter-keys="selectedQuarterKeys"
        :season-entries="seasonEntries"
        :selected-season-count="selectedSeasonCount"
        :season-loading="seasonLoading"
        :preview-loading="previewLoading"
        :season-error="seasonError"
        :preview-error="previewError"
        :editing-unchanged-quarter="editingUnchangedQuarter"
        :missing-effective-policy="missingEffectivePolicy"
        :has-local-roots="hasLocalRoots"
        :can-save-campaign="canSaveCampaign"
        :is-mikan-title-excluded="isMikanTitleExcluded"
        :busy="busy"
        @change-scope-mode="changeScopeMode"
        @change-quarters="changeQuarters"
        @load-mikan-seasons="loadMikanSeasons"
        @sync-date-action="syncDateRangeDefaultAction"
        @set-campaign-title="setCampaignTitle"
        @save="saveCampaign"/>

    <UpgradePolicyDialog
        v-model="policyDialog"
        :policy-form="policyForm"
        :preset-catalog="presetCatalog"
        :busy="busy"
        @update:policy-form="v => policyForm = v"
        @save="savePolicy"/>

    <UpgradeTargetDetailDialog
        v-model="targetDetailDialog"
        :selected-target="selectedTarget"
        :target-coverage="targetCoverage"
        :version-page="versionPage"
        :candidate-page="candidatePage"
        :version-offset="versionOffset"
        :candidate-offset="candidateOffset"
        :candidate-state-filter="candidateStateFilter"
        :candidate-state-options="candidateStateOptions"
        :busy="busy"
        @reanalyze="reanalyzeTarget"
        @export-preview="exportPreview"
        @protect="protect"
        @prev-versions="versionOffset -= 50; loadVersions()"
        @next-versions="versionOffset += 50; loadVersions()"
        @change-candidate-filter="v => { candidateStateFilter = v; candidateOffset = 0; loadCandidates() }"
        @show-candidate="showCandidate"
        @prev-candidates="candidateOffset -= 50; loadCandidates()"
        @next-candidates="candidateOffset += 50; loadCandidates()"/>

    <el-dialog v-model="targetDialog" title="作品映射与规则覆盖" top="6vh" center>
      <el-scrollbar max-height="66vh" always>
        <div class="dialog-body">
          <el-form label-width="auto">
            <el-form-item label="输出目标">
              <el-select v-model="targetForm.libraryId" :disabled="targetForm.libraryLocked">
                <el-option value="LOCAL" label="本地媒体目录（无需 Emby）"/>
                <el-option v-for="id in settings?.libraryIds || []" :key="id" :value="id" :label="`Emby 库：${id}`"/>
              </el-select>
            </el-form-item>
            <el-form-item label="排除此作品"><el-switch v-model="targetForm.excluded"/></el-form-item>
            <el-form-item label="覆盖质量规则">
              <el-select v-model="targetForm.policyId" clearable placeholder="沿用任务 / 全局默认规则">
                <el-option v-for="p in policyRows" :key="p.id" :value="p.id" :label="p.name"/>
              </el-select>
            </el-form-item>
            <el-form-item label="季编号"><el-input-number v-model="targetForm.season" :min="0" :max="1000"/></el-form-item>
            <el-form-item v-if="settings?.mediaSourceMode === 'EMBY'" label="Emby Series ID">
              <el-input v-model="targetForm.embySeriesId"/>
            </el-form-item>
            <el-form-item label="章节映射">
              <div class="pair-editor">
                <div v-for="(row, idx) in episodeMapRows" :key="idx" class="pair-row">
                  <el-input v-model="row.key" placeholder="来源季:集（如 2:1）"/>
                  <span>→</span>
                  <el-input v-model="row.value" placeholder="映射目标集号（如 13）"/>
                  <el-button bg text size="small" type="danger" @click="episodeMapRows.splice(idx, 1)">删</el-button>
                </div>
                <el-button bg text size="small" @click="episodeMapRows.push({ key: '', value: '' })">+ 添加章节映射</el-button>
              </div>
            </el-form-item>
            <el-form-item label="补充 RSS">
              <el-input v-model="rssText" type="textarea" :rows="3" placeholder="每行一个 Mikan 或自定义 RSS 地址"/>
            </el-form-item>
          </el-form>
        </div>
      </el-scrollbar>
      <template #footer>
        <el-button @click="targetDialog = false">取消</el-button>
        <el-button type="primary" :loading="busy" @click="saveTarget">保存映射</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="diagnosticsDialog" title="诊断、覆盖率与决策预演" top="6vh" center>
      <el-scrollbar max-height="66vh" always>
        <div class="dialog-body">
          <div class="diag-bar">
            <el-text size="small" type="info">全量作品目标：{{ status.coverageMetrics?.totalTargets || 0 }}（含暂停、无资源与待确认）</el-text>
            <el-button bg text size="small" :loading="busy" @click="exportPreview()">导出只读决策预演</el-button>
          </div>
          <el-table :data="coverageRows" size="small" class="native-table" stripe empty-text="尚无目标统计">
            <el-table-column prop="label" label="覆盖与阻塞项"/>
            <el-table-column prop="count" label="涉及作品数" width="110"/>
            <el-table-column prop="rate" label="全量占比" width="100"/>
          </el-table>
          <el-table :data="status.scanCursors || []" size="small" class="native-table" stripe empty-text="尚未执行目录或媒体库扫描">
            <el-table-column prop="id" label="扫描范围" min-width="200" show-overflow-tooltip/>
            <el-table-column prop="offset" label="游标" width="90"/>
            <el-table-column label="状态" width="130">
              <template #default="{ row }">
                <el-tag size="small" :type="row.coverageIncomplete ? 'warning' : row.complete ? 'success' : 'info'">
                  {{ row.coverageIncomplete ? '覆盖未完整' : row.complete ? '已完成' : '进行中' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="error" label="错误" min-width="160" show-overflow-tooltip/>
          </el-table>
        </div>
      </el-scrollbar>
    </el-dialog>

    <el-dialog v-model="detailDialog" :title="detailTitle" top="6vh" center>
      <el-scrollbar max-height="66vh" always>
        <div class="dialog-body">
          <template v-if="detailTitle === '候选证据' && correctionForm">
            <el-form label-width="auto">
              <el-form-item label="分辨率">
                <el-select v-model="correctionForm.resolution" clearable>
                  <el-option v-for="v in parameterOptions.resolutions" :key="v" :value="v" :label="`${v}p`"/>
                </el-select>
              </el-form-item>
              <el-form-item label="字幕语言">
                <el-select v-model="correctionForm.languages" multiple>
                  <el-option v-for="v in ['CHS', 'CHT', 'JPN']" :key="v" :value="v" :label="parameterLabel('requiredLanguages', v)"/>
                </el-select>
              </el-form-item>
              <el-form-item label="来源与封装">
                <div class="inline-pair">
                  <el-select v-model="correctionForm.sourceType" clearable placeholder="来源类型">
                    <el-option v-for="v in parameterOptions.sources" :key="v" :value="v" :label="parameterLabel('sources', v)"/>
                  </el-select>
                  <el-select v-model="correctionForm.subtitlePackaging" clearable placeholder="字幕封装">
                    <el-option v-for="v in parameterOptions.packaging" :key="v" :value="v" :label="parameterLabel('packaging', v)"/>
                  </el-select>
                </div>
              </el-form-item>
              <el-form-item label="编码与修订">
                <div class="inline-pair">
                  <el-select v-model="correctionForm.codec" clearable placeholder="视频编码">
                    <el-option v-for="v in parameterOptions.codecs" :key="v" :value="v" :label="parameterLabel('codecs', v)"/>
                  </el-select>
                  <el-input-number v-model="correctionForm.correction" :min="1" :max="99"/>
                </div>
              </el-form-item>
              <el-form-item label="字幕组">
                <el-select v-model="correctionForm.groups" multiple filterable allow-create default-first-option class="full-width">
                  <el-option v-for="g in presetCatalog.groups || []" :key="g.name" :value="g.name" :label="g.name"/>
                </el-select>
              </el-form-item>
            </el-form>
            <div class="diag-bar">
              <el-button type="primary" :loading="busy" @click="resolveCandidateStructured">保存结构化修正并重新验证</el-button>
            </div>
          </template>
          <el-collapse :model-value="detailTitle === '候选证据' ? [] : ['raw']">
            <el-collapse-item title="原始详细数据（排障参考）" name="raw">
              <pre class="detail">{{ JSON.stringify(detail, null, 2) }}</pre>
            </el-collapse-item>
          </el-collapse>
        </div>
      </el-scrollbar>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import api from '@/js/api.js'
import PageHeaderView from '@/view/custom/PageHeaderView.vue'
import UpgradeCampaignsTab from './upgrade/UpgradeCampaignsTab.vue'
import UpgradeTargetsTab from './upgrade/UpgradeTargetsTab.vue'
import UpgradePoliciesTab from './upgrade/UpgradePoliciesTab.vue'
import UpgradeJobsTab from './upgrade/UpgradeJobsTab.vue'
import UpgradeSettingsTab from './upgrade/UpgradeSettingsTab.vue'
import UpgradeCampaignDialog from './upgrade/UpgradeCampaignDialog.vue'
import UpgradePolicyDialog from './upgrade/UpgradePolicyDialog.vue'
import UpgradeTargetDetailDialog from './upgrade/UpgradeTargetDetailDialog.vue'
import {
  applyPolicyPreset, defaultPolicy, effectiveActionMode, effectiveQuarters, effectiveScopeMode,
  mappingText, mikanQuarterOptions, normalizePolicyForm, objectToPairs,
  pairsToObject, parameterLabel, parameterOptions, parseMappings, parseQuarterKey,
  quarterKey, quartersDateRange, quartersSignature
} from '@/js/upgrade.js'

const base = '/api/v2/upgrade'
const status = ref({}), loading = ref(false), busy = ref(false), tab = ref('campaigns')
const config = ref({}), settings = ref(null), policyRows = ref([]), campaignRows = ref([]), modelRows = ref([])
const aiBusy = ref(''), aiFeedback = ref(''), aiError = ref(false), draftTested = ref(null)
let aiRequest = 0

const comparableAddress = value => (value || '').trim().replace(/\/+$/, '')
const savedKeyUsable = computed(() => config.value.upgrade?.aiKeyConfigured && !settings.value?.clearAiKey
  && comparableAddress(settings.value?.aiBaseUrl) === comparableAddress(config.value.upgrade.aiBaseUrl))
const aiReady = computed(() => settings.value?.aiBaseUrl?.trim() && !settings.value.clearAiKey
  && !!(settings.value.aiApiKey?.trim() || savedKeyUsable.value))
const connectionTested = computed(() => draftTested.value ?? (savedKeyUsable.value && !settings.value.aiApiKey?.trim()
  && settings.value.aiBaseUrl === config.value.upgrade.aiBaseUrl && settings.value.aiModel === config.value.upgrade.aiModel
  && config.value.upgradeModeRevision === status.value.mode?.revision && status.value.aiTested))
const hasLocalRoots = computed(() => !!(settings.value?.tvRoot?.trim() || settings.value?.movieRoot?.trim()))

function resetAiFeedback() {
  ++aiRequest
  aiBusy.value = ''
  aiFeedback.value = ''
  aiError.value = false
  draftTested.value = null
}

watch([() => settings.value?.aiBaseUrl, () => settings.value?.aiApiKey, () => settings.value?.clearAiKey], () => {
  resetAiFeedback()
  modelRows.value = []
  if (settings.value?.clearAiKey) {
    settings.value.aiApiKey = ''
    settings.value.aiEnabled = false
  }
}, { flush: 'sync' })

watch(() => settings.value?.aiModel, () => {
  if (aiBusy.value === 'models') draftTested.value = null
  else resetAiFeedback()
}, { flush: 'sync' })

const targetPage = ref({}), candidatePage = ref({}), jobPage = ref({}), versionPage = ref({})
const targetOffset = ref(0), candidateOffset = ref(0), jobOffset = ref(0), versionOffset = ref(0)
const selectedTarget = ref(null), targetFilter = ref('ALL')
const candidateStateFilter = ref(''), jobStateFilter = ref('')
const candidateStateOptions = ['UPGRADE', 'WAITING_EVIDENCE', 'WAITING_AI', 'NEEDS_REVIEW', 'NOT_BETTER', 'REJECTED', 'IDENTITY_CONFLICT']
const jobStateOptions = ['QUEUED', 'DOWNLOADING', 'VERIFYING', 'READY_TO_COMMIT', 'CLEANUP_PENDING', 'NEEDS_REVIEW', 'PAUSED', 'RETRY_WAIT', 'FAILED', 'COMPLETED', 'CANCELLED']
const targetCoverage = ref(null)
let detailRequest = 0, candidateRequest = 0, versionRequest = 0

const embyMappingText = ref(''), downloaderMappingText = ref(''), libraryText = ref('')
const campaignDialog = ref(false), campaignForm = ref({}), policyDialog = ref(false), policyForm = ref(defaultPolicy())
const targetDetailDialog = ref(false), diagnosticsDialog = ref(false)
const targetDialog = ref(false), targetForm = ref({}), episodeMapRows = ref([]), rssText = ref('')
const detailDialog = ref(false), detailTitle = ref(''), detail = ref({}), correctionForm = ref(null)
const originalQuarterKey = ref('')
const presetCatalog = ref({ groups: [], presets: [] })
const mikanSeasons = ref([]), seasonEntries = ref([])
const seasonLoading = ref(false), previewLoading = ref(false), seasonError = ref(''), previewError = ref('')

const tabDescriptions = {
  campaigns: '运行模式、多季度订阅与自定义时间段自动洗版任务',
  targets: '按番剧追踪版本进度、手动让权接管、候选对比与章节映射',
  policies: '场景化质量规则预设、字幕组梯队、关键词过滤与实时标题试跑',
  jobs: '查看自动洗版与索引作业阶段、逐文件提交记录与异常重试',
  settings: '配置本地媒体目录、路径映射、可选 Emby 增强与 AI 辅助'
}

const quarterOptions = computed(() => mikanQuarterOptions(mikanSeasons.value))
const selectedQuarterKeys = computed(() => effectiveQuarters(campaignForm.value).map(quarterKey))
const editingUnchangedQuarter = computed(() => Boolean(
  campaignForm.value.id
  && campaignForm.value.scopeMode === 'QUARTER'
  && originalQuarterKey.value
  && originalQuarterKey.value === quartersSignature(campaignForm.value.mikanQuarters)
))
const missingEffectivePolicy = computed(() => !campaignForm.value.policyId && !settings.value?.defaultPolicyId)
const canSaveCampaign = computed(() => {
  const c = campaignForm.value
  if (!c.name?.trim() || !c.libraryId || missingEffectivePolicy.value) return false
  if (c.libraryId === 'LOCAL' && !hasLocalRoots.value) return false
  if (c.scopeMode === 'DATE_RANGE') return Boolean(c.startDate && c.endDate && c.startDate <= c.endDate)
  const selected = effectiveQuarters(c)
  if (!selected.length) return false
  if (editingUnchangedQuarter.value) return true
  const availableKeys = new Set(quarterOptions.value.map(o => o.key))
  return !seasonLoading.value && !previewLoading.value && !seasonError.value && selected.every(q => availableKeys.has(quarterKey(q)))
})
const isMikanTitleExcluded = mikanId => Boolean(
  (campaignForm.value.excludedMikanIds || []).includes(mikanId)
  || campaignForm.value.excludedMikanSubjects?.[mikanId]
)
const selectedSeasonCount = computed(() => seasonEntries.value.filter(row => !isMikanTitleExcluded(row.mikanId)).length)

const clone = value => JSON.parse(JSON.stringify(value))
const pct = count => {
  const total = status.value.coverageMetrics?.totalTargets || 0
  return total ? `${((count || 0) * 100 / total).toFixed(1)}%` : '0.0%'
}
const coverageRows = computed(() => {
  const m = status.value.coverageMetrics || {}
  return [
    { label: '已有版本或已覆盖', count: m.coveredTargets || 0, rate: pct(m.coveredTargets) },
    { label: '已让权给首页手动订阅', count: m.yieldedTargets || 0, rate: pct(m.yieldedTargets) },
    { label: '暂未找到资源', count: m.noResourceTargets || 0, rate: pct(m.noResourceTargets) },
    { label: '等待证据补齐', count: m.waitingEvidenceTargets || 0, rate: pct(m.waitingEvidenceTargets) },
    { label: '存在身份冲突', count: m.identityConflictTargets || 0, rate: pct(m.identityConflictTargets) },
    { label: '待关联媒体目录', count: m.waitingLibraryTargets || 0, rate: pct(m.waitingLibraryTargets) }
  ]
})

let timer

function applySettings(cfg) {
  config.value = cfg || {}
  settings.value = clone(cfg?.upgrade || {})
  settings.value.mediaSourceMode = settings.value.mediaSourceMode || 'LOCAL'
  settings.value.aiApiKey = ''
  settings.value.clearAiKey = false
  settings.value.embyApiKey = ''
  settings.value.clearEmbyKey = false
  libraryText.value = (settings.value.libraryIds || []).join(', ')
  embyMappingText.value = mappingText(settings.value.embyMappings)
  downloaderMappingText.value = mappingText(settings.value.downloaderMappings)
  resetAiFeedback()
  modelRows.value = []
}

async function loadStatus() { status.value = (await api.get(`${base}/status`)).data || {} }
async function loadSettings() { applySettings((await api.get('/api/v2/config')).data) }
async function loadPolicies() { policyRows.value = (await api.get(`${base}/policies`)).data || [] }
async function loadPresetCatalog() { presetCatalog.value = (await api.get(`${base}/policy-presets`)).data || { groups: [], presets: [] } }
async function loadCampaigns() { campaignRows.value = (await api.get(`${base}/campaigns`)).data || [] }
async function loadTargets() { targetPage.value = (await api.get(`${base}/targets?offset=${targetOffset.value}&limit=50`)).data || {} }
async function loadJobs() {
  const stateParam = jobStateFilter.value ? `&state=${encodeURIComponent(jobStateFilter.value)}` : ''
  jobPage.value = (await api.get(`${base}/jobs?offset=${jobOffset.value}&limit=50${stateParam}`)).data || {}
}

async function loadVersions() {
  const id = selectedTarget.value?.id
  if (!id) return
  const req = ++versionRequest
  const data = (await api.get(`${base}/versions?targetId=${encodeURIComponent(id)}&offset=${versionOffset.value}&limit=50`)).data || {}
  if (req === versionRequest && selectedTarget.value?.id === id) versionPage.value = data
}

async function loadCandidates() {
  const id = selectedTarget.value?.id
  if (!id) return
  const req = ++candidateRequest
  const stateParam = candidateStateFilter.value ? `&state=${encodeURIComponent(candidateStateFilter.value)}` : ''
  const data = (await api.get(`${base}/candidates?targetId=${encodeURIComponent(id)}&offset=${candidateOffset.value}&limit=50${stateParam}`)).data || {}
  if (req === candidateRequest && selectedTarget.value?.id === id) candidatePage.value = data
}

async function reload() {
  loading.value = true
  try {
    await Promise.all([loadStatus(), loadPolicies()])
    await Promise.all([loadSettings(), loadPresetCatalog(), loadCampaigns(), loadTargets(), loadJobs()])
  } finally {
    loading.value = false
  }
}

function jumpToJobs(group) {
  if (group === 'COMPLETED') jobStateFilter.value = 'COMPLETED'
  else if (group === 'ATTENTION') jobStateFilter.value = 'CLEANUP_PENDING'
  else if (group === 'ACTIVE') jobStateFilter.value = 'DOWNLOADING'
  else jobStateFilter.value = ''
  jobOffset.value = 0
  tab.value = 'jobs'
  loadJobs()
}

async function setMode(mode) {
  if (mode === 'AUTOMATIC') {
    await ElMessageBox.confirm('启用自动化洗版后，新版校验并安装成功会立即删除旧版文件（无法从本地恢复）。确认继续？', '切换至自动化洗版', { type: 'warning' })
  }
  busy.value = true
  try {
    await api.put(`${base}/mode`, { mode, expectedRevision: status.value.mode?.revision })
    await reload()
    ElMessage.success('运行模式已更新')
  } finally { busy.value = false }
}

async function action(path) {
  busy.value = true
  try {
    await api.post(`${base}${path}`, {})
    await Promise.all([loadStatus(), loadJobs(), loadTargets()])
    ElMessage.success('操作已提交')
  } finally { busy.value = false }
}

function defaultCampaignLibraryId() {
  if (settings.value?.mediaSourceMode === 'EMBY' && settings.value?.libraryIds?.length) return settings.value.libraryIds[0]
  return 'LOCAL'
}

function newCampaign() {
  originalQuarterKey.value = ''
  campaignForm.value = {
    name: '季度自动订阅',
    scopeMode: 'QUARTER',
    actionMode: 'AUTO_UPGRADE',
    catalogSource: 'MIKAN',
    includeBangumiSupplement: false,
    allowedTypes: [],
    mikanQuarters: [],
    mikanYear: null,
    mikanSeason: '',
    startDate: '',
    endDate: '',
    excludedMikanIds: [],
    excludedMikanSubjects: {},
    policyId: settings.value?.defaultPolicyId || '',
    libraryId: defaultCampaignLibraryId(),
    priority: 10,
    enabled: true
  }
  seasonEntries.value = []
  seasonError.value = ''
  previewError.value = ''
  campaignDialog.value = true
  loadMikanSeasons()
}

function editCampaign(row) {
  const mode = effectiveScopeMode(row)
  const quarters = effectiveQuarters(row)
  campaignForm.value = {
    ...clone(row),
    scopeMode: mode,
    actionMode: effectiveActionMode(row),
    mikanQuarters: quarters,
    mikanYear: quarters[0]?.year || null,
    mikanSeason: quarters[0]?.season || '',
    allowedTypes: [...(row.allowedTypes || [])],
    excludedMikanIds: [...(row.excludedMikanIds || [])],
    excludedMikanSubjects: { ...(row.excludedMikanSubjects || {}) }
  }
  originalQuarterKey.value = mode === 'QUARTER' ? quartersSignature(quarters) : ''
  seasonEntries.value = []
  seasonError.value = ''
  previewError.value = ''
  campaignDialog.value = true
  if (mode === 'QUARTER') loadMikanSeasons()
}

function changeScopeMode() {
  const c = campaignForm.value
  seasonError.value = ''
  previewError.value = ''
  if (c.scopeMode === 'QUARTER') {
    c.catalogSource = 'MIKAN'
    syncQuartersDefaultAction()
    loadMikanSeasons()
  } else {
    c.catalogSource = 'DATE'
    syncDateRangeDefaultAction()
  }
}

function syncQuartersDefaultAction() {
  const c = campaignForm.value
  if (c.scopeMode !== 'QUARTER' || c.id) return
  const range = quartersDateRange(c.mikanQuarters)
  if (!range) return
  const today = new Date().toISOString().slice(0, 10)
  c.actionMode = range.endDate < today ? 'ARCHIVE_ONCE' : 'AUTO_UPGRADE'
}

function syncDateRangeDefaultAction() {
  const c = campaignForm.value
  if (c.scopeMode !== 'DATE_RANGE' || !c.endDate) return
  const today = new Date().toISOString().slice(0, 10)
  c.actionMode = c.endDate < today ? 'ARCHIVE_ONCE' : 'AUTO_UPGRADE'
}

function changeQuarters(keys) {
  const list = (keys || []).map(parseQuarterKey).filter(Boolean)
  const normalized = effectiveQuarters({ mikanQuarters: list })
  campaignForm.value.mikanQuarters = normalized
  campaignForm.value.mikanYear = normalized[0]?.year || null
  campaignForm.value.mikanSeason = normalized[0]?.season || ''
  syncQuartersDefaultAction()
  loadMikanPreview()
}

async function loadMikanSeasons() {
  seasonLoading.value = true
  seasonError.value = ''
  try {
    const data = (await api.get(`${base}/mikan/seasons`)).data || []
    mikanSeasons.value = data
    if (!data.length) { seasonError.value = '未获取到 Mikan 季度列表'; return }
    const c = campaignForm.value
    const opts = mikanQuarterOptions(data)
    if (!effectiveQuarters(c).length && opts.length) {
      const current = opts.find(o => o.current) || opts[0]
      c.mikanQuarters = [{ year: current.year, season: current.season }]
      c.mikanYear = current.year
      c.mikanSeason = current.season
      syncQuartersDefaultAction()
    }
    if (effectiveQuarters(c).length) await loadMikanPreview()
  } catch (e) {
    seasonError.value = `Mikan 目录暂不可用：${e?.message || '请稍后重试'}`
  } finally { seasonLoading.value = false }
}

async function loadMikanPreview() {
  const quarters = effectiveQuarters(campaignForm.value)
  if (!quarters.length) { seasonEntries.value = []; return }
  previewLoading.value = true
  previewError.value = ''
  try {
    const responses = await Promise.all(quarters.map(async q => ({
      label: `${q.year}${q.season}`,
      items: (await api.get(`${base}/mikan/preview?year=${q.year}&season=${encodeURIComponent(q.season)}`)).data || []
    })))
    const merged = new Map()
    for (const group of responses) {
      for (const item of group.items) {
        if (!item?.mikanId) continue
        const existing = merged.get(item.mikanId)
        if (existing) {
          if (!existing.quarterLabels.includes(group.label)) existing.quarterLabels.push(group.label)
        } else {
          merged.set(item.mikanId, { ...item, quarterLabels: [group.label] })
        }
      }
    }
    seasonEntries.value = [...merged.values()]
  } catch (e) {
    seasonEntries.value = []
    previewError.value = `无法加载季度预览：${e?.message || '请稍后重试'}`
  } finally { previewLoading.value = false }
}

async function setCampaignTitle(row, included) {
  const ids = new Set(campaignForm.value.excludedMikanIds || [])
  const map = { ...(campaignForm.value.excludedMikanSubjects || {}) }
  if (included) {
    ids.delete(row.mikanId)
    delete map[row.mikanId]
    campaignForm.value.excludedMikanIds = [...ids]
    campaignForm.value.excludedMikanSubjects = map
    return
  }
  ids.add(row.mikanId)
  campaignForm.value.excludedMikanIds = [...ids]
  try {
    const res = (await api.get(`${base}/mikan/exclusion-subject?mikanId=${encodeURIComponent(row.mikanId)}&title=${encodeURIComponent(row.title || '')}`)).data
    if (res?.subjectId) {
      map[row.mikanId] = res.subjectId
      campaignForm.value.excludedMikanSubjects = map
    }
  } catch { /* fallback to excludedMikanIds */ }
}

async function saveCampaign() {
  busy.value = true
  try {
    const c = clone(campaignForm.value)
    if (c.scopeMode === 'QUARTER') {
      c.mikanQuarters = effectiveQuarters(c)
      c.mikanYear = c.mikanQuarters[0]?.year || null
      c.mikanSeason = c.mikanQuarters[0]?.season || ''
      const range = quartersDateRange(c.mikanQuarters)
      if (range) { c.startDate = range.startDate; c.endDate = range.endDate }
    }
    if (c.id) await api.put(`${base}/campaigns/${c.id}`, { ...c, expectedRevision: c.revision })
    else await api.post(`${base}/campaigns`, c)
    campaignDialog.value = false
    await Promise.all([loadCampaigns(), loadStatus()])
    ElMessage.success('订阅任务已保存')
  } finally { busy.value = false }
}

async function toggleCampaign(row) {
  busy.value = true
  try {
    await api.put(`${base}/campaigns/${row.id}`, { ...row, enabled: !row.enabled, expectedRevision: row.revision })
    await Promise.all([loadCampaigns(), loadStatus()])
  } finally { busy.value = false }
}

async function deleteCampaign(row) {
  await ElMessageBox.confirm(`确认删除订阅任务“${row.name}”？已下载的本地文件不会被删除。`, '删除订阅任务', { type: 'warning' })
  busy.value = true
  try {
    await api.del(`${base}/campaigns/${row.id}?expectedRevision=${row.revision}`)
    await Promise.all([loadCampaigns(), loadStatus(), loadTargets()])
    ElMessage.success('订阅任务已删除')
  } finally { busy.value = false }
}

function editPolicy(row) {
  policyForm.value = normalizePolicyForm(row ? clone(row) : defaultPolicy())
  policyDialog.value = true
}

function duplicatePolicy(row) {
  const copy = normalizePolicyForm(clone(row))
  delete copy.id
  copy.revision = 1
  copy.name = `${row.name}（副本）`
  policyForm.value = copy
  policyDialog.value = true
}

function createPolicyFromPreset(preset) {
  policyForm.value = applyPolicyPreset({}, preset)
  policyDialog.value = true
}

async function savePolicy() {
  busy.value = true
  try {
    const p = normalizePolicyForm(policyForm.value)
    p.groupTiers = (p.groupTiers || []).map(t => t.filter(Boolean)).filter(t => t.length)
    if (p.id) await api.put(`${base}/policies/${p.id}`, { ...p, expectedRevision: p.revision })
    else await api.post(`${base}/policies`, p)
    policyDialog.value = false
    await Promise.all([loadPolicies(), loadSettings()])
    ElMessage.success('质量规则已保存')
  } finally { busy.value = false }
}

async function setDefaultPolicy(row) {
  busy.value = true
  try {
    settings.value.defaultPolicyId = row.id
    applySettings((await api.put('/api/v2/config', { ...config.value, upgrade: settings.value })).data)
    await loadStatus()
    ElMessage.success(`已将“${row.name}”设为全局默认规则`)
  } finally { busy.value = false }
}

async function deletePolicy(row) {
  await ElMessageBox.confirm(`确认删除质量规则“${row.name}”？`, '删除质量规则', { type: 'warning' })
  busy.value = true
  try {
    await api.del(`${base}/policies/${row.id}?expectedRevision=${row.revision}`)
    await Promise.all([loadPolicies(), loadSettings()])
    ElMessage.success('质量规则已删除')
  } finally { busy.value = false }
}

async function showCandidates(target) {
  selectedTarget.value = target
  targetDetailDialog.value = true
  candidateOffset.value = 0
  versionOffset.value = 0
  candidateStateFilter.value = ''
  const req = ++detailRequest
  const coverage = (await api.get(`${base}/targets/${target.id}/coverage`)).data
  if (req === detailRequest && selectedTarget.value?.id === target.id) targetCoverage.value = coverage
  await Promise.all([loadVersions(), loadCandidates()])
}

async function reanalyzeTarget(target) {
  busy.value = true
  try {
    await api.post(`${base}/targets/${target.id}/reanalyze`, {})
    await Promise.all([loadVersions(), loadCandidates(), loadStatus()])
    ElMessage.success('已触发重新分析')
  } finally { busy.value = false }
}

async function takeoverTarget(target) {
  await ElMessageBox.confirm(`确认由自动化洗版接管“${target.title}”？接管后将按自动规则执行后续下载与洗版。`, '一键接管订阅', { type: 'warning' })
  busy.value = true
  try {
    await api.post(`${base}/targets/${target.id}/takeover`, {})
    await Promise.all([loadTargets(), loadStatus()])
    ElMessage.success('已接管该作品')
  } finally { busy.value = false }
}

async function resolveCleanup(job, actionName) {
  await ElMessageBox.confirm('确认保留旧版文件并将此任务标记为已收口？', '清理收口确认', { type: 'warning' })
  busy.value = true
  try {
    await api.post(`${base}/jobs/${job.id}/resolve-cleanup`, { action: actionName })
    await Promise.all([loadJobs(), loadStatus()])
    ElMessage.success('已收口该任务')
  } finally { busy.value = false }
}

async function exportPreview(targetId) {
  busy.value = true
  try {
    const report = []
    for (let offset = 0; ; offset += 100) {
      const query = targetId ? `?targetId=${encodeURIComponent(targetId)}&offset=${offset}&limit=100` : `?offset=${offset}&limit=100`
      const page = (await api.get(`${base}/preview${query}`)).data || {}
      report.push(...(page.items || []))
      if (!page.hasMore) break
    }
    const url = URL.createObjectURL(new Blob([JSON.stringify(report, null, 2)], { type: 'application/json' }))
    const link = document.createElement('a')
    link.href = url
    link.download = `upgrade-preview-${Date.now()}.json`
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
    ElMessage.success('已导出只读决策预演')
  } finally { busy.value = false }
}

async function protect(row, value) {
  if (row.targetId !== selectedTarget.value?.id || !versionPage.value.items?.some(v => v.id === row.id)) return
  await api.put(`${base}/versions/${row.id}/protection`, { protectedVersion: value })
  if (row.targetId === selectedTarget.value?.id) await loadVersions()
}

async function importEmby() {
  await api.post(`${base}/emby/import-notification`, {})
  await Promise.all([loadSettings(), loadStatus()])
  ElMessage.success('已从通知配置导入 Emby 连接')
}

function editTarget(target) {
  targetForm.value = { ...clone(target), policyId: target.policyOverride, libraryLocked: target.libraryId !== 'UNASSIGNED' }
  episodeMapRows.value = objectToPairs(target.episodeMapping)
  rssText.value = (target.rssUrls || []).join('\n')
  targetDialog.value = true
}

async function saveTarget() {
  busy.value = true
  try {
    await api.put(`${base}/targets/${targetForm.value.id}/override`, {
      ...targetForm.value,
      episodeMapping: pairsToObject(episodeMapRows.value),
      rssUrls: rssText.value.split('\n').map(s => s.trim()).filter(Boolean)
    })
    targetDialog.value = false
    await loadTargets()
    ElMessage.success('作品映射已保存')
  } finally { busy.value = false }
}

function buildEmbyDraft() {
  return {
    embyUrl: settings.value?.embyUrl || '',
    embyApiKey: settings.value?.embyApiKey || '',
    libraryIds: libraryText.value.split(',').map(s => s.trim()).filter(Boolean),
    embyMappings: parseMappings(embyMappingText.value)
  }
}

async function saveSettings() {
  busy.value = true
  try {
    settings.value.embyMappings = parseMappings(embyMappingText.value)
    settings.value.downloaderMappings = parseMappings(downloaderMappingText.value)
    settings.value.libraryIds = libraryText.value.split(',').map(s => s.trim()).filter(Boolean)
    applySettings((await api.put('/api/v2/config', { ...config.value, upgrade: settings.value })).data)
    await loadStatus()
    ElMessage.success('设置已保存')
  } catch (e) {
    if (!e.status) ElMessage.error(e.message)
    else throw e
  } finally { busy.value = false }
}

async function testLocalRoots() {
  busy.value = true
  try {
    detail.value = (await api.get(`${base}/local/test`)).data
    detailTitle.value = '本地媒体目录自检'
    correctionForm.value = null
    detailDialog.value = true
  } finally { busy.value = false }
}

async function testEmbyDraft() {
  busy.value = true
  try {
    const draft = buildEmbyDraft()
    detail.value = (await api.post(`${base}/emby/test`, draft)).data
    detailTitle.value = 'Emby 连接与媒体库'
    correctionForm.value = null
    detailDialog.value = true
  } catch (e) {
    if (!e.status) ElMessage.error(e.message)
    else throw e
  } finally { busy.value = false }
}

async function syncLibraries() {
  busy.value = true
  try {
    const draft = buildEmbyDraft()
    if (!draft.libraryIds.length) { ElMessage.warning('请先填写媒体库 ID'); return }
    for (const id of draft.libraryIds) await api.post(`${base}/emby/sync`, { libraryId: id, ...draft })
    await Promise.all([loadStatus(), loadJobs()])
    ElMessage.success('已触发媒体库索引')
  } catch (e) {
    if (!e.status) ElMessage.error(e.message)
    else throw e
  } finally { busy.value = false }
}

function suggestModels(query, done) {
  const filter = (query || '').toLowerCase()
  done(modelRows.value.filter(id => id.toLowerCase().includes(filter)).map(value => ({ value })))
}

async function probeAi(actionName) {
  if (aiBusy.value || !aiReady.value) return
  const { aiBaseUrl, aiApiKey, aiModel, clearAiKey } = settings.value
  if (actionName === 'test' && !aiModel?.trim()) return
  const current = ++aiRequest
  aiBusy.value = actionName
  aiFeedback.value = ''
  aiError.value = false
  try {
    const { data } = await api.post(`${base}/ai/${actionName}`, { aiBaseUrl, aiApiKey, aiModel, clearAiKey }, { silent: true })
    if (current !== aiRequest) return
    if (actionName === 'models') {
      modelRows.value = [...new Set(data.data.map(row => row?.id).filter(id => typeof id === 'string' && id.trim()))]
      aiFeedback.value = modelRows.value.length ? `已获取 ${modelRows.value.length} 个模型，点击输入框选择。` : '服务未列出模型，请直接输入模型 ID。'
    } else {
      draftTested.value = true
      aiFeedback.value = `${data.model} 的连接自检通过。`
    }
  } catch (error) {
    if (current !== aiRequest) return
    if (actionName === 'test') draftTested.value = false
    else modelRows.value = []
    aiError.value = true
    aiFeedback.value = error.message + (actionName === 'models' ? '。也可直接输入模型 ID 后自检。' : '')
  } finally {
    if (current === aiRequest) aiBusy.value = ''
  }
}

async function showJob(job) {
  detail.value = (await api.get(`${base}/jobs/${job.id}`)).data
  detailTitle.value = '逐文件提交与事件'
  correctionForm.value = null
  detailDialog.value = true
}

function showCandidate(row) {
  detail.value = clone(row)
  detailTitle.value = '候选证据'
  correctionForm.value = {
    resolution: row.resolution || null,
    languages: [...(row.languages || [])],
    sourceType: row.sourceType || '',
    subtitlePackaging: row.subtitlePackaging || '',
    codec: row.codec || '',
    correction: row.correction || 1,
    groups: [...(row.groups || [])]
  }
  detailDialog.value = true
}

async function resolveCandidateStructured() {
  if (detail.value?.targetId !== selectedTarget.value?.id || !correctionForm.value) return
  busy.value = true
  try {
    await api.post(`${base}/candidates/${detail.value.id}/resolve`, {
      ...detail.value,
      ...correctionForm.value
    })
    detailDialog.value = false
    await loadCandidates()
    ElMessage.success('修正已提交并重新验证')
  } finally { busy.value = false }
}

function stopTimer() { clearInterval(timer); timer = undefined }
onMounted(reload)
onActivated(() => { stopTimer(); timer = setInterval(() => { Promise.all([loadStatus(), loadJobs()]).catch(() => {}) }, 10000) })
onDeactivated(stopTimer)
onBeforeUnmount(stopTimer)
</script>

<style scoped>
.upgrade-page { padding-bottom: 8px; }
.upgrade-tabs { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.upgrade-tabs :deep(.el-tabs__header) { flex-shrink: 0; }
.upgrade-tabs :deep(.el-tabs__content) { flex: 1; min-height: 0; overflow: hidden; border-radius: 8px; background: var(--el-bg-color); }
.upgrade-tabs :deep(.el-tab-pane) { height: 100%; }
.dialog-body { padding: 4px 14px 16px 4px; display: flex; flex-direction: column; gap: 12px; }
.diag-bar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; }
.native-table { border: 1px solid var(--el-border-color-lighter); border-radius: 8px; overflow: hidden; }
.pair-editor { width: 100%; display: flex; flex-direction: column; gap: 8px; }
.pair-row { display: flex; align-items: center; gap: 6px; width: 100%; }
.pair-row :deep(.el-input) { flex: 1; }
.inline-pair { display: flex; gap: 8px; width: 100%; }
.inline-pair :deep(.el-select) { flex: 1; }
.full-width { width: 100%; }
.detail { max-height: 50vh; overflow: auto; white-space: pre-wrap; word-break: break-word; font-size: 12px; margin: 0; }
</style>
