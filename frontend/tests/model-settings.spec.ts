import { expect, test } from '@playwright/test'
import { login } from './login'

test('企业管理员可切换供应商、加载模型并恢复默认设置', async ({ page, request }) => {
  await login(page, 'admin')
  await page.getByRole('link', { name: '模型设置' }).click()
  const current = page.getByRole('region', { name: '当前对话模型' })
  await expect(current).toContainText('部署默认配置')
  const token = await page.evaluate(() => sessionStorage.getItem('helpflow.session'))
  const headers = { Authorization: `Bearer ${token}` }
  try {
    const provider = page.getByRole('combobox', { name: '模型提供商' })
    const endpoint = page.getByLabel('API 地址', { exact: true })
    const key = page.getByLabel('API 密钥', { exact: true })
    await provider.press('Enter')
    await page.getByRole('option', { name: '阿里云百炼', exact: true }).click()
    await expect(endpoint).toHaveValue('https://dashscope.aliyuncs.com/compatible-mode/v1')
    await provider.press('Enter')
    await page.getByRole('option', { name: '自定义 OpenAI 兼容 API', exact: true }).click()
    await endpoint.fill('https://models.example.com/v1')
    await key.fill('fixture-model-settings-e2e')
    const model = page.getByLabel('对话模型', { exact: true })
    await model.fill('manual-model')
    await expect(page.getByRole('button', { name: '保存设置' })).toBeEnabled()
    await page.getByRole('button', { name: '保存设置' }).click()
    await expect(current).toContainText('manual-model')
    await expect(key).toHaveValue('')
    await provider.press('Enter')
    await page.getByRole('option', { name: '阿里云百炼', exact: true }).click()
    await provider.press('Enter')
    await page.getByRole('option', { name: '自定义 OpenAI 兼容 API', exact: true }).click()
    await expect(endpoint).toHaveValue('https://models.example.com/v1')
    await expect(model).toHaveValue('manual-model')
    await page.route('**/api/admin/model-settings/models', async (route) => {
      expect(route.request().postDataJSON()).toMatchObject({
        provider: 'CUSTOM', baseUrl: 'https://models.example.com/v1', chatModel: 'manual-model',
      })
      await route.fulfill({ json: { data: ['example-chat', 'example-alt'] } })
    })
    await page.getByRole('button', { name: '获取模型列表' }).click()
    await expect(page.getByText('已获取 2 个模型。')).toBeVisible()
    await model.fill('example-')
    await page.getByRole('option', { name: 'example-chat', exact: true }).click()
    await page.getByRole('button', { name: '保存设置' }).click()
    await expect(current).toContainText('example-chat')
    await expect(key).toHaveValue('')
    await page.reload()
    await expect(current).toContainText('example-chat')
    await page.getByRole('button', { name: '使用部署默认' }).click()
    await page.getByRole('button', { name: '恢复默认', exact: true }).click()
    await expect(current).toContainText('部署默认配置')
  } finally {
    expect((await request.delete('/api/admin/model-settings', { headers })).ok()).toBe(true)
  }
})
