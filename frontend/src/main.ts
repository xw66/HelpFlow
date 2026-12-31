import { createApp } from 'vue'
import { createPinia } from 'pinia'
import 'element-plus/dist/index.css'
import App from './App.vue'
import { createHelpFlowRouter } from './router'
import './style.css'

const pinia = createPinia()
createApp(App).use(pinia).use(createHelpFlowRouter(pinia)).mount('#app')
