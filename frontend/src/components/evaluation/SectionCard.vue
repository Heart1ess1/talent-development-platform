<script setup lang="ts">
/** 区块卡：标题行（h2 + 说明 + 右侧动作）＋ 内容。同一页面不超过 4 个。 */
defineProps<{title:string;description?:string}>()
</script>

<template>
  <section class="ev-section">
    <header class="ev-section-head">
      <div class="ev-section-copy">
        <h2>{{title}}</h2>
        <p v-if="description||$slots.description"><slot name="description">{{description}}</slot></p>
      </div>
      <div v-if="$slots.actions" class="ev-section-actions"><slot name="actions"/></div>
    </header>
    <div class="ev-section-body"><slot/></div>
  </section>
</template>

<style scoped>
.ev-section{margin-top:var(--ev-space-4);padding:var(--ev-space-5);border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface);box-shadow:var(--ev-shadow-card)}
.ev-section:first-of-type{margin-top:0}
.ev-section-head{display:flex;align-items:flex-start;justify-content:space-between;gap:var(--ev-space-4);margin-bottom:var(--ev-space-4)}
.ev-section-copy{min-width:0}
.ev-section-copy h2{margin:0;color:var(--ev-text-strong);font-size:var(--ev-font-h2);font-weight:600;line-height:26px}
.ev-section-copy p{margin:var(--ev-space-1) 0 0;color:var(--ev-text-muted);font-size:var(--ev-font-note);line-height:20px}
.ev-section-actions{display:flex;flex:none;align-items:center;gap:var(--ev-space-2);flex-wrap:wrap}
@media(max-width:760px){.ev-section-head{flex-direction:column}.ev-section-actions{width:100%}}
</style>
