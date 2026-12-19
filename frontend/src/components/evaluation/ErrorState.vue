<script setup lang="ts">
import {WarningFilled} from '@element-plus/icons-vue'

/** 加载失败态：说明原因并给出重试入口，避免页面停留在上一份数据上。 */
defineProps<{message:string}>()
defineEmits<{(event:'retry'):void}>()
</script>

<template>
  <div class="ev-error" role="alert">
    <el-icon class="ev-error-icon"><WarningFilled/></el-icon>
    <div class="ev-error-copy">
      <strong>加载失败</strong>
      <p>{{message}}</p>
    </div>
    <el-button @click="$emit('retry')">重新加载</el-button>
  </div>
</template>

<style scoped>
.ev-error{display:flex;align-items:center;gap:var(--ev-space-3);padding:var(--ev-space-3) var(--ev-space-4);margin-bottom:var(--ev-space-4);border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-danger-soft)}
.ev-error-icon{flex:none;color:var(--ev-danger);font-size:20px}
.ev-error-copy{flex:1;min-width:0}
.ev-error-copy strong{display:block;color:var(--ev-text-strong);font-size:var(--ev-font-body);font-weight:600}
.ev-error-copy p{margin:2px 0 0;color:var(--ev-text-secondary);font-size:var(--ev-font-note);line-height:20px}
</style>
