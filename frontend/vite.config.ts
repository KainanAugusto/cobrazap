import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Proxy /api → backend: evita CORS em dev (backend em :8080)
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
})
