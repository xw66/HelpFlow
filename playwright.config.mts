import frontend from './frontend/playwright.config.ts'

export default { ...frontend, testDir: './frontend/tests' }
