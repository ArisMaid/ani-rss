<template>
  <el-scrollbar class="upgrade-scrollbar" always>
    <div class="tab-scroll-content">
      <section class="panel-section">
        <div class="section-heading">
          <div>
            <h3>我的质量规则</h3>
            <el-text size="small" type="info">按顺序逐项比较质量维度，默认采用“已知优于未知、双未知继续比较下一维度”；支持多任务复用。</el-text>
          </div>
          <el-button type="primary" icon="Plus" @click="$emit('new-policy')">新建规则</el-button>
        </div>

        <el-empty v-if="!policyRows.length" description="暂无已保存的质量规则，可从下方场景预设一键创建">
          <el-button type="primary" icon="Plus" @click="$emit('new-policy')">新建质量规则</el-button>
        </el-empty>

        <el-table v-else :data="policyRows" class="native-table" stripe>
          <el-table-column label="规则名称" min-width="190">
            <template #default="{ row }">
              <div class="policy-name-cell">
                <span>{{ row.name }}</span>
                <el-tag v-if="defaultPolicyId === row.id" size="small" type="success">全局默认</el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="比较优先级" min-width="260">
            <template #default="{ row }">
              <div class="dim-tags">
                <el-tag v-for="d in (row.dimensions || [])" :key="d" size="small" type="info">
                  {{ dimensionLabels[d] || d }}
                </el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="硬条件摘要" min-width="200" show-overflow-tooltip>
            <template #default="{ row }">
              <el-text size="small" type="info">{{ policySummaryText(row) }}</el-text>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="210" align="right">
            <template #default="{ row }">
              <div class="row-actions">
                <el-button bg text size="small" :disabled="busy" @click="$emit('edit-policy', row)">编辑</el-button>
                <el-dropdown trigger="click" @command="cmd => handleCommand(cmd, row)">
                  <el-button bg text circle size="small" aria-label="更多规则操作">
                    <el-icon><MoreFilled/></el-icon>
                  </el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item v-if="defaultPolicyId !== row.id" command="default" :disabled="busy">设为全局默认</el-dropdown-item>
                      <el-dropdown-item command="duplicate" :disabled="busy">复制为新规则</el-dropdown-item>
                      <el-dropdown-item command="delete" :disabled="busy" divided>
                        <el-text type="danger">删除规则</el-text>
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section v-if="presetGroups.length" class="panel-section presets-section">
        <div class="section-heading">
          <div>
            <h3>场景预设模板库</h3>
            <el-text size="small" type="info">覆盖日常追更、BDRip 收藏、简日双语、繁体巴哈、4K HDR 剧场版、国漫与精简兼容，点击即可基于模板新建并微调。</el-text>
          </div>
          <el-tag size="small" type="info">内置 {{ presetCatalog.groups?.length || 0 }} 个字幕组 · {{ (presetCatalog.presets || []).length }} 套场景模板</el-tag>
        </div>

        <div class="preset-grid">
          <div v-for="preset in (presetCatalog.presets || [])" :key="preset.id" class="preset-card">
            <div class="preset-card-head">
              <strong>{{ preset.name }}</strong>
              <el-tag v-if="preset.category" size="small" type="primary">{{ preset.category }}</el-tag>
            </div>
            <el-text size="small" type="info" class="preset-desc">{{ preset.description }}</el-text>
            <div class="preset-card-foot">
              <el-text size="small" type="info">{{ policySummaryText(preset.policy) }}</el-text>
              <el-button bg text size="small" type="primary" @click="$emit('create-from-preset', preset)">以此新建</el-button>
            </div>
          </div>
        </div>
      </section>
    </div>
  </el-scrollbar>
</template>

<script setup>
import { computed } from 'vue'
import { MoreFilled } from '@element-plus/icons-vue'
import { dimensionLabels, policySummaryText } from '@/js/upgrade.js'

const props = defineProps({
  policyRows: { type: Array, default: () => [] },
  defaultPolicyId: { type: String, default: '' },
  presetCatalog: { type: Object, default: () => ({ groups: [], presets: [] }) },
  busy: { type: Boolean, default: false }
})

const emit = defineEmits(['new-policy', 'edit-policy', 'duplicate-policy', 'set-default', 'delete-policy', 'create-from-preset'])

const presetGroups = computed(() => props.presetCatalog?.presets || [])

function handleCommand(cmd, row) {
  if (cmd === 'default') emit('set-default', row)
  else if (cmd === 'duplicate') emit('duplicate-policy', row)
  else if (cmd === 'delete') emit('delete-policy', row)
}
</script>

<style scoped>
.upgrade-scrollbar { height: 100%; }
.tab-scroll-content { width: min(100%, 1180px); min-width: 0; margin: 0 auto; padding: 20px 24px 36px; display: flex; flex-direction: column; gap: 24px; }
.section-heading { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; margin-bottom: 14px; }
.section-heading h3 { margin: 0 0 2px; font-size: 15px; font-weight: 600; }
.native-table { border: 1px solid var(--el-border-color-lighter); border-radius: 10px; overflow: hidden; }
.policy-name-cell { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.dim-tags { display: flex; flex-wrap: wrap; gap: 4px; }
.row-actions { display: inline-flex; align-items: center; gap: 4px; }
.presets-section { padding-top: 16px; border-top: 1px solid var(--el-border-color-lighter); }
.preset-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(260px, 1fr)); gap: 12px; }
.preset-card { display: flex; flex-direction: column; gap: 8px; padding: 14px; border-radius: 10px; background: var(--el-fill-color-lighter); border: 1px solid var(--el-border-color-lighter); }
.preset-card-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.preset-card-head strong { font-size: 14px; }
.preset-desc { line-height: 1.5; flex: 1; }
.preset-card-foot { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding-top: 6px; border-top: 1px solid var(--el-border-color-extra-light); }
@media (max-width: 700px) { .tab-scroll-content { padding: 16px 8px 28px; } }
</style>
