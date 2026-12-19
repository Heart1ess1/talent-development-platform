<script setup lang="ts">
import type {Component} from 'vue'

/** 统计卡：标签 12px、数值 28px/600、可选口径说明 12px；点击态只用于可跳转卡片。 */
defineProps<{
  label:string
  value:string|number
  hint?:string
  tone?:'primary'|'success'|'warning'|'danger'|'info'
  icon?:Component
}>()
</script>

<template>
  <article class="ev-stat-card" :class="`tone-${tone||'primary'}`">
    <span v-if="icon" class="ev-stat-icon"><el-icon><component :is="icon"/></el-icon></span>
    <div class="ev-stat-body">
      <small>{{label}}</small>
      <strong class="ev-nums">{{value}}</strong>
      <span v-if="hint">{{hint}}</span>
    </div>
  </article>
</template>

<style scoped>
.ev-stat-card{display:flex;align-items:center;gap:var(--ev-space-3);min-height:96px;padding:var(--ev-space-4) var(--ev-space-5);border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface);box-shadow:var(--ev-shadow-card)}
.ev-stat-icon{display:flex;width:40px;height:40px;flex:none;align-items:center;justify-content:center;border-radius:var(--ev-radius-card);font-size:20px}
.ev-stat-body{min-width:0}
.ev-stat-body small{display:block;color:var(--ev-text-muted);font-size:var(--ev-font-hint);line-height:18px}
.ev-stat-body strong{display:block;margin:2px 0;color:var(--ev-text-strong);font-size:var(--ev-font-metric);font-weight:600;line-height:34px}
.ev-stat-body span{display:block;color:var(--ev-text-muted);font-size:var(--ev-font-hint);line-height:18px}
.tone-primary .ev-stat-icon{color:var(--app-primary);background:var(--app-primary-soft)}
.tone-success .ev-stat-icon{color:var(--ev-success);background:var(--ev-success-soft)}
.tone-warning .ev-stat-icon{color:var(--ev-warning);background:var(--ev-warning-soft)}
.tone-danger .ev-stat-icon{color:var(--ev-danger);background:var(--ev-danger-soft)}
.tone-info .ev-stat-icon{color:var(--ev-info);background:var(--ev-info-soft)}
</style>
