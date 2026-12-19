<script setup lang="ts">
/** 评价模块页面骨架：主体（可选眉标、标题、说明）＋ 右侧动作区（最多 1 主 + 2 次 + 1 更多）。 */
defineProps<{eyebrow?:string;title:string;description?:string}>()
</script>

<template>
  <header class="ev-page-header">
    <div class="ev-page-heading">
      <span v-if="eyebrow" class="ev-eyebrow">{{eyebrow}}</span>
      <h1>{{title}}</h1>
      <p v-if="description">{{description}}</p>
      <slot name="description"/>
    </div>
    <div v-if="$slots.actions" class="ev-page-actions"><slot name="actions"/></div>
  </header>
</template>

<style scoped>
.ev-page-header{display:flex;align-items:flex-start;justify-content:space-between;gap:var(--ev-space-6);margin-bottom:var(--ev-space-5)}
.ev-page-heading{min-width:0}
.ev-eyebrow{display:block;margin-bottom:var(--ev-space-2);color:var(--app-primary);font-size:var(--ev-font-hint);font-weight:600;letter-spacing:.08em}
.ev-page-heading h1{margin:0;color:var(--ev-text-strong);font-size:var(--ev-font-h1);font-weight:600;line-height:32px}
.ev-page-heading p{max-width:760px;margin:var(--ev-space-2) 0 0;color:var(--ev-text-secondary);font-size:var(--ev-font-note);line-height:20px}
.ev-page-actions{display:flex;flex:none;align-items:center;gap:var(--ev-space-2);flex-wrap:wrap;justify-content:flex-end}
.ev-page-actions :deep(.el-select){min-width:120px}
@media(max-width:760px){.ev-page-header{flex-direction:column;gap:var(--ev-space-3)}.ev-page-actions{width:100%;justify-content:flex-start}}
</style>
