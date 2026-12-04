import { createRouter, createWebHistory } from 'vue-router'

import DocumentsPage from '../components/documents/DocumentsPage.vue'
import EditorPage from '../components/editor/EditorPage.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/',
      redirect: '/documents'
    },
    {
      path: '/documents',
      component: DocumentsPage
    },
    {
      path: '/documents/:id',
      component: EditorPage
    }
  ]
})

export default router