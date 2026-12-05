<template>
  <el-scrollbar class="upgrade-scrollbar" always>
    <div class="tab-scroll-content">
      <div class="toolbar">
        <div class="filter-pills">
          <el-button
              v-for="pill in quickPills"
              :key="pill.value"
              size="small"
              :type="jobStateFilter === pill.value ? 'primary' : ''"
              :bg="jobStateFilter !== pill.value"
              :text="jobStateFilter !== pill.value"
              @click="$emit('select-state', pill.value)">
            {{ pill.label }}
          </el-button>
        </div>
        <el-select
            :model-value="jobStateFilter"
            clearable
            placeholder="精确状态筛选"
            class="state-select"
            @change="val => $emit('select-state', val || '')">
          <el-option v-for="st in jobStateOptions" :key="st" :value="st" :label="jobLabels[st] || st"/>
        </el-select>
      </div>

      <el-empty v-if="!items.length" description="暂无符合条件的执行记录"/>

      <el-table v-else :data="items" class="native-table" stripe>
        <el-table-column label="类型" width="110">
          <template #default="{ row }">
            <el-tag size="small" type="info">{{ kindLabel(row.kind) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="当前阶段" min-width="175">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.state)">{{ jobLabels[row.state] || row.state }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="message" label="原因与进度" min-width="260" show-overflow-tooltip/>
        <el-table-column label="操作" width="260" align="right">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button bg text size="small" @click="$emit('show-job', row)">逐文件详情</el-button>
              <el-button v-if="canRetryJob(row)" bg text size="small" :disabled="busy" @click="$emit('retry-job', row)">重试</el-button>
              <el-button v-if="canCancelJob(row)" bg text size="small" :disabled="busy" @click="$emit('cancel-job', row)">取消</el-button>
              <el-button v-if="row.state === 'CLEANUP_PENDING'" bg text size="small" type="warning" :disabled="busy" @click="$emit('resolve-cleanup', row)">保留旧版</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="jobOffset > 0 || jobPage.hasMore" class="pager">
        <el-button bg text size="small" :disabled="jobOffset === 0" @click="$emit('prev-page')">上一页</el-button>
        <el-button bg text size="small" :disabled="!jobPage.hasMore" @click="$emit('next-page')">下一页</el-button>
      </div>
    </div>
  </el-scrollbar>
</template>

<script setup>
import { computed } from 'vue'
import { canCancelJob, canRetryJob, jobLabels, statusTagType } from '@/js/upgrade.js'

const props = defineProps({
  jobPage: { type: Object, default: () => ({ items: [], hasMore: false }) },
  jobOffset: { type: Number, default: 0 },
  jobStateFilter: { type: String, default: '' },
  jobStateOptions: { type: Array, default: () => [] },
  busy: { type: Boolean, default: false }
})

defineEmits(['select-state', 'show-job', 'retry-job', 'cancel-job', 'resolve-cleanup', 'prev-page', 'next-page'])

const items = computed(() => props.jobPage?.items || [])

const quickPills = [
  { value: '', label: '全部' },
  { value: 'DOWNLOADING', label: '下载中' },
  { value: 'VERIFYING', label: '校验中' },
  { value: 'CLEANUP_PENDING', label: '清理待处理' },
  { value: 'NEEDS_REVIEW', label: '需修正' },
  { value: 'FAILED', label: '失败' },
  { value: 'COMPLETED', label: '已完成' }
]

const kindMap = {
  UPGRADE: '自动洗版',
  CATALOG: '目录扫描',
  SUBJECT: '元数据补齐',
  TARGET: '资源检索',
  LOCAL: '本地索引',
  EMBY: 'Emby 索引'
}
const kindLabel = kind => kindMap[kind] || kind || '任务'
</script>

<style scoped>
.upgrade-scrollbar { height: 100%; }
.tab-scroll-content { width: min(100%, 1180px); min-width: 0; margin: 0 auto; padding: 20px 24px 36px; display: flex; flex-direction: column; gap: 14px; }
.toolbar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; }
.filter-pills { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.state-select { width: 170px; }
.native-table { border: 1px solid var(--el-border-color-lighter); border-radius: 10px; overflow: hidden; }
.row-actions { display: inline-flex; align-items: center; gap: 4px; }
.pager { display: flex; justify-content: flex-end; gap: 8px; padding-top: 6px; }
@media (max-width: 700px) { .tab-scroll-content { padding: 16px 8px 28px; } }
</style>
