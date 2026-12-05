<template>
  <el-dialog
      :model-value="modelValue"
      :title="selectedTarget ? `${selectedTarget.title} · 版本与候选` : '作品详情'"
      center
      @update:model-value="v => $emit('update:modelValue', v)">
    <el-scrollbar class="dialog-scroll" always>
      <div v-if="selectedTarget" class="dialog-body">
        <div class="detail-header">
          <div class="coverage-chips">
            <el-tag v-if="targetCoverage" size="small" type="info">
              {{ targetCoverage.expectedKnown ? `已播 ${targetCoverage.expectedChapters.length} 集` : '章节资料待补齐' }}
            </el-tag>
            <el-tag v-if="targetCoverage" size="small" :type="targetCoverage.missingChapters.length ? 'warning' : 'success'">
              尚缺 {{ targetCoverage.missingChapters.length }} 集
            </el-tag>
            <el-tag v-if="targetCoverage?.waitingEvidence" size="small" type="warning">
              {{ targetCoverage.waitingEvidence }} 条待补证
            </el-tag>
            <el-tag v-if="targetCoverage?.identityConflicts" size="small" type="danger">
              {{ targetCoverage.identityConflicts }} 条身份冲突
            </el-tag>
          </div>
          <div class="inline-actions">
            <el-button bg text size="small" :loading="busy" @click="$emit('reanalyze', selectedTarget)">重新分析</el-button>
            <el-button bg text size="small" :loading="busy" @click="$emit('export-preview', selectedTarget.id)">导出预演</el-button>
          </div>
        </div>

        <el-tabs v-model="innerTab">
          <el-tab-pane :label="`已有版本 (${(versionPage.items || []).length})`" name="versions">
            <el-empty v-if="!(versionPage.items || []).length" description="尚无已接管或已安装版本"/>
            <el-table v-else :data="versionPage.items || []" size="small" class="native-table" stripe>
              <el-table-column prop="path" label="文件路径" min-width="260" show-overflow-tooltip/>
              <el-table-column label="来源" width="120">
                <template #default="{ row }">
                  <el-tag size="small" type="info">{{ jobLabels[row.origin] || row.origin }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="130">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.active ? 'success' : statusTagType(row.state)">
                    {{ row.active ? '现有版本' : jobLabels[row.state] || '已替换' }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="防替换保护" width="100" align="center">
                <template #default="{ row }">
                  <el-switch :model-value="row.protectedVersion" :disabled="!row.active" @change="v => $emit('protect', row, v)"/>
                </template>
              </el-table-column>
            </el-table>
            <div v-if="versionOffset > 0 || versionPage.hasMore" class="pager">
              <el-button bg text size="small" :disabled="versionOffset === 0" @click="$emit('prev-versions')">上一页</el-button>
              <el-button bg text size="small" :disabled="!versionPage.hasMore" @click="$emit('next-versions')">下一页</el-button>
            </div>
          </el-tab-pane>

          <el-tab-pane :label="`候选对比 (${(candidatePage.items || []).length})`" name="candidates">
            <div class="candidate-toolbar">
              <el-select
                  :model-value="candidateStateFilter"
                  clearable
                  size="small"
                  placeholder="按候选状态筛选"
                  class="filter-select"
                  @change="v => $emit('change-candidate-filter', v || '')">
                <el-option v-for="st in candidateStateOptions" :key="st" :value="st" :label="jobLabels[st] || st"/>
              </el-select>
            </div>
            <el-empty v-if="!(candidatePage.items || []).length" description="暂无候选发布记录"/>
            <el-table v-else :data="candidatePage.items || []" size="small" class="native-table" stripe>
              <el-table-column prop="title" label="发布标题" min-width="240" show-overflow-tooltip/>
              <el-table-column label="裁决" width="130">
                <template #default="{ row }">
                  <el-tag size="small" :type="statusTagType(row.state)">{{ jobLabels[row.state] || row.state }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="reason" label="说明" min-width="200" show-overflow-tooltip/>
              <el-table-column label="操作" width="110" align="right">
                <template #default="{ row }">
                  <el-button bg text size="small" @click="$emit('show-candidate', row)">查看 / 修正</el-button>
                </template>
              </el-table-column>
            </el-table>
            <div v-if="candidateOffset > 0 || candidatePage.hasMore" class="pager">
              <el-button bg text size="small" :disabled="candidateOffset === 0" @click="$emit('prev-candidates')">上一页</el-button>
              <el-button bg text size="small" :disabled="!candidatePage.hasMore" @click="$emit('next-candidates')">下一页</el-button>
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>
    </el-scrollbar>
  </el-dialog>
</template>

<script setup>
import { ref, watch } from 'vue'
import { jobLabels, statusTagType } from '@/js/upgrade.js'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  selectedTarget: { type: Object, default: null },
  targetCoverage: { type: Object, default: null },
  versionPage: { type: Object, default: () => ({ items: [], hasMore: false }) },
  candidatePage: { type: Object, default: () => ({ items: [], hasMore: false }) },
  versionOffset: { type: Number, default: 0 },
  candidateOffset: { type: Number, default: 0 },
  candidateStateFilter: { type: String, default: '' },
  candidateStateOptions: { type: Array, default: () => [] },
  busy: { type: Boolean, default: false }
})

defineEmits([
  'update:modelValue', 'reanalyze', 'export-preview', 'protect',
  'prev-versions', 'next-versions', 'change-candidate-filter',
  'show-candidate', 'prev-candidates', 'next-candidates'
])

const innerTab = ref('candidates')
watch(() => props.selectedTarget?.id, () => { innerTab.value = 'candidates' })
</script>

<style scoped>
.dialog-scroll { max-height: 68vh; }
.dialog-body { padding: 4px 12px 12px 4px; display: flex; flex-direction: column; gap: 12px; }
.detail-header { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; padding: 10px 12px; border-radius: 8px; background: var(--el-fill-color-light); }
.coverage-chips { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.inline-actions { display: flex; align-items: center; gap: 6px; }
.candidate-toolbar { display: flex; justify-content: flex-end; margin-bottom: 8px; }
.filter-select { width: 170px; }
.native-table { border: 1px solid var(--el-border-color-lighter); border-radius: 8px; overflow: hidden; }
.pager { display: flex; justify-content: flex-end; gap: 8px; padding-top: 8px; }
</style>
