import js from '@eslint/js';
import globals from 'globals';

export default [
  {
    files: ['src/main/resources/static/js/**/*.js'],
    ...js.configs.recommended,
    languageOptions: {
      ecmaVersion: 2022,
      // The builder is split into native ES modules loaded directly by the browser
      // (zero build step); portal.js and admin.js remain classic scripts.
      sourceType: 'module',
      globals: {
        ...globals.browser
      }
    },
    rules: {
      ...js.configs.recommended.rules,
      eqeqeq: ['error', 'smart'],
      'no-implicit-globals': 'error'
    }
  }
];
