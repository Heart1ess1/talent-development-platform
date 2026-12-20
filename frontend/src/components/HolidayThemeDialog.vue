<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {ElMessage} from 'element-plus'
import {useThemeStore} from '@/stores/theme'
import {DEFAULT_CHRISTMAS_EXPIRES_AT,THEME_CHRISTMAS,THEME_CLASSIC,expiryForPicker,formatExpiryLabel,isExpiryInFuture,type HolidayTheme} from '@/utils/holidayTheme'

/** 仅超级管理员可见：选择经典/圣诞皮肤，并给圣诞皮肤设定失效时间（全站生效）。 */
const open=defineModel<boolean>({required:true})
const theme=useThemeStore()
const choice=ref<HolidayTheme>(THEME_CLASSIC)
const expires=ref('')
const saving=ref(false)
const error=ref('')

/** 默认带出一个未来的失效时间：上次的有效期已过期时，先退回默认时间，再退回一周后。 */
function initialExpiry(){
  const stored=expiryForPicker(theme.expiresAt)
  if(stored&&isExpiryInFuture(stored))return stored
  const fallback=expiryForPicker(DEFAULT_CHRISTMAS_EXPIRES_AT)
  if(isExpiryInFuture(fallback))return fallback
  return new Date(Date.now()+7*24*60*60*1000+8*60*60*1000).toISOString().slice(0,19)
}

watch(open,visible=>{
  if(!visible)return
  choice.value=theme.requestedTheme
  expires.value=initialExpiry()
  error.value=''
})

const isChristmas=computed(()=>choice.value===THEME_CHRISTMAS)
const currentLabel=computed(()=>theme.statusLabel)

async function save(){
  if(saving.value)return
  error.value=''
  if(isChristmas.value&&!expires.value){error.value='请选择圣诞皮肤的失效时间';return}
  if(isChristmas.value&&!isExpiryInFuture(expires.value)){error.value='失效时间必须晚于当前时间';return}
  saving.value=true
  try{
    await theme.save(choice.value,isChristmas.value?expires.value:null)
    ElMessage.success(isChristmas.value?'已启用圣诞限时皮肤，全站生效':'已切回经典皮肤，全站生效')
    open.value=false
  }catch(e:any){
    error.value=e?.response?.data?.message||'保存失败，请稍后重试'
  }finally{saving.value=false}
}
</script>

<template>
  <el-dialog v-model="open" title="节日主题" width="460px" class="holiday-theme-dialog">
    <p class="theme-current">当前：{{currentLabel}}</p>
    <el-radio-group v-model="choice" class="theme-options">
      <el-radio-button :value="THEME_CLASSIC">经典</el-radio-button>
      <el-radio-button :value="THEME_CHRISTMAS">圣诞限时</el-radio-button>
    </el-radio-group>
    <div v-if="isChristmas" class="theme-expiry">
      <span class="theme-label">失效时间（北京时间）</span>
      <el-date-picker v-model="expires" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" placeholder="选择失效时间" :clearable="false"/>
      <p class="theme-hint">到期后所有人自动回到经典皮肤；可随时重新启用并设定新的失效时间，默认 {{formatExpiryLabel(DEFAULT_CHRISTMAS_EXPIRES_AT)}}。</p>
    </div>
    <p v-else class="theme-hint">圣诞皮肤为当前默认皮肤，到期后全站自动回退经典；也可随时手动切回或重新启用。</p>
    <el-alert v-if="error" class="theme-error" :title="error" type="error" show-icon :closable="false"/>
    <template #footer>
      <el-button @click="open=false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">保存并全站生效</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.theme-current{margin:0 0 16px;color:var(--app-text-muted);font-size:14px}
.theme-options{margin-bottom:18px}
.theme-expiry{display:flex;flex-direction:column;gap:10px}
.theme-label{color:var(--app-text);font-size:14px;font-weight:600}
.theme-expiry :deep(.el-date-editor){width:100%}
.theme-hint{margin:0;color:var(--app-text-muted);font-size:13px;line-height:1.7}
.theme-error{margin-top:14px}
</style>
