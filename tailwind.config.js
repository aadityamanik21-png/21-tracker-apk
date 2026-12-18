/** @type {import('tailwindcss').Config} */
module.exports = {
  darkMode: 'class',
  content: [
    './index.html',
    './www/index.html'
  ],
  theme: {
    extend: {
      fontFamily: {
        sans: ['Inter', 'system-ui', 'sans-serif'],
        mono: ['JetBrains Mono', 'monospace']
      }
    }
  },
  safelist: [
    'hidden',
    'flex',
    'inline-flex',
    'bg-blue-600',
    'border-blue-600',
    'text-white',
    'bg-emerald-500',
    'bg-amber-500',
    'bg-rose-500'
  ],
  plugins: []
};
