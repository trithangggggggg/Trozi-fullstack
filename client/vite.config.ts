import { defineConfig } from 'vite'
import react, { reactCompilerPreset } from '@vitejs/plugin-react'
import babel from '@rolldown/plugin-babel'

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    react(),
    // Compile frequently updated providers, lists and interactive widgets on an opt-in basis.
    babel({ presets: [reactCompilerPreset({ compilationMode: 'annotation' })] })
  ],
  define: {
    global: 'globalThis',
  },
})
