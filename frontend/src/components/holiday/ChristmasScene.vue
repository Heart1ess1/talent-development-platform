<script setup lang="ts">
import {useId} from 'vue'

/**
 * 登录页圣诞主视觉：雪夜、圣诞树、圣诞老人与礼物。
 * 纯内联 SVG 绘制，分层阴影与暖光营造插画感；动效只做轻微呼吸/摇摆，尊重 prefers-reduced-motion。
 */
const uid=useId()
</script>

<template>
  <svg class="christmas-scene" viewBox="0 0 520 640" preserveAspectRatio="xMidYMax slice" role="img" aria-label="圣诞夜景插画">
    <defs>
      <linearGradient :id="`${uid}-sky`" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0" stop-color="#210710"/>
        <stop offset=".52" stop-color="#3e0d19"/>
        <stop offset="1" stop-color="#5c1322"/>
      </linearGradient>
      <radialGradient :id="`${uid}-moon`">
        <stop offset="0" stop-color="#f7edc9" stop-opacity=".5"/>
        <stop offset="1" stop-color="#f7edc9" stop-opacity="0"/>
      </radialGradient>
      <linearGradient :id="`${uid}-tree`" x1=".1" y1="0" x2=".9" y2="1">
        <stop offset="0" stop-color="#339e70"/>
        <stop offset="1" stop-color="#0f5a3d"/>
      </linearGradient>
      <linearGradient :id="`${uid}-snow`" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0" stop-color="#fdf9f7"/>
        <stop offset="1" stop-color="#ecd9d5"/>
      </linearGradient>
      <radialGradient :id="`${uid}-star`">
        <stop offset="0" stop-color="#f8dc95" stop-opacity=".85"/>
        <stop offset="1" stop-color="#f8dc95" stop-opacity="0"/>
      </radialGradient>
    </defs>

    <rect width="520" height="640" :fill="`url(#${uid}-sky)`"/>

    <g fill="#fbf1e8" class="scene-stars">
      <circle cx="92" cy="72" r="1.5" opacity=".55"/>
      <circle cx="148" cy="128" r="1.1" opacity=".4"/>
      <circle cx="246" cy="62" r="1.8" opacity=".7"/>
      <circle cx="312" cy="118" r="1.2" opacity=".45"/>
      <circle cx="366" cy="58" r="1.4" opacity=".6"/>
      <circle cx="466" cy="188" r="1.3" opacity=".45"/>
      <circle cx="420" cy="252" r="1.1" opacity=".35"/>
      <circle cx="58" cy="196" r="1.2" opacity=".4"/>
      <circle cx="180" cy="44" r="1.1" opacity=".5"/>
      <circle cx="282" cy="196" r="1.2" opacity=".3"/>
    </g>

    <g class="scene-moon">
      <circle cx="424" cy="162" r="74" :fill="`url(#${uid}-moon)`"/>
      <circle cx="424" cy="162" r="28" fill="#f8f1d8" opacity=".94"/>
      <circle cx="416" cy="154" r="6" fill="#efe4c2" opacity=".7"/>
      <circle cx="432" cy="170" r="4" fill="#efe4c2" opacity=".55"/>
    </g>

    <path d="M0 468 Q120 422 252 452 Q366 478 520 428 V640 H0Z" fill="#2f0c17" opacity=".7"/>
    <path d="M0 512 Q140 468 282 498 Q402 522 520 484 V640 H0Z" fill="#260911"/>
    <path d="M0 556 Q130 528 300 550 Q420 566 520 540 L520 640 L0 640Z" :fill="`url(#${uid}-snow)`"/>
    <path d="M0 588 Q160 570 320 586 Q430 596 520 578 L520 640 L0 640Z" fill="#ffffff" opacity=".72"/>

    <g class="scene-tree">
      <rect x="191" y="498" width="18" height="58" rx="7" fill="#6a4a2f"/>
      <rect x="191" y="498" width="7" height="58" rx="3.5" fill="#7d5b3b" opacity=".8"/>
      <path d="M200 174 L258 272 L142 272Z" fill="#0c4c35"/>
      <path d="M200 166 L248 258 L152 258Z" :fill="`url(#${uid}-tree)`"/>
      <path d="M200 230 L288 366 L112 366Z" fill="#0c4c35"/>
      <path d="M200 222 L274 352 L126 352Z" :fill="`url(#${uid}-tree)`"/>
      <path d="M200 304 L330 508 L70 508Z" fill="#0c4c35"/>
      <path d="M200 294 L314 496 L86 496Z" :fill="`url(#${uid}-tree)`"/>

      <g stroke="#eaf5ee" stroke-width="3" stroke-linecap="round" fill="none" opacity=".5">
        <path d="M152 258 Q170 268 190 258"/>
        <path d="M210 258 Q230 268 248 258"/>
        <path d="M126 352 Q146 364 168 352"/>
        <path d="M232 352 Q256 364 274 352"/>
        <path d="M86 496 Q112 512 142 496"/>
        <path d="M258 496 Q286 512 314 496"/>
      </g>

      <g class="scene-star">
        <circle cx="200" cy="152" r="40" :fill="`url(#${uid}-star)`"/>
        <path d="M200 128 L206 146 L224 148 L210 160 L214 178 L200 168 L186 178 L190 160 L176 148 L194 146Z" fill="#f3cf7d"/>
        <path d="M200 136 L203 147 L214 148 L206 154 L208 165 L200 159 L192 165 L194 154 L186 148 L197 147Z" fill="#fbeec4" opacity=".75"/>
      </g>

      <g class="scene-lights">
        <circle cx="176" cy="230" r="4.6" fill="#e3bd63"/>
        <circle cx="226" cy="242" r="4.2" fill="#c4554c"/>
        <circle cx="160" cy="316" r="4.8" fill="#f0e6c8"/>
        <circle cx="244" cy="330" r="4.8" fill="#e3bd63"/>
        <circle cx="146" cy="414" r="5.4" fill="#c4554c"/>
        <circle cx="258" cy="426" r="5.4" fill="#e3bd63"/>
        <circle cx="200" cy="462" r="4.6" fill="#f0e6c8"/>
      </g>

      <g class="scene-sparkles" fill="#fff7d9">
        <circle cx="168" cy="204" r="1.7" opacity=".85"/>
        <circle cx="232" cy="196" r="1.3" opacity=".7"/>
        <circle cx="138" cy="286" r="1.4" opacity=".7"/>
        <circle cx="268" cy="300" r="1.7" opacity=".8"/>
        <circle cx="116" cy="392" r="1.5" opacity=".65"/>
        <circle cx="288" cy="396" r="1.6" opacity=".7"/>
        <circle cx="188" cy="366" r="1.2" opacity=".55"/>
        <circle cx="222" cy="414" r="1.3" opacity=".6"/>
      </g>
    </g>

    <g class="scene-gifts">
      <g transform="translate(96 490)">
        <ellipse cx="24" cy="66" rx="30" ry="7" fill="#2a0a12" opacity=".35"/>
        <rect x="0" y="24" width="48" height="40" rx="7" fill="#c33a32"/>
        <rect x="0" y="24" width="48" height="11" rx="5.5" fill="#c9534b"/>
        <rect x="20" y="24" width="8" height="40" fill="#e3bd63" opacity=".95"/>
        <ellipse cx="16" cy="18" rx="9.5" ry="5" fill="#e3bd63" transform="rotate(-20 16 18)"/>
        <ellipse cx="32" cy="18" rx="9.5" ry="5" fill="#e3bd63" transform="rotate(20 32 18)"/>
        <circle cx="24" cy="22" r="3.6" fill="#d3a44a"/>
      </g>
      <g transform="translate(152 518)">
        <ellipse cx="18" cy="40" rx="24" ry="6" fill="#2a0a12" opacity=".3"/>
        <rect x="0" y="14" width="36" height="28" rx="6" fill="#efd9a8"/>
        <rect x="15" y="14" width="6" height="28" fill="#c9a35a"/>
        <rect x="0" y="14" width="36" height="8" rx="4" fill="#f6e8c4"/>
        <ellipse cx="11" cy="10" rx="7" ry="3.8" fill="#c9a35a" transform="rotate(-20 11 10)"/>
        <ellipse cx="25" cy="10" rx="7" ry="3.8" fill="#c9a35a" transform="rotate(20 25 10)"/>
      </g>
    </g>

    <g transform="translate(344 458) scale(1.22)">
      <g class="scene-santa">
        <ellipse cx="35" cy="90" rx="36" ry="8" fill="#2a0a12" opacity=".38"/>
        <rect x="19" y="68" width="12" height="20" rx="5" fill="#9c2c2a"/>
        <rect x="37" y="68" width="12" height="20" rx="5" fill="#9c2c2a"/>
        <rect x="16" y="82" width="17" height="8" rx="4" fill="#2b2222"/>
        <rect x="35" y="82" width="17" height="8" rx="4" fill="#2b2222"/>
        <path d="M12 34 Q32 24 54 34 L58 68 Q34 78 8 68Z" fill="#c33a32"/>
        <path d="M13 35 Q32 26 53 35 L54 45 Q32 36 12 45Z" fill="#d9544a" opacity=".7"/>
        <rect x="7" y="62" width="52" height="10" rx="5" fill="#fdf8f4"/>
        <rect x="12" y="50" width="44" height="8" rx="2" fill="#2b2222"/>
        <rect x="29" y="49" width="10" height="10" rx="2" fill="#e3bd63"/>
        <path d="M10 38 Q2 44 5 55" stroke="#c33a32" stroke-width="9" stroke-linecap="round" fill="none"/>
        <path d="M56 38 Q66 42 68 30" stroke="#c33a32" stroke-width="9" stroke-linecap="round" fill="none"/>
        <circle cx="68" cy="28" r="5" fill="#fdf8f4"/>
        <circle cx="33" cy="24" r="13" fill="#f2c6a0"/>
        <path d="M21 24 Q33 47 45 24 Q41 38 33 38 Q25 38 21 24Z" fill="#fdf8f4"/>
        <path d="M22 25 Q33 31 44 25 Q38 29 33 29 Q28 29 22 25Z" fill="#f0e4df" opacity=".75"/>
        <circle cx="28" cy="21" r="1.4" fill="#3a2a24"/>
        <circle cx="38" cy="21" r="1.4" fill="#3a2a24"/>
        <circle cx="33" cy="25" r="2.2" fill="#e8a58a"/>
        <path d="M19 14 Q26 -4 44 0 Q52 3 50 8 Q40 6 33 12 Q27 15 26 18Z" fill="#c33a32"/>
        <rect x="16" y="12" width="34" height="7" rx="3.5" fill="#fdf8f4"/>
        <circle cx="49" cy="6" r="5.5" fill="#fdf8f4"/>
      </g>
    </g>

    <g fill="#ffffff" opacity=".8">
      <circle cx="70" cy="540" r="1.6"/>
      <circle cx="150" cy="574" r="1.2"/>
      <circle cx="250" cy="560" r="1.5"/>
      <circle cx="330" cy="588" r="1.3"/>
      <circle cx="430" cy="566" r="1.4"/>
      <circle cx="470" cy="606" r="1.1"/>
    </g>
  </svg>
</template>

<style scoped>
.christmas-scene{display:block;width:100%;height:100%}
.scene-star{transform-box:fill-box;transform-origin:center;animation:scene-star-breathe 6s ease-in-out infinite}
.scene-santa{transform-box:fill-box;transform-origin:center bottom;animation:scene-santa-sway 7.5s ease-in-out infinite}
.scene-lights circle{transform-box:fill-box;transform-origin:center;animation:scene-light-twinkle 4.2s ease-in-out infinite}
.scene-lights circle:nth-child(2n){animation-delay:1.3s}
.scene-lights circle:nth-child(3n){animation-delay:2.4s}
.scene-sparkles circle{animation:scene-sparkle 5.5s ease-in-out infinite}
.scene-sparkles circle:nth-child(2n){animation-delay:1.8s}
.scene-sparkles circle:nth-child(3n){animation-delay:3.1s}
@keyframes scene-star-breathe{
  0%,100%{opacity:.85;transform:scale(.97)}
  50%{opacity:1;transform:scale(1.04)}
}
@keyframes scene-santa-sway{
  0%,100%{transform:translateY(0) rotate(0)}
  50%{transform:translateY(-3px) rotate(-1deg)}
}
@keyframes scene-light-twinkle{
  0%,100%{opacity:.65}
  50%{opacity:1}
}
@keyframes scene-sparkle{
  0%,100%{opacity:.25}
  50%{opacity:.9}
}
@media (prefers-reduced-motion:reduce){
  .scene-star,.scene-santa,.scene-lights circle,.scene-sparkles circle{animation:none}
}
</style>
