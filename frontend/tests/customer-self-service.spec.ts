import { expect, test } from '@playwright/test'
import { demoPassword, login } from './login'

const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+r9xkAAAAASUVORK5CYII=', 'base64')

test('演示登录链接锁定企业，客户从本人订单发起咨询', async ({ page }) => {
  await page.goto('/login?tenant=alpha')
  await expect(page.getByLabel('企业标识', { exact: true })).toHaveCount(0)
  await page.getByRole('navigation', { name: '演示企业' }).getByRole('link', { name: '北辰软件' }).click()
  await expect(page).toHaveURL(/tenant=beta/)
  await page.getByLabel('账号', { exact: true }).fill('customer')
  await page.getByLabel('密码', { exact: true }).fill(demoPassword())
  await page.getByRole('button', { name: '登录工作台' }).click()
  await page.getByRole('link', { name: '我的订单', exact: true }).click()
  await expect(page.getByRole('heading', { name: '我的订单' })).toBeVisible()
  await expect(page.getByRole('heading', { name: '折叠台灯' })).toHaveCount(0)
  const delivered = page.getByRole('article').filter({ hasText: '屏幕支架' })
  await expect(delivered.getByText('包裹已签收。')).toBeVisible()
  await delivered.getByRole('link', { name: '咨询此订单' }).click()
  await expect(page).toHaveURL(/order=20088/)
  await page.getByRole('textbox', { name: '咨询内容' }).fill('现在送到了吗？')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  await expect(page.getByRole('article').getByText('订单 20088：现在送到了吗？', { exact: true })).toBeVisible()
  const reply = page.getByRole('article').filter({ has: page.getByRole('button', { name: '仍需帮助' }) })
  await expect(reply).toContainText('包裹已签收。')
})

test('客户帮助中心能阅读已发布章节', async ({ page, request }) => {
  const signedIn = await request.post('/api/auth/login', {
    data: { tenantCode: 'alpha', username: 'admin', password: demoPassword() },
  })
  expect(signedIn.ok()).toBe(true)
  const { data: account } = await signedIn.json()
  const headers = { Authorization: `Bearer ${account.token}` }
  const title = `customer-help-${Date.now()}.md`
  const content = '客户可在订单签收后申请售后，客服核对相关凭证。'
  const published = await request.post('/api/knowledge/documents', {
    headers, multipart: { visibility: 'CUSTOMER', file: { name: title, mimeType: 'text/markdown',
      buffer: Buffer.from(`# 自助售后\n${content}`) } },
  })
  expect(published.status()).toBe(201)
  const { data: doc } = await published.json()
  try {
    await expect.poll(async () => {
      const response = await request.get(`/api/knowledge/documents/${doc.id}`, { headers })
      return (await response.json()).data.document.status
    }, { timeout: 15_000 }).toBe('COMPLETED')
    await login(page, 'customer')
    await page.getByRole('link', { name: '帮助中心', exact: true }).click()
    const keyword = page.getByRole('textbox', { name: '帮助文档关键词' })
    const search = page.getByRole('button', { name: '搜索', exact: true })
    await keyword.fill(title + '-不存在')
    await search.click()
    await expect(page.getByText('没有符合该关键词的帮助文档。')).toBeVisible()
    await keyword.fill('客服核对相关凭证')
    await search.click()
    await page.getByRole('link', { name: title, exact: true }).click()
    await expect(page.getByRole('heading', { name: '自助售后' })).toBeVisible()
    await expect(page.getByRole('article').locator('p')).toContainText(content)
    await page.getByRole('link', { name: '返回帮助中心' }).click()
    await expect(keyword).toHaveValue('客服核对相关凭证')
    await expect(page.getByRole('link', { name: title, exact: true })).toBeVisible()
    await keyword.fill(title)
    await search.click()
    await expect(page.getByRole('link', { name: title, exact: true })).toBeVisible()
    await expect(page).toHaveURL(/\?q=customer-help-/)
  } finally {
    expect((await request.delete(`/api/knowledge/documents/${doc.id}`, { headers })).status()).toBe(204)
  }
})

test('工单证据、接管消息、重开与五星评价走完自助闭环', async ({ page, context }) => {
  test.setTimeout(60_000)
  await login(page, 'customer')
  await page.getByRole('link', { name: /提交新工单/ }).click()
  const subject = `客户自助回归 ${Date.now()}`
  await page.getByLabel('工单标题').fill(subject)
  await page.getByLabel('问题描述').fill('请客服核对配送凭证。')
  await page.getByRole('combobox', { name: '选择订单' }).press('Enter')
  await page.getByRole('option', { name: /10087/ }).click()
  await page.getByLabel('上传工单附件', { exact: true }).setInputFiles({ name: 'proof.png', mimeType: 'image/png', buffer: png })
  await page.getByRole('button', { name: '保存工单' }).click()
  await expect(page.getByRole('heading', { name: subject })).toBeVisible()
  await expect(page.getByText('10087', { exact: true })).toBeVisible()
  const evidence = page.getByRole('img', { name: 'proof.png' })
  await expect(evidence).toBeVisible()
  await expect.poll(() => evidence.evaluate((img) => (img as HTMLImageElement).naturalWidth)).toBe(1)
  const url = page.url()

  const agent = await context.newPage()
  await login(agent, 'agent')
  await agent.goto(url)
  await agent.getByRole('button', { name: '分配工单', exact: true }).click()
  await agent.getByRole('button', { name: '确认分配', exact: true }).click()
  await agent.getByRole('button', { name: '开始处理' }).click()
  await agent.getByRole('button', { name: '人工接管', exact: true }).click()
  await agent.getByRole('textbox', { name: '留言内容' }).fill('客服已确认，包装证据在附件中。')
  await agent.getByLabel('上传留言附件', { exact: true }).setInputFiles({ name: 'agent-proof.png', mimeType: 'image/png', buffer: png })
  await agent.getByRole('button', { name: '发送留言' }).click()
  await page.bringToFront()
  await expect(page.getByText(/当前由人工客服 .+ 服务中/)).toBeVisible({ timeout: 10_000 })
  await expect(page.getByText('客服已确认，包装证据在附件中。')).toBeVisible()
  const downloaded = page.waitForEvent('download')
  await page.getByRole('button', { name: '下载 agent-proof.png' }).click()
  expect((await downloaded).suggestedFilename()).toBe('agent-proof.png')

  await page.getByRole('link', { name: '在智能助手中讨论' }).click()
  await expect(page.getByText(/当前由人工客服 .+ 服务中/)).toBeVisible()
  await page.getByRole('link', { name: '前往工单留言与客服沟通' }).click()
  await agent.getByRole('button', { name: '设为已解决' }).click()
  await page.bringToFront()
  await page.getByRole('button', { name: '问题仍存在，重开工单' }).click()
  await expect(page.getByText('客户反馈问题仍存在并重开')).toBeVisible()
  await agent.bringToFront()
  await agent.getByRole('button', { name: '设为已解决' }).click()
  await page.bringToFront()
  await page.getByRole('button', { name: '确认已解决', exact: true }).click()
  await page.getByRole('radio', { name: '5 星' }).check()
  await page.getByLabel('评价内容').fill('客服处理及时，问题已经解决。')
  await page.getByRole('button', { name: '提交评价' }).click()
  await expect(page.getByText(/已评价 · 5/)).toBeVisible()
  await page.reload()
  await expect(page.getByText('客服处理及时，问题已经解决。')).toBeVisible()
})

test('管理员切换运营范围并从知识盲区跳转知识库', async ({ page, context, request }) => {
  const customer = await context.newPage()
  await login(customer, 'customer')
  await customer.getByRole('link', { name: '智能助手', exact: true }).click()
  const created = customer.waitForResponse((reply) =>
    reply.url().endsWith('/api/conversations') && reply.request().method() === 'POST' && reply.ok())
  await customer.getByRole('button', { name: '新建会话' }).click()
  const { data: chat } = await (await created).json()
  const question = `告诉我如何查看自助验收单 ${Date.now()}`
  try {
    for (let round = 1; round <= 3; round++) {
      await customer.getByRole('textbox', { name: '咨询内容' }).fill(question)
      await customer.getByRole('button', { name: '发送', exact: true }).click()
      const feedback = customer.getByRole('button', { name: '仍需帮助' })
      await expect(feedback).toHaveCount(round)
      const saved = customer.waitForResponse((reply) => reply.url().endsWith('/feedback') && reply.ok())
      await feedback.last().click()
      await saved
    }

    await login(page, 'admin')
    await page.getByRole('link', { name: '运营分析', exact: true }).click()
    const response = page.waitForResponse((reply) => reply.url().includes('range=TODAY') && reply.ok())
    await page.getByRole('button', { name: '今日', exact: true }).click()
    await response
    await expect(page.getByRole('img', { name: '工单量趋势' })).toBeVisible()
    await expect(page.getByText('客户满意度（CSAT）', { exact: true })).toBeVisible()
    await expect(page.getByText('首次响应时长（FRT）', { exact: true })).toBeVisible()
    const blind = page.getByRole('region', { name: '知识盲区与未解决咨询' })
    await expect(blind.getByRole('listitem').filter({ hasText: question })).toContainText('3 次')
    await page.getByRole('link', { name: '去补充知识文档' }).click()
    await expect(page.getByRole('heading', { name: '知识库', exact: true })).toBeVisible()
  } finally {
    const token = await customer.evaluate(() => sessionStorage.getItem('helpflow.session'))
    expect((await request.delete(`/api/conversations/${chat.id}`, {
      headers: { Authorization: `Bearer ${token}` },
    })).status()).toBe(204)
  }
})
