import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Dev: npm run dev → http://localhost:5173, /api wird an Spring Boot (8080) weitergeleitet.
// Build: npm run build → schreibt nach src/main/resources/static, Spring Boot liefert das Frontend selbst aus.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: { '/api': 'http://localhost:8080' },
  },
  build: {
    outDir: '../src/main/resources/static',
    emptyOutDir: true,
  },
});
