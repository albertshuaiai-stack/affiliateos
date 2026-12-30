import path from 'node:path';
import { fileURLToPath } from 'node:url';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

const projectRoot = path.dirname(fileURLToPath(import.meta.url));

// F0 基础设施：构建 / 开发代理 / 单测配置。
// 说明：dev 使用同源 /api 代理（不引入 CORS）；生产由 Nginx 同源反代（设计 §9.2）。
export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: {
      '@': path.resolve(projectRoot, 'src'),
    },
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: false,
      },
    },
  },
  preview: {
    port: 4173,
    strictPort: true,
  },
  test: {
    environment: 'jsdom',
    environmentOptions: {
      // 固定 jsdom 源（MSW handlers 与 apiUrl() 的同源绝对 URL 都基于它）
      jsdom: { url: 'http://localhost:3000/' },
    },
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
    // 并发/负载下长链路用例（多个 findBy/waitFor + 3s asyncUtilTimeout）可能超过默认 5s；放宽到 15s
    testTimeout: 15000,
    include: ['src/**/*.test.{ts,tsx}'],
  },
});
