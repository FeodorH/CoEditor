
import { createApp } from 'vue'
import { createPinia } from 'pinia'

import PrimeVue from 'primevue/config'
import Aura from '@primeuix/themes/aura'

import 'primeicons/primeicons.css'

import 'primeflex/primeflex.css'

import App from './App.vue'

const app = createApp(App)

app.use(createPinia())

app.use(PrimeVue, {
  theme: {
    options: {
      darkModeSelector: ".dark-mode",
      cssLayer: false,
    },
  },
  Ripple: true,
  license: import.meta.env.VITE_PRIMEVUE_LICENSE,
});

app.mount('#app')
