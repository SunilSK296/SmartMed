/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        navy: { 50: '#eef3fa', 100: '#d9e4f3', 200: '#b3c8e6', 300: '#86a5d2', 400: '#4f7bb8', 500: '#2f5f9e', 600: '#1f4a82', 700: '#163a68', 800: '#0f2c52', 900: '#0b2342', 950: '#071730' },
        brand: { 50: '#eff6ff', 100: '#dbeafe', 500: '#2563eb', 600: '#1d4ed8', 700: '#1e40af' },
      },
      fontFamily: { sans: ['Inter', 'ui-sans-serif', 'system-ui', 'Segoe UI', 'Roboto', 'sans-serif'] },
      boxShadow: { card: '0 1px 2px rgba(15,35,66,.06), 0 1px 3px rgba(15,35,66,.08)' },
    },
  },
  plugins: [],
}
