<script setup lang="ts">
/**
 * 加载骨架：替代全屏遮罩，避免长列表切换时页面闪烁。
 * variant=table 画表头 + 5 行；card 画 3 行灰条；text 画 2 行。
 */
withDefaults(defineProps<{variant?:'table'|'card'|'text';rows?:number}>(),{variant:'card',rows:3})
</script>

<template>
  <div class="ev-skeleton" :class="`is-${variant}`" role="status" aria-label="加载中">
    <div v-for="row in rows" :key="row" class="ev-skeleton-row"><i/><i/><i/></div>
  </div>
</template>

<style scoped>
.ev-skeleton{display:flex;flex-direction:column;gap:var(--ev-space-2);padding:var(--ev-space-1) 0}
.ev-skeleton-row{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:var(--ev-space-3)}
.ev-skeleton-row i{display:block;height:14px;border-radius:var(--ev-radius-control);background:linear-gradient(90deg,#f1f2f4,#e9eaee,#f1f2f4)}
.ev-skeleton.is-card .ev-skeleton-row i:first-child{grid-column:span 1}
.ev-skeleton.is-card .ev-skeleton-row{grid-template-columns:2fr 1fr 1fr}
.ev-skeleton.is-table .ev-skeleton-row{grid-template-columns:repeat(5,minmax(0,1fr))}
.ev-skeleton.is-table .ev-skeleton-row:first-child i{height:12px;background:#f4f5f7}
.ev-skeleton.is-text .ev-skeleton-row{grid-template-columns:1fr}
.ev-skeleton.is-text .ev-skeleton-row i{height:12px}
</style>
