<script setup lang="ts">
/** 可复用的圣诞树标识：用于侧边栏 logo、空态等小尺寸场景。 */
withDefaults(defineProps<{size?:number}>(),{size:26})
</script>

<template>
  <span class="holiday-tree" :style="{width:`${size}px`,height:`${Math.round(size*1.25)}px`}" aria-hidden="true">
    <svg viewBox="0 0 32 40" focusable="false">
      <rect x="14" y="32" width="4" height="7" rx="1.6" fill="#7c5a3a"/>
      <path d="M16 2 L17.7 5.4 21.4 6 18.7 8.6 19.4 12.2 16 10.4 12.6 12.2 13.3 8.6 10.6 6 14.3 5.4Z" fill="#e3bd63"/>
      <path d="M16 8 L26 20 H6 Z" fill="#3da276"/>
      <path d="M16 15 L28 28 H4 Z" fill="#2b8a63"/>
      <path d="M16 22 L31 36 H1 Z" fill="#1d6a4a"/>
      <path d="M16 15 L16 28 H4 Z" fill="#49b083" opacity=".35"/>
      <path d="M16 22 L16 36 H1 Z" fill="#2f9871" opacity=".3"/>
      <circle cx="11" cy="24" r="1.7" fill="#e3bd63"/>
      <circle cx="21" cy="29" r="1.7" fill="#c4554c"/>
      <circle cx="14.5" cy="32.5" r="1.4" fill="#f3f8f2"/>
    </svg>
  </span>
</template>

<style scoped>
.holiday-tree{display:inline-block;line-height:0;pointer-events:none}
.holiday-tree svg{display:block;width:100%;height:100%}
</style>
