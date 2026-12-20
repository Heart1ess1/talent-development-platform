<script setup lang="ts">
import {computed} from 'vue'

/** 极淡飘雪层：纯 CSS 动画，数量少、只用 transform，prefers-reduced-motion 时整层隐藏。 */
const props=withDefaults(defineProps<{count?:number}>(),{count:18})

function seeded(index:number){
  const value=Math.sin(index*127.1+311.7)*43758.5453
  return value-Math.floor(value)
}

const flakes=computed(()=>Array.from({length:props.count},(_,index)=>{
  const spread=seeded(index+1),size=seeded(index+7),tempo=seeded(index+13)
  return {
    left:`${(spread*100).toFixed(2)}%`,
    width:`${(1.6+size*2.6).toFixed(2)}px`,
    delay:`-${(tempo*14).toFixed(2)}s`,
    duration:`${(11+spread*9).toFixed(2)}s`,
    drift:`${((size*2-1)*34).toFixed(1)}px`,
    opacity:(0.22+tempo*0.42).toFixed(2)
  }
}))
</script>

<template>
  <div class="holiday-snow" aria-hidden="true">
    <span v-for="(flake,index) in flakes" :key="index"
      :style="{left:flake.left,width:flake.width,height:flake.width,animationDelay:flake.delay,animationDuration:flake.duration,opacity:flake.opacity,'--flake-drift':flake.drift}"/>
  </div>
</template>

<style scoped>
.holiday-snow{position:absolute;inset:0;z-index:1;overflow:hidden;pointer-events:none}
.holiday-snow span{
  position:absolute;
  top:-16px;
  border-radius:50%;
  background:#fff;
  box-shadow:0 0 4px rgba(255,255,255,.5);
  animation-name:holiday-snow-fall;
  animation-timing-function:linear;
  animation-iteration-count:infinite;
  will-change:transform;
}
@keyframes holiday-snow-fall{
  from{transform:translate3d(0,-12px,0)}
  to{transform:translate3d(var(--flake-drift,12px),115vh,0)}
}
@media (prefers-reduced-motion:reduce){
  .holiday-snow{display:none}
}
</style>
