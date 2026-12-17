<script setup lang="ts">
import {DocumentRemove} from '@element-plus/icons-vue'

/** 空态：图标 48px 弱色 + 标题 + 一句说明 + 可选主按钮；表格内可用行内精简版。 */
defineProps<{title:string;description?:string;inline?:boolean}>()
</script>

<template>
  <div class="ev-empty" :class="{inline}">
    <el-icon v-if="!inline" class="ev-empty-icon"><DocumentRemove/></el-icon>
    <strong>{{title}}</strong>
    <p v-if="description">{{description}}</p>
    <div v-if="$slots.action" class="ev-empty-action"><slot name="action"/></div>
  </div>
</template>

<style scoped>
.ev-empty{display:flex;flex-direction:column;align-items:center;gap:var(--ev-space-1);padding:var(--ev-space-10) var(--ev-space-5);text-align:center}
.ev-empty-icon{color:#c4c8ce;font-size:48px}
.ev-empty strong{color:var(--ev-text-strong);font-size:var(--ev-font-h3);font-weight:600;line-height:22px}
.ev-empty p{max-width:520px;margin:0;color:var(--ev-text-muted);font-size:var(--ev-font-note);line-height:20px}
.ev-empty-action{margin-top:var(--ev-space-2)}
.ev-empty.inline{flex-direction:row;justify-content:center;gap:var(--ev-space-2);padding:var(--ev-space-4)}
.ev-empty.inline strong{font-size:var(--ev-font-body);font-weight:400;color:var(--ev-text-secondary)}
</style>
