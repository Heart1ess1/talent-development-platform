<script setup lang="ts">
/** 可复用的圣诞帽：纯内联 SVG，可放在任意 logo/图标右上角。 */
withDefaults(defineProps<{size?:number;tilt?:number}>(),{size:22,tilt:-14})
</script>

<template>
  <span class="santa-hat" :style="{width:`${size}px`,height:`${Math.round(size*0.78)}px`,transform:`rotate(${tilt}deg)`}" aria-hidden="true">
    <svg viewBox="0 0 44 34" focusable="false">
      <path d="M2 28C2 14 12 3.5 27 5.5 36 6.5 40.5 12 35 13.5 24 15.5 18 21 18 28Z" fill="#b8362f"/>
      <path d="M2 28C2 22 4 16.5 8.5 12.5 11.5 9.5 16 6.5 22 6.5 27 7 30.5 9 31.8 12 24.5 13 19 17 16 22 14 25 13 26.5 12 28Z" fill="#d1483f" opacity=".85"/>
      <circle cx="35" cy="9" r="6" fill="#f7fbf7"/>
      <circle cx="32.4" cy="10.6" r="3.4" fill="#e6efe8" opacity=".7"/>
      <rect x="1" y="24" width="24" height="7" rx="3.5" fill="#f7fbf7"/>
      <rect x="2.6" y="26" width="20.8" height="1.6" rx=".8" fill="#dbe7df" opacity=".8"/>
    </svg>
  </span>
</template>

<style scoped>
.santa-hat{display:inline-block;line-height:0;pointer-events:none;filter:drop-shadow(0 2px 3px rgba(6,32,22,.28))}
.santa-hat svg{display:block;width:100%;height:100%}
</style>
