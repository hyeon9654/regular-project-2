import react, { reactCompilerPreset } from '@vitejs/plugin-react'
import babel from '@rolldown/plugin-babel'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    react(),
    babel({ presets: [reactCompilerPreset()] })
  ],
  server: {
    port: 5173,
    // /api , /csrf 로 시작하는 요청은 서버1(external-server, 8080)로 넘긴다
    // 브라우저에는 같은 주소로 보여서 CORS 설정 없이 쿠키가 오간다
    proxy: {
      '/api': 'http://localhost:8080',
      '/csrf': 'http://localhost:8080',
    },
  },
})
