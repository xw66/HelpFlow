import { expect, test } from '@playwright/test'
import { login } from './login'

test('失败文档重试和上传后切回全部视图并自动刷新索引结果', async ({ page, request }) => {
  test.setTimeout(60_000)
  await login(page, 'admin')
  const token = await page.evaluate(() => sessionStorage.getItem('helpflow.session'))
  const headers = { Authorization: `Bearer ${token}` }
  const title = `failed-index-${Date.now()}.pdf`
  const path = '/api/knowledge/documents'
  const fixture = await request.post(path, { headers,
    multipart: { file: { name: title, mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.4\ninvalid') } },
  })
  expect(fixture.status()).toBe(201)
  const { data: broken } = await fixture.json()
  const ids = [broken.id]
  try {
    await expect.poll(async () => (await (await request.get(`${path}/${broken.id}`, { headers })).json()).data.document.status,
      { timeout: 15_000 }).toBe('FAILED')
    await page.goto('/knowledge?status=FAILED')
    const row = page.getByRole('row').filter({ hasText: title })
    await row.getByRole('button', { name: '重试' }).click()
    await expect(page).not.toHaveURL(/status=FAILED/)
    await expect(row.getByText('失败', { exact: true })).toBeVisible({ timeout: 15_000 })

    await page.goto('/knowledge?status=FAILED')
    await page.getByRole('button', { name: '上传文档', exact: true }).click()
    const file = `recovered-index-${Date.now()}.md`
    await page.getByLabel('文档', { exact: true }).setInputFiles({
      name: file, mimeType: 'text/markdown', buffer: Buffer.from('# 索引验收\n请等待知识索引完成。'),
    })
    const posted = page.waitForResponse((response) =>
      response.url().endsWith(path) && response.request().method() === 'POST')
    await page.getByRole('button', { name: '提交并索引' }).click()
    const upload = await posted
    expect(upload.status()).toBe(201)
    ids.push((await upload.json()).data.id)
    await expect(page).not.toHaveURL(/status=FAILED/)
    await expect(page.getByRole('row').filter({ hasText: file }).getByText('已完成', { exact: true }))
      .toBeVisible({ timeout: 15_000 })
  } finally {
    for (const id of ids) expect((await request.delete(`${path}/${id}`, { headers })).status()).toBe(204)
  }
})

test('管理员上传知识并见到可核验的中文引用', async ({ page, request }) => {
  await login(page, 'admin')
  await page.getByRole('link', { name: '知识库', exact: true }).click()
  await expect(page.getByText('MOCK 演示', { exact: true })).toBeVisible()
  const name = `kb-browser-${Date.now()}.md`
  const query = `shipment${Date.now()}`
  const content = `# 物流跟踪\n${query} ${query} 客服可在工单核对发货时间。`
  await page.getByRole('button', { name: '上传文档' }).click()
  await page.getByLabel('文档', { exact: true }).setInputFiles({
    name, mimeType: 'text/markdown', buffer: Buffer.from(content, 'utf-8'),
  })
  const upload = page.waitForResponse((response) =>
    response.url().endsWith('/api/knowledge/documents') && response.request().method() === 'POST')
  await page.getByRole('button', { name: '提交并索引' }).click()
  const response = await upload
  expect(response.status()).toBe(201)
  const { data } = await response.json()
  try {
    const row = page.getByRole('row').filter({ hasText: name })
    await expect(row.getByText('已完成', { exact: true })).toBeVisible({ timeout: 15_000 })
    await page.getByRole('textbox', { name: '检索问题' }).fill(query)
    await page.getByRole('button', { name: '混合检索' }).click()
    await expect(page.getByText('重排序未启用', { exact: true })).toBeVisible()
    await expect(page.locator('summary').filter({ hasText: name })).toContainText('物流跟踪')
    await page.getByRole('button', { name: '生成回答' }).click()
    await expect(page.getByText(/演示摘录：/)).toContainText('客服可在工单核对发货时间')
  } finally {
    const token = await page.evaluate(() => sessionStorage.getItem('helpflow.session'))
    const deleted = await request.delete(`/api/knowledge/documents/${data.id}`, {
      headers: { Authorization: `Bearer ${token}` },
    })
    expect(deleted.status()).toBe(204)
  }
})
