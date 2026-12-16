<script setup lang="ts">
import {ref,watch} from 'vue';import {Refresh} from '@element-plus/icons-vue';import EmployeePortraitContent from './EmployeePortraitContent.vue';
const props=defineProps<{modelValue:boolean;employee:any}>();const emit=defineEmits<{(e:'update:modelValue',value:boolean):void;(e:'closed'):void}>();const content=ref<InstanceType<typeof EmployeePortraitContent>|null>(null);const openSeq=ref(0)
// 每次打开都推进序号：即使将来去掉 destroy-on-close、组件实例被复用，也会重新加载并回到概览。
watch(()=>props.modelValue,open=>{if(open)openSeq.value++},{immediate:true})
function close(){emit('update:modelValue',false)}
function refresh(){content.value?.refresh()}
</script>
<template><el-dialog :model-value="modelValue" width="88vw" top="20px" class="employee-portrait-dialog" :close-on-click-modal="false" destroy-on-close @close="close" @closed="emit('closed')">
  <template #header><div class="dialog-title"><span>人员培养画像</span><el-button :icon="Refresh" circle text title="刷新当前员工画像" @click="refresh"/></div></template>
  <EmployeePortraitContent ref="content" :employee-id="employee?.id" :auto-refresh-key="openSeq"/>
</el-dialog></template>
<style>.employee-portrait-dialog.el-dialog{width:min(88vw,1500px)!important;height:min(1000px,calc(100vh - 40px));margin:20px auto 0;display:flex;flex-direction:column;overflow:hidden;border-radius:12px}.employee-portrait-dialog .el-dialog__header{flex:0 0 auto;margin:0;padding:12px 18px;border-bottom:1px solid #e8e8e8}.employee-portrait-dialog .el-dialog__body{flex:1;min-height:0;padding:0;overflow:hidden}.employee-portrait-dialog .dialog-title{display:flex;align-items:center;gap:8px;font-size:16px;font-weight:700}@media(max-width:760px){.employee-portrait-dialog.el-dialog{width:calc(100vw - 16px)!important;height:calc(100vh - 16px);margin:8px auto 0}}</style>
