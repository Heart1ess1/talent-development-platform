<script setup lang="ts">
/** 页头装饰用的小麋鹿：纯内联 SVG，静态展示，不参与布局也不拦截鼠标。 */
withDefaults(defineProps<{size?:number}>(),{size:46})
</script>

<template>
  <span class="reindeer" :style="{width:`${size}px`,height:`${Math.round(size*0.92)}px`}" aria-hidden="true">
    <svg viewBox="0 0 60 55" focusable="false">
      <!-- 腿 -->
      <g fill="#efd3b6">
        <rect x="18.4" y="35" width="3.4" height="16" rx="1.7"/>
        <rect x="24.4" y="37" width="3.4" height="14" rx="1.7"/>
        <rect x="36.6" y="36" width="3.4" height="15" rx="1.7"/>
        <rect x="42.6" y="34" width="3.4" height="17" rx="1.7"/>
      </g>
      <!-- 躯干 -->
      <path d="M13 30 Q13 20 25 19 L41 19 Q49 20 49 28 Q49 36 41 36 L21 36 Q13 36 13 30 Z" fill="#fbeedd"/>
      <path d="M13 30 Q13 24 20 21 L20 36 L21 36 Q13 36 13 30 Z" fill="#f3ddc4" opacity=".55"/>
      <!-- 尾巴 -->
      <path d="M13 26 Q10 27 10.5 30.5 Q11 33 14 32" stroke="#f3ddc4" stroke-width="2.2" stroke-linecap="round" fill="none"/>
      <!-- 脖子与头 -->
      <path d="M41 20 L44 11 Q46 7 50 7.6 Q55 8.4 55.4 12.4 Q55.8 16 51 16.6 L49 22 Z" fill="#fbeedd"/>
      <!-- 耳朵 -->
      <path d="M47.4 8.4 Q44.4 4.6 47.6 4.2 Q49.6 4.6 50 6.4 Z" fill="#f3ddc4"/>
      <!-- 鹿角 -->
      <g stroke="#f6e3cc" stroke-width="1.5" stroke-linecap="round" fill="none">
        <path d="M48.6 7.2 Q46.6 3.4 47.4 .8"/>
        <path d="M47.2 5.2 Q44.8 4 43.6 1.6"/>
        <path d="M48.8 7 Q51 3.4 53.8 2.2"/>
        <path d="M50.4 5.4 Q52.6 5.6 54.6 4.2"/>
      </g>
      <!-- 围巾与铃铛 -->
      <path d="M42.4 19.6 L49 21.6 L48 25.4 L41.6 23.4 Z" fill="#e8c05e"/>
      <circle cx="45.6" cy="25.6" r="2.4" fill="#f2cf7d"/>
      <circle cx="45.6" cy="26.8" r=".7" fill="#c99b34"/>
      <!-- 眼睛与鼻头 -->
      <circle cx="52.4" cy="11.6" r=".95" fill="#3a2a24"/>
      <circle cx="55.6" cy="13" r="1.15" fill="#c98f4a"/>
      <!-- 鹿角上的小暖光，作为克制的节日点缀 -->
      <circle cx="43.6" cy="1.6" r="1.5" fill="#f7dc9a" opacity=".9"/>
    </svg>
  </span>
</template>

<style scoped>
.reindeer{display:inline-block;line-height:0;pointer-events:none;opacity:.96}
.reindeer svg{display:block;width:100%;height:100%}
</style>
