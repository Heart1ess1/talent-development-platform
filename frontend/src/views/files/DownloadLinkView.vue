<script setup lang="ts">
import {onMounted,ref} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import axios from 'axios'
import {CircleCheck,Failed,Loading} from '@element-plus/icons-vue'

const route=useRoute(),router=useRouter()
const state=ref<'loading'|'success'|'error'>('loading')
const message=ref('正在校验并准备下载…')

function saveBlob(blob:Blob,name:string){
  const url=URL.createObjectURL(blob)
  const link=document.createElement('a')
  link.href=url
  link.download=name
  document.body.appendChild(link)
  link.click()
  link.remove()
  window.setTimeout(()=>URL.revokeObjectURL(url),1500)
}
async function redeem(){
  const token=String(route.params.token||'')
  try{
    const response=await axios.get(`/api/v1/managed-files/download/${encodeURIComponent(token)}`,{
      responseType:'blob',
      headers:{Authorization:`Bearer ${localStorage.getItem('token')||''}`}
    })
    const disposition=String(response.headers['content-disposition']||'')
    const matched=/filename\*=UTF-8''([^;]+)/i.exec(disposition)
    const fileName=matched&&matched[1]?decodeURIComponent(matched[1]):'download'
    saveBlob(response.data as Blob,fileName)
    state.value='success'
    message.value='下载已开始。该链接已失效，请勿重复使用。'
  }catch(error:any){
    if(error.response?.status===401){
      sessionStorage.setItem('authNotice','登录状态已失效，请重新登录')
      location.href=`/login?redirect=${encodeURIComponent(route.fullPath)}`
      return
    }
    state.value='error'
    message.value=await readError(error)
  }
}
async function readError(error:any){
  const data=error.response?.data
  if(data instanceof Blob){
    try{return JSON.parse(await data.text()).message||'下载链接无效或已失效'}catch{return '下载链接无效或已失效'}
  }
  return data?.message||'下载链接无效或已失效'
}
onMounted(redeem)
</script>

<template>
  <div class="download-page">
    <section class="download-card">
      <el-icon v-if="state==='loading'" class="icon loading"><Loading/></el-icon>
      <el-icon v-else-if="state==='success'" class="icon success"><CircleCheck/></el-icon>
      <el-icon v-else class="icon failed"><Failed/></el-icon>
      <h1>{{state==='loading'?'正在下载':state==='success'?'下载完成':'下载失败'}}</h1>
      <p>{{message}}</p>
      <div class="actions">
        <el-button v-if="state==='error'" type="primary" @click="redeem">重试</el-button>
        <el-button @click="router.push('/files')">返回文件中心</el-button>
        <el-button text @click="router.push('/files/my-requests')">我的下载申请</el-button>
      </div>
    </section>
  </div>
</template>

<style scoped>
.download-page{display:grid;min-height:70vh;place-items:center;padding:24px}.download-card{width:min(520px,100%);padding:38px 28px;border:1px solid #e9e9e9;border-radius:16px;background:#fff;text-align:center}.icon{font-size:52px}.icon.loading{color:var(--app-primary)}.icon.success{color:#4aab6d}.icon.failed{color:#d9534f}.download-card h1{margin:14px 0 8px;color:#313131;font-size:22px}.download-card p{margin:0 0 20px;color:#868686;line-height:1.7}.actions{display:flex;justify-content:center;gap:8px;flex-wrap:wrap}
</style>
