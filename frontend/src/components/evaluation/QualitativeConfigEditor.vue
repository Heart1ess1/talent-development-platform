<script setup lang="ts">
import {computed} from 'vue'
import {qualitativeDimensionDefinitions,qualitativeDimensionTotal,qualitativePushRoles} from '@/evaluation/qualitative'

/**
 * 定性评价配置的公共组件：模板编辑页与「生成方案」弹窗共用同一套观感，避免两处各写一套又走样。
 * - dimensions：四维子权重（合计 100%），数字输入框不带加减按钮
 * - roles：推送角色 + 每个角色是否「兼打画像标签」（模板侧不传，生成方案时按本场配置）
 * - adjustK：板块平衡系数 k，只有生成方案（方案侧）才配置
 */
type Dimension={dimensionCode:string;label?:string;weight:number}
type Role={roleCode:string;tagEnabled:boolean}

const props=defineProps<{dimensions:Dimension[];roles?:Role[];showRoles?:boolean;adjustK?:number|null}>()
const emit=defineEmits<{
  (event:'update:dimensions',value:Dimension[]):void
  (event:'update:roles',value:Role[]):void
  (event:'update:adjustK',value:number|null):void
}>()

const total=computed(()=>qualitativeDimensionTotal(props.dimensions))
const roleRows=computed(()=>props.roles||[])

function labelOf(code:string){return qualitativeDimensionDefinitions.find(item=>item.code===code)?.label||code}
function weightOf(code:string){return (props.dimensions||[]).find(item=>item.dimensionCode===code)?.weight}
function setWeight(code:string,value:number|null|undefined){
  const rows=props.dimensions||[]
  const weight=Number(value??0)
  const exists=rows.some(item=>item.dimensionCode===code)
  emit('update:dimensions',exists
    ?rows.map(item=>item.dimensionCode===code?{...item,weight}:item)
    :[...rows,{dimensionCode:code,label:labelOf(code),weight}])
}
function selected(code:string){return roleRows.value.some(item=>item.roleCode===code)}
function tagOf(code:string){return Boolean(roleRows.value.find(item=>item.roleCode===code)?.tagEnabled)}
function toggleRole(code:string,checked:any){
  emit('update:roles',checked
    ?[...roleRows.value.filter(item=>item.roleCode!==code),{roleCode:code,tagEnabled:tagOf(code)}]
    :roleRows.value.filter(item=>item.roleCode!==code))
}
function setTag(code:string,value:any){
  emit('update:roles',roleRows.value.map(item=>item.roleCode===code?{...item,tagEnabled:Boolean(value)}:item))
}
</script>

<template>
  <div class="qualitative-config">
    <div class="qualitative-grid">
      <div v-for="item in qualitativeDimensionDefinitions" :key="item.code" class="qualitative-cell">
        <small>{{item.label}}</small>
        <el-input-number class="qualitative-number" :model-value="weightOf(item.code)" :min="0.01" :max="100" :precision="2" :controls="false" placeholder="必填" @update:model-value="setWeight(item.code,$event)"/>
      </div>
    </div>
    <div class="template-total"><span>四维子权重合计</span><strong :class="{bad:total!==100}">{{total.toFixed(2)}}%</strong></div>
    <el-alert v-if="total!==100" :title="'四维子权重合计必须等于 100%（打分是百分制，这里的百分比只是本维内部占比），当前 '+total.toFixed(2)+'%'" type="warning" :closable="false"/>
    <template v-if="showRoles">
      <div class="qualitative-roles">
        <div class="qualitative-roles-head"><span>推送角色</span><span class="qualitative-tag-column">含画像标签</span></div>
        <div v-for="role in qualitativePushRoles" :key="role.code" class="qualitative-role-row" :class="{inactive:!selected(role.code)}">
          <el-checkbox :model-value="selected(role.code)" @change="toggleRole(role.code,$event)">{{role.label}}</el-checkbox>
          <div class="qualitative-role-tags"><el-checkbox :model-value="tagOf(role.code)" :disabled="!selected(role.code)" @change="setTag(role.code,$event)">兼打画像标签</el-checkbox></div>
        </div>
        <div class="evaluation-muted qualitative-roles-note">「含画像标签」是所选角色的附加能力：勾选他不只做四维打分，还能打正/反向画像标签；标签只进画像展示，不计分、不影响综合分与绩效分档。未勾选的角色，其标签开关置灰。</div>
      </div>
      <div class="qualitative-k">
        <el-form-item label="板块平衡系数 k"><el-input-number class="qualitative-number" :model-value="adjustK" :min="0" :max="1" :step="0.05" :precision="2" :controls="false" @update:model-value="emit('update:adjustK',$event)"/></el-form-item>
      </div>
      <div class="evaluation-muted">k=1 不修正；k 越小个人分越向所属板块均值收缩，属于保序变换，不改变排名与 ABC 分档。</div>
    </template>
  </div>
</template>

<style scoped>
.qualitative-config{display:flex;flex-direction:column;gap:var(--ev-space-3)}
.qualitative-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}
.qualitative-cell{display:flex;flex-direction:column;gap:6px;padding:10px 12px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface-muted)}
.qualitative-cell small{color:var(--ev-text-secondary);font-size:var(--ev-font-note)}
.qualitative-number{width:100%}
.template-total{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:10px 14px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface-muted)}
.template-total span{color:var(--ev-text-secondary);font-size:var(--ev-font-note)}
.template-total strong{color:var(--ev-text-strong);font-size:var(--ev-font-body);font-weight:600}
.template-total strong.bad{color:var(--ev-danger,#d9534f)}
.qualitative-roles{display:flex;flex-direction:column;gap:4px;padding:12px 14px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface-muted)}
.qualitative-roles-head,.qualitative-role-row{display:grid;grid-template-columns:minmax(0,1fr) minmax(180px,220px);align-items:center;gap:12px}
.qualitative-roles-head{padding-bottom:6px;border-bottom:1px solid var(--ev-border);color:var(--ev-text-secondary);font-size:var(--ev-font-note)}
.qualitative-role-row{padding:2px 0}
.qualitative-role-row.inactive{opacity:.7}
.qualitative-tag-column,.qualitative-role-tags{padding-left:14px;border-left:1px dashed var(--ev-border)}
.qualitative-role-tags{display:flex;align-items:center;min-height:30px}
.qualitative-role-tags :deep(.el-checkbox__label){font-size:var(--ev-font-note);color:var(--ev-text-secondary);font-weight:400}
.qualitative-roles-note{margin-top:6px}
.qualitative-k{margin-top:4px}
@media(max-width:760px){.qualitative-roles-head,.qualitative-role-row{grid-template-columns:minmax(0,1fr) minmax(150px,190px)}}
@media(max-width:760px){.qualitative-grid{grid-template-columns:1fr}}
</style>
