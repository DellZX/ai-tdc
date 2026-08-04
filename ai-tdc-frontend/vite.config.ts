import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        // 本地 profile 后端端口 8280(见 application-local.yml)
        target: 'http://localhost:8280',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, '/ai-tdc'),
      },
    },
  },
  build: {
    rollupOptions: {
      output: {
        // 手动代码分割，避免单个 chunk 超过 500kB 警告
        manualChunks: (id: string): string | undefined => {
          // 仅处理 node_modules 中的第三方依赖，业务代码走默认 chunk
          if (!id.includes('node_modules')) return undefined

          // 统一路径分隔符，兼容 Windows 与 POSIX
          const normalizedId = id.replace(/\\/g, '/')

          // react 核心库单独成 chunk：react / react-dom / scheduler / react-router(-dom)
          if (
            /\/node_modules\/(react|react-dom|scheduler|react-router|react-router-dom)\//.test(
              normalizedId,
            )
          ) {
            return 'react'
          }

          // antd 生态统一成 vendor chunk：antd / @ant-design/* / @rc-component/* / rc-* 底层依赖
          if (
            /\/node_modules\/(antd|@ant-design|@rc-component)\//.test(normalizedId) ||
            /\/node_modules\/rc-[\w-]*\//.test(normalizedId)
          ) {
            return 'vendor'
          }

          // 其他 node_modules 走默认 chunk
          return undefined
        },
      },
    },
  },
})
