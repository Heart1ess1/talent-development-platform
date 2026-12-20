import {createApp} from 'vue';import {createPinia} from 'pinia';import ElementPlus from 'element-plus';import 'element-plus/dist/index.css';import './styles/theme.css';import './styles.css';import './styles/typography.css';import './styles/evaluation-tokens.css';import './styles/holiday-theme.css';import App from './App.vue';import router from './router';import {useAuthStore} from '@/stores/auth';import {useThemeStore} from '@/stores/theme';import {THEME_STORAGE_KEY} from '@/utils/holidayTheme';

/** 多标签页同步：任何标签页改写登录态或节日主题后，其它标签页整页刷新，避免姿态不一致。 */
const SYNC_KEYS=['token','user','availableRoles','activeRole',THEME_STORAGE_KEY];
let syncing=false;
window.addEventListener('storage',event=>{
  if(syncing)return;
  if(event.key!==null&&!SYNC_KEYS.includes(event.key))return;
  if(event.newValue===event.oldValue)return;
  syncing=true;
  try{location.reload()}finally{window.setTimeout(()=>{syncing=false},0)};
});

const app=createApp(App),pinia=createPinia();
app.use(pinia).use(ElementPlus);

async function bootstrap(){
  const auth=useAuthStore(pinia),theme=useThemeStore(pinia),token=localStorage.getItem('token');
  /** 先用本地缓存的主题上色，避免首屏闪回经典皮肤。 */
  theme.applyDocument();
  if(!token)auth.logout();
  const authReady=token?auth.refresh().catch(()=>{if(!localStorage.getItem('token'))auth.logout()}):Promise.resolve();
  /** 主题请求不阻塞挂载：接口慢或不可达时首屏仍按本地缓存/默认皮肤渲染，返回后再校正。 */
  void theme.load();
  await authReady;
  /** 回到前台时重新拉取主题：超管切换或皮肤到期后，已打开的页面无需手动刷新。 */
  document.addEventListener('visibilitychange',()=>{if(document.visibilityState==='visible')void theme.load()});
  app.use(router).mount('#app');
}

void bootstrap();
