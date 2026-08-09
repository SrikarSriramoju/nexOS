/** @type {import('tailwindcss').Config} */
export default {
  content: [
    "./index.html",
    "./src/**/*.{js,jsx}",
  ],
  darkMode: 'class',
  theme: {
    extend: {
      colors: {
        // Dark-first palette per architecture doc 1
        nexos: {
          base: '#0f1115',
          surface: '#161923',
          elevated: '#1e2230',
          border: '#2a2f3d',
          text: {
            primary: '#e8eaf0',
            secondary: '#9098ac',
          },
          accent: '#4f7cff',
          success: '#34d399',
          warning: '#fbbf24',
          danger: '#f87171',
        },
      },
      fontFamily: {
        sans: ['Inter', 'system-ui', 'sans-serif'],
        mono: ['JetBrains Mono', 'monospace'],
      },
      borderRadius: {
        'card': '8px',
        'input': '6px',
      },
      spacing: {
        '4': '4px',
        '8': '8px',
        '12': '12px',
        '16': '16px',
        '24': '24px',
        '32': '32px',
        '48': '48px',
      },
    },
  },
  plugins: [],
}