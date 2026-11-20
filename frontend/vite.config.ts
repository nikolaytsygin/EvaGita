import { defineConfig, loadEnv } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig(({ mode }) => {
  const localEnv = loadEnv(mode, process.cwd(), 'VITE_')
  const proxyTarget = process.env.VITE_API_PROXY_TARGET
    || localEnv.VITE_API_PROXY_TARGET
    || 'http://localhost:8081'

  return {
    plugins: [react()],
    server: {
      proxy: {
        '/api': {
          target: proxyTarget,
          changeOrigin: true,
          secure: false,
        },
      },
    },
  }
})
