import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// The dev server and the preview behave alike, so both can stand in for the live site.
const localSite = {
  port: 5173,
  strictPort: true,
  proxy: { '^/api/': 'http://localhost:8080' },
}

export default defineConfig({
  plugins: [react()],
  server: localSite,
  preview: localSite,
  build: {
    rolldownOptions: {
      output: {
        // The framework changes rarely, so browsers keep this file when only our own code changed.
        codeSplitting: {
          groups: [{ name: 'framework', test: /node_modules\/(react|react-dom|react-router|scheduler|@tanstack)\// }],
        },
      },
    },
  },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.{ts,tsx}'],
    setupFiles: ['src/test/setup.ts'],
    restoreMocks: true,
    unstubGlobals: true,
  },
})
