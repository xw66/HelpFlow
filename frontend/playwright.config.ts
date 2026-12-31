import { existsSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { defineConfig } from '@playwright/test'

const envPath = fileURLToPath(new URL('../.env', import.meta.url))
if (existsSync(envPath)) process.loadEnvFile(envPath)

export default defineConfig({
  testDir: './tests',
  workers: 1,
  use: {
    baseURL: process.env.HELPFLOW_TEST_URL ?? `http://127.0.0.1:${process.env.HELPFLOW_PORT ?? 8088}`,
    channel: 'chrome',
  },
})
