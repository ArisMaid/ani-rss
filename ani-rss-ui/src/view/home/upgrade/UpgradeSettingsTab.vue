<template>
  <el-scrollbar class="upgrade-scrollbar" always>
    <div v-if="settings" class="tab-scroll-content settings-content">
      <section class="settings-section">
        <div class="section-heading">
          <div>
            <h3>媒体目录与路径</h3>
            <el-text size="small" type="info">无需 Emby 即可直接基于本地媒体目录运行；暂存目录不可与媒体根目录重叠。</el-text>
          </div>
          <div class="inline-actions">
            <el-button bg text size="small" :loading="busy" @click="$emit('test-local')">本地目录自检</el-button>
          </div>
        </div>
        <div class="settings-form">
          <SettingsItem label="库存模式">
            <el-radio-group v-model="settings.mediaSourceMode">
              <el-radio value="LOCAL">本地媒体目录（无需 Emby）</el-radio>
              <el-radio value="EMBY">Emby 增强模式</el-radio>
            </el-radio-group>
          </SettingsItem>
          <SettingsItem label="TV / 剧集根目录">
            <el-input v-model="settings.tvRoot" placeholder="例如：D:\Media\Anime 或 /media/anime"/>
          </SettingsItem>
          <SettingsItem label="剧场版根目录">
            <el-input v-model="settings.movieRoot" placeholder="可选；留空时剧场版自动回退到 TV 根目录"/>
          </SettingsItem>
          <SettingsItem label="独立下载暂存目录">
            <el-input v-model="settings.stagingRoot" placeholder="不可与 TV / 剧场版根目录重叠"/>
          </SettingsItem>
          <SettingsItem label="下载器路径映射">
            <div class="mapping-editor">
              <div v-for="(row, idx) in downloaderRows" :key="idx" class="mapping-row">
                <el-input v-model="row.remoteRoot" placeholder="下载器内路径（如 /downloads）" @input="syncDownloaderText"/>
                <span class="arrow">→</span>
                <el-input v-model="row.localRoot" placeholder="本机对应路径（如 D:\Downloads）" @input="syncDownloaderText"/>
                <el-button bg text size="small" type="danger" @click="removeDownloaderRow(idx)">移除</el-button>
              </div>
              <el-button bg text size="small" @click="addDownloaderRow">+ 添加路径映射</el-button>
            </div>
          </SettingsItem>
          <SettingsItem label="自动清理暂存">
            <el-switch v-model="settings.autoCleanStaging"/>
            <el-text size="small" type="info">未更优候选与跨盘拷贝完成后自动清理暂存文件</el-text>
          </SettingsItem>
        </div>
      </section>

      <section v-if="settings.mediaSourceMode === 'EMBY'" class="settings-section">
        <div class="section-heading">
          <div>
            <h3>Emby 增强连接</h3>
            <el-text size="small" type="info">关联 Emby 后可直接同步媒体库并触发精准刷新。</el-text>
          </div>
          <div class="inline-actions">
            <el-button bg text size="small" :loading="busy" @click="$emit('import-emby')">从通知导入</el-button>
            <el-button bg text size="small" :loading="busy" @click="$emit('test-emby')">连接自检</el-button>
            <el-button bg text size="small" :loading="busy" @click="$emit('sync-libraries')">索引媒体库</el-button>
          </div>
        </div>
        <div class="settings-form">
          <SettingsItem label="Emby 服务地址">
            <el-input v-model="settings.embyUrl" placeholder="http://127.0.0.1:8096"/>
          </SettingsItem>
          <SettingsItem label="Emby API Key">
            <el-input v-model="settings.embyApiKey" type="password" show-password :placeholder="settings.embyKeyConfigured ? '已配置，留空保留' : '未配置'"/>
          </SettingsItem>
          <SettingsItem v-if="settings.embyKeyConfigured" label="清除已保存 Key">
            <el-switch v-model="settings.clearEmbyKey"/>
          </SettingsItem>
          <SettingsItem label="媒体库 ID">
            <el-input :model-value="libraryText" placeholder="多个 ID 以逗号分隔；可点击“连接自检”查看可用库" @update:model-value="v => $emit('update:libraryText', v)"/>
          </SettingsItem>
          <SettingsItem label="Emby 路径映射">
            <div class="mapping-editor">
              <div v-for="(row, idx) in embyRows" :key="idx" class="mapping-row">
                <el-input v-model="row.remoteRoot" placeholder="Emby 内路径（如 /media/anime）" @input="syncEmbyText"/>
                <span class="arrow">→</span>
                <el-input v-model="row.localRoot" placeholder="本机对应路径（如 D:\Media\Anime）" @input="syncEmbyText"/>
                <el-button bg text size="small" type="danger" @click="removeEmbyRow(idx)">移除</el-button>
              </div>
              <el-button bg text size="small" @click="addEmbyRow">+ 添加路径映射</el-button>
            </div>
          </SettingsItem>
        </div>
      </section>

      <section class="settings-section">
        <div class="section-heading">
          <div>
            <h3>执行参数与工具</h3>
            <el-text size="small" type="info">控制默认规则、下载并发、磁盘安全预留空间与媒体探测工具路径。</el-text>
          </div>
        </div>
        <div class="settings-form">
          <SettingsItem label="全局默认规则">
            <el-select v-model="settings.defaultPolicyId" clearable placeholder="请选择默认质量规则">
              <el-option v-for="p in policyRows" :key="p.id" :value="p.id" :label="p.name"/>
            </el-select>
          </SettingsItem>
          <SettingsItem label="洗版完成通知">
            <el-switch v-model="settings.notifications"/>
            <el-text size="small" type="info">复用已启用的消息通知渠道（含 AstrBot）</el-text>
          </SettingsItem>
          <SettingsItem label="自动下载并发">
            <el-input-number v-model="settings.downloadConcurrency" :min="1" :max="20"/>
          </SettingsItem>
          <SettingsItem label="磁盘预留空间 (GB)">
            <el-input-number :model-value="reserveGb" :min="0" :step="1" :precision="1" @update:model-value="updateReserveGb"/>
            <el-text size="small" type="info">剩余空间低于此阈值时暂停新下载</el-text>
          </SettingsItem>
          <SettingsItem label="无进展超时 (小时)">
            <el-input-number v-model="settings.noProgressHours" :min="1"/>
          </SettingsItem>
          <SettingsItem label="总等待超时 (小时)">
            <el-input-number v-model="settings.downloadTimeoutHours" :min="1"/>
          </SettingsItem>
        </div>

        <el-collapse class="advanced-collapse">
          <el-collapse-item title="工具路径、时区与 AI 辅助（可选）" name="advanced">
            <div class="settings-form">
              <SettingsItem label="时区"><el-input v-model="settings.timezone" placeholder="Asia/Shanghai"/></SettingsItem>
              <SettingsItem label="ffprobe 路径"><el-input v-model="settings.ffprobe" placeholder="留空自动从系统 PATH 查找"/></SettingsItem>
              <SettingsItem label="ffmpeg 路径"><el-input v-model="settings.ffmpeg" placeholder="留空自动从系统 PATH 查找"/></SettingsItem>
              <SettingsItem label="AI API 地址"><el-input v-model="settings.aiBaseUrl" aria-label="AI API 地址" placeholder="https://api.deepseek.com"/></SettingsItem>
              <SettingsItem label="AI API Key">
                <el-input
                    v-model="settings.aiApiKey"
                    aria-label="AI API Key"
                    type="password"
                    show-password
                    autocomplete="off"
                    :disabled="settings.clearAiKey"
                    :placeholder="savedKeyUsable ? '已配置，留空保留' : '请输入此服务的 API Key'"/>
              </SettingsItem>
              <SettingsItem v-if="settings.aiKeyConfigured" label="清除已保存密钥">
                <el-switch v-model="settings.clearAiKey" aria-label="清除已保存密钥"/>
              </SettingsItem>
              <SettingsItem label="AI 模型 ID">
                <el-autocomplete
                    v-model="settings.aiModel"
                    aria-label="模型 ID"
                    :fetch-suggestions="suggestModels"
                    :debounce="0"
                    placeholder="直接输入模型 ID，或获取模型后选择"/>
                <el-button bg text size="small" :loading="aiBusy === 'models'" :disabled="!aiReady || !!aiBusy" @click="$emit('probe-ai', 'models')">获取模型</el-button>
                <el-button bg text size="small" :loading="aiBusy === 'test'" :disabled="!aiReady || !settings.aiModel?.trim() || !!aiBusy" @click="$emit('probe-ai', 'test')">连接自检</el-button>
                <span v-if="aiFeedback" role="status" class="ai-feedback" :class="{ 'ai-error': aiError }">{{ aiFeedback }}</span>
              </SettingsItem>
              <SettingsItem label="启用 AI 辅助">
                <el-switch v-model="settings.aiEnabled" aria-label="启用辅助" :disabled="!settings.aiEnabled && !connectionTested"/>
                <el-text size="small" type="info">{{ connectionTested ? '当前连接已通过自检' : '自检通过后可启用；未启用时规则引擎仍正常工作' }}</el-text>
              </SettingsItem>
              <SettingsItem label="每日请求上限"><el-input-number v-model="settings.aiDailyRequests" :min="0"/></SettingsItem>
              <SettingsItem label="每日 Token 上限"><el-input-number v-model="settings.aiDailyTokens" :min="0" :step="100000"/></SettingsItem>
              <SettingsItem label="AI 并发"><el-input-number v-model="settings.aiConcurrency" :min="1" :max="8"/></SettingsItem>
            </div>
          </el-collapse-item>
        </el-collapse>
      </section>

      <div class="save-bar">
        <el-button type="primary" :loading="busy" :disabled="!!aiBusy || (settings.aiEnabled && !connectionTested)" @click="$emit('save-settings')">
          保存全部设置
        </el-button>
      </div>
    </div>
  </el-scrollbar>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import SettingsItem from '@/view/custom/SettingsItem.vue'
import { bytesToGb, gbToBytes, mappingRowsToText, textToMappingRows } from '@/js/upgrade.js'

const props = defineProps({
  settings: { type: Object, default: null },
  policyRows: { type: Array, default: () => [] },
  libraryText: { type: String, default: '' },
  downloaderMappingText: { type: String, default: '' },
  embyMappingText: { type: String, default: '' },
  savedKeyUsable: { type: Boolean, default: false },
  aiReady: { type: Boolean, default: false },
  connectionTested: { type: Boolean, default: false },
  aiBusy: { type: String, default: '' },
  aiFeedback: { type: String, default: '' },
  aiError: { type: Boolean, default: false },
  suggestModels: { type: Function, required: true },
  busy: { type: Boolean, default: false }
})

const emit = defineEmits([
  'update:libraryText', 'update:downloaderMappingText', 'update:embyMappingText',
  'save-settings', 'test-local', 'test-emby', 'sync-libraries', 'import-emby', 'probe-ai'
])

const downloaderRows = ref([])
const embyRows = ref([])

watch(() => props.downloaderMappingText, val => {
  if (mappingRowsToText(downloaderRows.value) !== (val || '').trim()) {
    downloaderRows.value = textToMappingRows(val)
  }
}, { immediate: true })

watch(() => props.embyMappingText, val => {
  if (mappingRowsToText(embyRows.value) !== (val || '').trim()) {
    embyRows.value = textToMappingRows(val)
  }
}, { immediate: true })

function syncDownloaderText() {
  emit('update:downloaderMappingText', mappingRowsToText(downloaderRows.value))
}
function addDownloaderRow() {
  downloaderRows.value.push({ remoteRoot: '', localRoot: '' })
}
function removeDownloaderRow(idx) {
  downloaderRows.value.splice(idx, 1)
  syncDownloaderText()
}

function syncEmbyText() {
  emit('update:embyMappingText', mappingRowsToText(embyRows.value))
}
function addEmbyRow() {
  embyRows.value.push({ remoteRoot: '', localRoot: '' })
}
function removeEmbyRow(idx) {
  embyRows.value.splice(idx, 1)
  syncEmbyText()
}

const reserveGb = computed(() => bytesToGb(props.settings?.reserveBytes))
function updateReserveGb(val) {
  if (props.settings) props.settings.reserveBytes = gbToBytes(val)
}
</script>

<style scoped>
.upgrade-scrollbar { height: 100%; }
.tab-scroll-content { width: min(100%, 920px); min-width: 0; margin: 0 auto; padding: 20px 24px 36px; display: flex; flex-direction: column; gap: 20px; }
.settings-section + .settings-section { padding-top: 20px; border-top: 1px solid var(--el-border-color-lighter); }
.section-heading { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; margin-bottom: 14px; }
.section-heading h3 { margin: 0 0 2px; font-size: 15px; font-weight: 600; }
.inline-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.settings-form { display: flex; flex-direction: column; }
.mapping-editor { width: 100%; display: flex; flex-direction: column; gap: 8px; }
.mapping-row { display: flex; align-items: center; gap: 6px; width: 100%; }
.mapping-row :deep(.el-input) { flex: 1; min-width: 0; }
.arrow { color: var(--el-text-color-secondary); flex-shrink: 0; }
.advanced-collapse { margin-top: 12px; }
.ai-feedback { flex-basis: 100%; color: var(--el-text-color-secondary); font-size: 13px; }
.ai-error { color: var(--el-color-danger); }
.save-bar { display: flex; justify-content: flex-end; padding-top: 16px; border-top: 1px solid var(--el-border-color-lighter); }
@media (max-width: 700px) {
  .tab-scroll-content { padding: 16px 8px 28px; }
  .mapping-row { flex-wrap: wrap; }
}
</style>
