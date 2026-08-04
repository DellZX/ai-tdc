import { defineConfig, mergeConfig } from 'vite'
import baseConfig from './vite.config'

export default mergeConfig(baseConfig, {
  server: {
    port: 5174,
    strictPort: true,
    proxy: {
      '/api': {
        // 本地 profile 后端端口 8280(见 application-local.yml)
        target: 'http://localhost:8280',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, '/ai-tdc'),
      },
    },
  },
})
