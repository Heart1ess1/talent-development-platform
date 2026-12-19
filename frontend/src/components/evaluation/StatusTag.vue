<script setup lang="ts">
import {computed} from 'vue'

type Tone='success'|'warning'|'danger'|'info'|'neutral'

/** 评价域状态 → 文案与语义色；页面不再直接用 el-tag 的默认色。 */
const STATUS:Record<string,{label:string;tone:Tone}>={
  DRAFT:{label:'草稿',tone:'neutral'},
  PUBLISHED:{label:'已发布',tone:'success'},
  CLOSED:{label:'已结束',tone:'neutral'},
  ACTIVE:{label:'已启用',tone:'success'},
  ENDED:{label:'已结束',tone:'neutral'},
  CANCELLED:{label:'已取消',tone:'neutral'},
  RETIRED:{label:'历史方案',tone:'neutral'},
  SUPERSEDED:{label:'历史版本',tone:'neutral'},
  PENDING:{label:'待评分',tone:'warning'},
  UPCOMING:{label:'未开始',tone:'info'},
  IN_PROGRESS:{label:'评分中',tone:'info'},
  OVERDUE:{label:'已逾期',tone:'danger'},
  COMPLETED:{label:'已完成',tone:'success'},
  READY:{label:'评分已齐全',tone:'success'},
  MY_PENDING:{label:'待我评价',tone:'warning'},
  NO_SCHEME:{label:'未配置方案',tone:'danger'},
  UNASSIGNED:{label:'未分配评分人',tone:'danger'},
  CONFLICT:{label:'评分人失效',tone:'danger'},
  SUBMITTED:{label:'待评定',tone:'warning'},
  APPROVED:{label:'已通过',tone:'success'},
  REJECTED:{label:'已驳回',tone:'neutral'},
  WITHDRAWN:{label:'已撤回',tone:'neutral'},
  REVOKED:{label:'已撤销',tone:'danger'},
  VALID:{label:'待发布',tone:'info'},
  ERROR:{label:'校验错误',tone:'danger'},
  NOT_ENTERED:{label:'未录入',tone:'info'},
  IGNORED:{label:'本周期不计分',tone:'neutral'}
}

const props=defineProps<{status:string;label?:string;size?:'small'|'default'}>()
const meta=computed(()=>STATUS[props.status]||{label:props.status,tone:'neutral' as Tone})
</script>

<template>
  <span class="ev-status-tag" :class="[`tone-${meta.tone}`,size==='small'?'is-small':'']">{{label||meta.label}}</span>
</template>

<style scoped>
.ev-status-tag{display:inline-flex;align-items:center;height:22px;padding:0 var(--ev-space-2);border-radius:var(--ev-radius-pill);font-size:var(--ev-font-hint);line-height:1;white-space:nowrap}
.ev-status-tag.is-small{height:20px;padding:0 6px}
.tone-success{color:var(--ev-success);background:var(--ev-success-soft)}
.tone-warning{color:var(--ev-warning);background:var(--ev-warning-soft)}
.tone-danger{color:var(--ev-danger);background:var(--ev-danger-soft)}
.tone-info{color:var(--ev-info);background:var(--ev-info-soft)}
.tone-neutral{color:var(--ev-text-secondary);background:var(--ev-neutral-soft)}
</style>
