export type HolidayTheme='CLASSIC'|'CHRISTMAS'

export const THEME_CLASSIC:HolidayTheme='CLASSIC'
export const THEME_CHRISTMAS:HolidayTheme='CHRISTMAS'
/** 默认失效时间：与后端配置 app.holiday-theme.default-expires-at 对齐；仅用于接口返回前的首屏与弹窗兜底。 */
export const DEFAULT_CHRISTMAS_EXPIRES_AT='2026-12-25T23:59:59+08:00'
/** setTimeout 的最大安全延时（约 24.86 天），超过需要分段等待。 */
export const MAX_TIMER_DELAY=2_147_483_647
/** 缓存主题，用于接口不可用时保持上次外观；同时作为多标签页同步键。 */
export const THEME_STORAGE_KEY='holidayTheme'
export const THEME_ATTRIBUTE='data-holiday-theme'

export interface ThemeState{
  theme:HolidayTheme
  requestedTheme:HolidayTheme
  expiresAt:string|null
  expired:boolean
}

const SHANGHAI_OFFSET_MS=8*60*60*1000

export function parseExpiry(value?:string|null):number|null{
  if(!value)return null
  const time=Date.parse(value)
  return Number.isFinite(time)?time:null
}

/** 距离失效时间还剩多少毫秒：null 表示没有可用的失效时间，≤0 表示已到点。 */
export function expiryWait(expiresAt?:string|null,now=Date.now()):number|null{
  const time=parseExpiry(expiresAt)
  return time===null?null:time-now
}

/** 本地兜底：圣诞皮肤一旦到期，即使后端状态尚未刷新，页面也立刻回到经典皮肤。 */
export function effectiveTheme(requested:string|null|undefined,expiresAt:string|null|undefined,now=Date.now()):HolidayTheme{
  if(requested!==THEME_CHRISTMAS)return THEME_CLASSIC
  const expiry=parseExpiry(expiresAt)
  return expiry!==null&&now>=expiry?THEME_CLASSIC:THEME_CHRISTMAS
}

/** 转成 el-date-picker 的值（'YYYY-MM-DDTHH:mm:ss'，Asia/Shanghai 本地时间）。 */
export function expiryForPicker(value?:string|null):string{
  const time=parseExpiry(value)
  return time===null?'':new Date(time+SHANGHAI_OFFSET_MS).toISOString().slice(0,19)
}

export function formatExpiryLabel(value?:string|null):string{
  const picker=expiryForPicker(value)
  return picker?picker.slice(0,16).replace('T',' '):''
}

export function isExpiryInFuture(pickerValue:string,now=Date.now()):boolean{
  if(!pickerValue)return false
  const time=Date.parse(`${pickerValue}+08:00`)
  return Number.isFinite(time)&&time>now
}
