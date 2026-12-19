<script setup lang="ts">
/** 抽屉/弹窗底部动作条：危险动作在左、次按钮在右、主按钮最右。 */
</script>

<template>
  <div class="ev-action-bar">
    <div class="ev-action-left"><slot name="danger"/></div>
    <div class="ev-action-right"><slot/></div>
  </div>
</template>

<style scoped>
.ev-action-bar{display:flex;align-items:center;justify-content:space-between;gap:var(--ev-space-4);padding-top:var(--ev-space-3);border-top:1px solid var(--ev-border)}
.ev-action-left,.ev-action-right{display:flex;align-items:center;gap:var(--ev-space-2)}
</style>
