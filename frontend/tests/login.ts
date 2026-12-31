import { expect, type Page } from '@playwright/test'

export function demoPassword() {
  const password = process.env.DEMO_PASSWORD
  if (!password) throw new Error('Set DEMO_PASSWORD or start the Compose demo before running this test.')
  return password
}

export async function login(page: Page, role: 'admin' | 'customer' | 'agent') {
  await page.goto('/login')
  await page.getByLabel('企业标识', { exact: true }).fill('alpha')
  await page.getByLabel('账号', { exact: true }).fill(role)
  await page.getByLabel('密码', { exact: true }).fill(demoPassword())
  await page.getByRole('button', { name: '登录工作台' }).click()
  await expect(page.getByRole('heading', { name: '工作台', exact: true })).toBeVisible()
}
