import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwind from '@tailwindcss/vite'

const proxy = Object.fromEntries(
  ['/api', '/login', '/logout', '/mailbox', '/mail', '/sync'].map((path) => [
    path,
    { target: 'http://localhost:8080', changeOrigin: true, autoRewrite: true },
  ]),
)
const routes = {
  ...proxy,
  '^/sidecar-health$': {
    target: process.env.CREWAI_URL || 'http://localhost:8001',
    changeOrigin: true,
    rewrite: () => '/health',
  },
}
export default defineConfig({
  plugins: [react(), tailwind()],
  server: { port: 5173, strictPort: true, proxy: routes },
  preview: { port: 5173, proxy: routes },
  // The WebGL renderer is lazy-loaded and intentionally shipped as a single runtime.
  build: {
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes('/three/build/three.core')) return 'three-core'
          if (id.includes('/three/build/three.module')) return 'three-webgl'
        },
      },
    },
  },
})
