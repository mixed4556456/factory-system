import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 后端地址通过环境变量注入，端口变化必须同步后端 CORS 配置与文档
export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: false
      }
    }
  }
})
