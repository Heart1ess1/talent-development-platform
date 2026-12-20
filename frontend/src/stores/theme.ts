import {defineStore} from 'pinia'
import {api,type Envelope} from '@/api'
import {DEFAULT_CHRISTMAS_EXPIRES_AT,THEME_ATTRIBUTE,THEME_CHRISTMAS,THEME_CLASSIC,THEME_STORAGE_KEY,effectiveTheme,expiryPlan,formatExpiryLabel,type HolidayTheme} from '@/utils/holidayTheme'

interface ThemePayload{theme:string;requestedTheme:string;expiresAt:string|null;expired:boolean;defaultExpiresAt?:string|null}
interface ThemeStoreState{theme:HolidayTheme;requestedTheme:HolidayTheme;expiresAt:string|null;expired:boolean;defaultExpiresAt:string;loaded:boolean}

let expiryTimer:number|undefined
function clearExpiryTimer(){
  if(expiryTimer!==undefined){window.clearTimeout(expiryTimer);expiryTimer=undefined}
}
function asTheme(value?:string|null):HolidayTheme{
  return value===THEME_CHRISTMAS?THEME_CHRISTMAS:THEME_CLASSIC
}
function cached(){
  try{
    const raw=localStorage.getItem(THEME_STORAGE_KEY)
    if(!raw)return null
    const parsed=JSON.parse(raw) as Partial<ThemePayload>|null
    if(!parsed)return null
    return {theme:asTheme(parsed.theme),requestedTheme:asTheme(parsed.requestedTheme??parsed.theme),expiresAt:typeof parsed.expiresAt==='string'?parsed.expiresAt:null,expired:Boolean(parsed.expired),defaultExpiresAt:typeof parsed.defaultExpiresAt==='string'?parsed.defaultExpiresAt:null}
  }catch{return null}
}

/** 节日主题：全局设置由超管维护，其余角色只读跟随；圣诞皮肤到期后本地也会立即回退经典。 */
export const useThemeStore=defineStore('theme',{
  state:():ThemeStoreState=>{
    /** 没有任何缓存时按后端默认值（圣诞限时 + 默认失效时间）先上色，首屏不闪回经典。 */
    const saved=cached(),requestedTheme=saved?.requestedTheme??THEME_CHRISTMAS
    const expiresAt:string|null=saved?.expiresAt??DEFAULT_CHRISTMAS_EXPIRES_AT
    return {
      theme:effectiveTheme(requestedTheme,expiresAt),
      requestedTheme,
      expiresAt,
      /** 默认失效时间以接口返回为准；接口未返回时用本地常量兜底（需与后端配置同步）。 */
      defaultExpiresAt:saved?.defaultExpiresAt??DEFAULT_CHRISTMAS_EXPIRES_AT,
      expired:Boolean(saved?.expired),
      loaded:false
    }
  },
  getters:{
    isChristmas:state=>state.theme===THEME_CHRISTMAS,
    statusLabel():string{
      if(!this.isChristmas)return this.requestedTheme===THEME_CHRISTMAS?'经典皮肤（圣诞皮肤已到期）':'经典皮肤'
      return this.expiresAt?`圣诞限时皮肤 · ${formatExpiryLabel(this.expiresAt)} 到期`:'圣诞限时皮肤'
    }
  },
  actions:{
    /** 主题读取对未登录开放（登录页也要跟随），失败时保持当前主题（默认圣诞），不阻断登录与业务。 */
    async load(){
      try{
        const response=await api.get<any,Envelope<ThemePayload>>('/theme',{skipAuth:true,silentError:true} as any)
        this.apply(response.data)
      }catch{
        this.applyDocument()
      }
    },
    async save(theme:HolidayTheme,expiresAt?:string|null){
      const response=await api.put<any,Envelope<ThemePayload>>('/theme',{theme,expiresAt:expiresAt||null},{silentError:true} as any)
      this.apply(response.data)
      return response.data
    },
    apply(payload:ThemePayload){
      this.requestedTheme=asTheme(payload.requestedTheme??payload.theme)
      this.expiresAt=payload.expiresAt||null
      if(payload.defaultExpiresAt)this.defaultExpiresAt=payload.defaultExpiresAt
      this.theme=effectiveTheme(payload.theme??this.requestedTheme,this.expiresAt)
      this.expired=Boolean(payload.expired)
      this.loaded=true
      this.applyDocument()
    },
    applyDocument(){
      document.documentElement.setAttribute(THEME_ATTRIBUTE,this.isChristmas?'christmas':'classic')
      this.scheduleExpiry()
      try{localStorage.setItem(THEME_STORAGE_KEY,JSON.stringify({theme:this.theme,requestedTheme:this.requestedTheme,expiresAt:this.expiresAt,expired:this.expired,defaultExpiresAt:this.defaultExpiresAt}))}catch{}
    },
    /** 到点自动回退，无需用户刷新或后端推送；超过 setTimeout 上限时分段等待并重排。 */
    scheduleExpiry(){
      clearExpiryTimer()
      if(!this.isChristmas)return
      const plan=expiryPlan(this.expiresAt)
      if(!plan)return
      if(plan.due){this.expireNow();return}
      expiryTimer=window.setTimeout(()=>this.expireNow(),plan.delay)
    },
    expireNow(){
      clearExpiryTimer()
      if(this.theme!==THEME_CHRISTMAS)return
      const plan=expiryPlan(this.expiresAt)
      /** 被 setTimeout 上限提前唤醒时，重新核对真实剩余时间并继续等待，避免提前切回经典。 */
      if(plan&&!plan.due){this.scheduleExpiry();return}
      this.theme=THEME_CLASSIC
      this.expired=this.requestedTheme===THEME_CHRISTMAS
      this.applyDocument()
    }
  }
})
