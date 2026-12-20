<script setup lang="ts">
import {useId} from 'vue'

/** 页头右侧小面积节日装饰：一串暖光彩灯，只在圣诞皮肤下出现。 */
const uid=useId()
</script>

<template>
  <svg class="holiday-garland" viewBox="0 0 150 44" fill="none" role="img" aria-label="节日彩灯">
    <defs>
      <radialGradient :id="`${uid}-glow`">
        <stop offset="0" stop-color="#ffe9b0" stop-opacity=".85"/>
        <stop offset="1" stop-color="#ffe9b0" stop-opacity="0"/>
      </radialGradient>
    </defs>
    <path d="M2 8 Q75 34 148 8" stroke="#e3bd63" stroke-width="1.3" opacity=".85"/>
    <path d="M2 8 Q75 34 148 8" stroke="#f8ecc6" stroke-width=".6" opacity=".45"/>
    <g class="garland-bulbs">
      <g transform="translate(24 15)">
        <circle cx="0" cy="6" r="9" :fill="`url(#${uid}-glow)`"/>
        <path d="M0 0 V7" stroke="#e3bd63" stroke-width="1"/>
        <circle cx="0" cy="11" r="4.2" fill="#f0a97e"/>
        <circle cx="-1.2" cy="9.8" r="1.3" fill="#ffffff" opacity=".55"/>
      </g>
      <g transform="translate(53 20)">
        <circle cx="0" cy="6" r="8" :fill="`url(#${uid}-glow)`"/>
        <path d="M0 0 V7" stroke="#e3bd63" stroke-width="1"/>
        <circle cx="0" cy="11" r="4" fill="#e3bd63"/>
        <circle cx="-1.2" cy="9.8" r="1.2" fill="#ffffff" opacity=".55"/>
      </g>
      <g transform="translate(75 21.5)">
        <circle cx="0" cy="6" r="8.6" :fill="`url(#${uid}-glow)`"/>
        <path d="M0 0 V7" stroke="#e3bd63" stroke-width="1"/>
        <circle cx="0" cy="11" r="4.4" fill="#fdf8f4"/>
        <circle cx="-1.2" cy="9.8" r="1.3" fill="#ffffff" opacity=".7"/>
      </g>
      <g transform="translate(97 20)">
        <circle cx="0" cy="6" r="8" :fill="`url(#${uid}-glow)`"/>
        <path d="M0 0 V7" stroke="#e3bd63" stroke-width="1"/>
        <circle cx="0" cy="11" r="4" fill="#e3bd63"/>
        <circle cx="-1.2" cy="9.8" r="1.2" fill="#ffffff" opacity=".55"/>
      </g>
      <g transform="translate(126 15)">
        <circle cx="0" cy="6" r="9" :fill="`url(#${uid}-glow)`"/>
        <path d="M0 0 V7" stroke="#e3bd63" stroke-width="1"/>
        <circle cx="0" cy="11" r="4.2" fill="#f0a97e"/>
        <circle cx="-1.2" cy="9.8" r="1.3" fill="#ffffff" opacity=".55"/>
      </g>
    </g>
  </svg>
</template>

<style scoped>
.holiday-garland{display:block;width:126px;height:38px;pointer-events:none}
.garland-bulbs>g{animation:garland-twinkle 4.6s ease-in-out infinite}
.garland-bulbs>g:nth-child(2n){animation-delay:1.4s}
.garland-bulbs>g:nth-child(3n){animation-delay:2.6s}
@keyframes garland-twinkle{
  0%,100%{opacity:.72}
  50%{opacity:1}
}
@media (prefers-reduced-motion:reduce){
  .garland-bulbs>g{animation:none}
}
</style>
