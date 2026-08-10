import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    // For `npm run dev` against a locally running Spring Boot app.
    proxy: { '/api': 'http://localhost:8080' }
  }
})
