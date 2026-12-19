<script setup lang="ts">
/** 筛选条：左侧条件、右侧固定查询/重置；条件超过 5 个时由调用方收进“更多筛选”。 */
defineProps<{more?:boolean}>()
defineEmits<{(event:'search'):void;(event:'reset'):void}>()
</script>

<template>
  <div class="ev-filter-bar">
    <div class="ev-filter-fields"><slot/></div>
    <div class="ev-filter-actions">
      <slot name="actions"/>
      <el-button type="primary" @click="$emit('search')">查询</el-button>
      <el-button @click="$emit('reset')">重置</el-button>
    </div>
  </div>
</template>

<style scoped>
.ev-filter-bar{display:flex;align-items:center;justify-content:space-between;gap:var(--ev-space-3);min-height:56px;padding:var(--ev-space-2) var(--ev-space-3);margin-bottom:var(--ev-space-3);border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface)}
.ev-filter-fields{display:flex;align-items:center;gap:var(--ev-space-3);flex-wrap:wrap;min-width:0}
.ev-filter-actions{display:flex;flex:none;align-items:center;gap:var(--ev-space-2)}
.ev-filter-fields :deep(.el-select),.ev-filter-fields :deep(.el-input){width:180px}
@media(max-width:760px){.ev-filter-bar{flex-direction:column;align-items:stretch}.ev-filter-fields :deep(.el-select),.ev-filter-fields :deep(.el-input),.ev-filter-fields :deep(.el-date-editor){width:100%}.ev-filter-actions{justify-content:flex-end}}
</style>
