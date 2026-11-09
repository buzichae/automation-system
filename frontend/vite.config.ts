import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import path from 'node:path'
import { defineConfig, loadEnv } from 'vite'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, import.meta.dirname, '')
  // 백엔드 context-path(BASE_PATH)와 같은 경로로 넘겨, 브라우저에서는 같은 출처로 보이게 한다 (세션·CSRF 쿠키)
  const apiPath = `${env.VITE_BASE_PATH ?? ''}/api`

  return {
    plugins: [react(), tailwindcss()],
    resolve: {
      alias: { '@': path.resolve(import.meta.dirname, './src') },
    },
    server: {
      port: 3000,
      strictPort: true,
      proxy: {
        [apiPath]: env.VITE_PROXY_TARGET ?? 'http://localhost:8080',
      },
    },
  }
})
