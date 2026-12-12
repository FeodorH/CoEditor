
import { createApp } from 'vue'
import { createPinia } from 'pinia'
import router from './router/index.js'

import PrimeVue from 'primevue/config'
import Aura from '@primeuix/themes/aura'

import 'primeicons/primeicons.css'

import 'primeflex/primeflex.css'

import App from './App.vue'

const app = createApp(App)

app.use(createPinia())

app.use(router)

app.use(PrimeVue, {
  theme: {
    preset: Aura
  },
  Ripple: true,
  license: import.meta.env.VITE_PRIMEVUE_LICENSE,
});

app.mount('#app')
