<template>
  <el-scrollbar class="upgrade-scrollbar" always>
    <div class="tab-scroll-content">
      <div class="toolbar">
        <el-input
            v-model="keyword"
            clearable
            placeholder="搜索作品名称、类型或任务名"
            class="search-input"/>
        <div class="filter-pills">
          <el-button
              v-for="item in targetFilterGroups"
              :key="item.key"
              size="small"
              :type="activeFilter === item.key ? 'primary' : ''"
              :bg="activeFilter !== item.key"
              :text="activeFilter !== item.key"
              @click="$emit('update:filter', item.key)">
            {{ item.label }}
          </el-button>
        </div>
      </div>

      <el-empty v-if="!filteredItems.length" :description="items.length ? '当前筛选条件下没有匹配的作品' : '目录扫描发现番剧后将在此展示进度'"/>

      <el-table v-else :data="filteredItems" class="native-table" stripe>
        <el-table-column prop="title" label="作品" min-width="210" show-overflow-tooltip/>
        <el-table-column label="类型" width="84">
          <template #default="{ row }">
            <el-tag size="small" type="info">{{ row.type || '未知' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="premiereDate" label="首播日期" width="112"/>
        <el-table-column label="状态" min-width="160">
          <template #default="{ row }">
            <el-tag size="small" :type="rowTagType(row)">{{ targetStatusText(row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="归属任务" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            {{ campaignName(row.campaignId) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="230" align="right">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button bg text size="small" @click="$emit('open-detail', row)">版本与候选</el-button>
              <el-button bg text size="small" @click="$emit('edit-target', row)">映射</el-button>
              <el-button
                  v-if="row.yieldedSubscriptionId"
                  type="primary"
                  text
                  bg
                  size="small"
                  :disabled="busy"
                  @click="$emit('takeover', row)">
                接管
              </el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="targetOffset > 0 || targetPage.hasMore" class="pager">
        <el-button bg text size="small" :disabled="targetOffset === 0" @click="$emit('prev-page')">上一页</el-button>
        <el-button bg text size="small" :disabled="!targetPage.hasMore" @click="$emit('next-page')">下一页</el-button>
      </div>
    </div>
  </el-scrollbar>
</template>

<script setup>
import { computed, ref } from 'vue'
import { jobLabels, statusTagType, targetFilterGroups, targetStatusGroup } from '@/js/upgrade.js'

const props = defineProps({
  targetPage: { type: Object, default: () => ({ items: [], hasMore: false }) },
  targetOffset: { type: Number, default: 0 },
  campaignRows: { type: Array, default: () => [] },
  filter: { type: String, default: 'ALL' },
  busy: { type: Boolean, default: false }
})

defineEmits(['update:filter', 'open-detail', 'edit-target', 'takeover', 'prev-page', 'next-page'])

const keyword = ref('')
const activeFilter = computed(() => props.filter || 'ALL')
const items = computed(() => props.targetPage?.items || [])

const filteredItems = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return items.value.filter(row => {
    if (activeFilter.value !== 'ALL' && targetStatusGroup(row) !== activeFilter.value) return false
    if (!q) return true
    const cName = campaignName(row.campaignId).toLowerCase()
    return (row.title || '').toLowerCase().includes(q)
      || (row.type || '').toLowerCase().includes(q)
      || cName.includes(q)
  })
})

function campaignName(id) {
  if (!id) return '未分配'
  return props.campaignRows.find(c => c.id === id)?.name || id
}

function targetStatusText(row) {
  if (row.excluded) return '已排除'
  if (row.yieldedSubscriptionId) return jobLabels.YIELDED_TO_MANUAL_SUBSCRIPTION
  return jobLabels[row.state] || row.state || '监控中'
}

function rowTagType(row) {
  if (row.excluded) return 'info'
  if (row.yieldedSubscriptionId) return 'warning'
  return statusTagType(row.state)
}
</script>

<style scoped>
.upgrade-scrollbar { height: 100%; }
.tab-scroll-content { width: min(100%, 1180px); min-width: 0; margin: 0 auto; padding: 20px 24px 36px; display: flex; flex-direction: column; gap: 14px; }
.toolbar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; }
.search-input { width: min(280px, 100%); }
.filter-pills { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.native-table { border: 1px solid var(--el-border-color-lighter); border-radius: 10px; overflow: hidden; }
.row-actions { display: inline-flex; align-items: center; gap: 4px; }
.pager { display: flex; justify-content: flex-end; gap: 8px; padding-top: 6px; }
@media (max-width: 700px) { .tab-scroll-content { padding: 16px 8px 28px; } }
</style>
