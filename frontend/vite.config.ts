import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
export default defineConfig({ plugins: [react(), tailwindcss()], server: { proxy: { '/api': { target: process.env.PORTAL_DEV_BACKEND || 'http://localhost:8080', changeOrigin: false }, '/auth': { target: process.env.PORTAL_DEV_BACKEND || 'http://localhost:8080', changeOrigin: false } } } })
