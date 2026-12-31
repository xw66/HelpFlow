import { expect, test, type APIRequestContext } from '@playwright/test'
import { demoPassword, login } from './login'

async function activeTicket(request: APIRequestContext, subject: string) {
  async function session(username: string) {
    const response = await request.post('/api/auth/login', {
      data: { tenantCode: 'alpha', username, password: demoPassword() },
    })
    expect(response.ok()).toBe(true)
    const { data } = await response.json()
    return { Authorization: `Bearer ${data.token}` }
  }

  const customer = await session('customer')
  const agent = await session('agent')
  const created = await request.post('/api/tickets', {
    headers: { ...customer, 'Idempotency-Key': crypto.randomUUID() },
    data: { subject, description: '检查演示赔偿审批。', priority: 'P3' },
  })
  expect(created.status()).toBe(201)
  const { data: ticket } = await created.json()
  const path = `/api/tickets/${ticket.id}`
  expect((await request.post(`${path}/assign`, { headers: agent, data: {} })).ok()).toBe(true)
  expect((await request.post(`${path}/status`, { headers: agent, data: { status: 'IN_PROGRESS' } })).ok()).toBe(true)
  return { ticket, path, customer, agent }
}

test('客户以元填写赔偿，客服审核后看到模拟执行结果', async ({ page, context, request }) => {
  const { ticket, path, agent } = await activeTicket(request, '浏览器审批验收')
  const customerPage = await context.newPage()
  await login(customerPage, 'customer')
  await customerPage.goto(`/tickets/${ticket.id}`)
  await customerPage.getByRole('button', { name: '提交审批申请' }).click()
  await customerPage.getByRole('combobox', { name: '申请操作' }).press('Enter')
  await customerPage.getByRole('option', { name: '赔偿', exact: true }).click()
  await customerPage.getByRole('combobox', { name: '选择订单' }).press('Enter')
  await customerPage.getByRole('option', { name: /10086/ }).click()
  await customerPage.getByRole('spinbutton', { name: '赔偿金额（元）' }).fill('1.23')
  await customerPage.getByRole('textbox', { name: '申请原因' }).fill('验证站内审批业务')
  const response = customerPage.waitForResponse((result) =>
    result.url().endsWith(`/api/approvals/tickets/${ticket.id}`) && result.request().method() === 'POST')
  await customerPage.getByRole('button', { name: '提交人工审批' }).click()
  const proposed = await response
  expect(proposed.status()).toBe(201)
  const { data: approval } = await proposed.json()
  expect(approval.amountCents).toBe(123)
  await login(page, 'agent')
  await page.getByRole('link', { name: '审批中心' }).click()
  const row = page.getByRole('row').filter({ has: page.getByRole('cell', { name: String(approval.id), exact: true }) })
  await row.getByRole('button', { name: '查看审批' }).click()
  await expect(page.getByText('1.23 元', { exact: true })).toBeVisible()
  await page.getByRole('textbox', { name: '审批意见' }).fill('已核对模拟工单。')
  await page.getByRole('button', { name: '批准并模拟执行' }).click()
  await expect(page.getByText(/模拟动作已入账/)).toBeVisible()
  await page.getByRole('link', { name: '查看工单' }).click()
  await expect(page.getByRole('heading', { name: '浏览器审批验收' })).toBeVisible()
  await expect(page.getByText(/赔偿 · 已通过/)).toBeVisible()
  expect((await request.post(`${path}/status`, { headers: agent, data: { status: 'RESOLVED' } })).ok()).toBe(true)
  expect((await request.post(`${path}/status`, { headers: agent, data: { status: 'CLOSED' } })).ok()).toBe(true)
  expect((await request.delete(path, { headers: agent })).status()).toBe(204)
})

test('助手审批卡允许修改金额，确认前后都不会执行赔偿', async ({ page, request }) => {
  const { ticket, path, customer, agent } = await activeTicket(request, '助手审批草稿验收')
  const approvals = `/api/approvals/tickets/${ticket.id}`
  await login(page, 'customer')
  await page.goto(`/tickets/${ticket.id}`)
  await page.getByRole('link', { name: '在智能助手中讨论' }).click()
  await page.getByRole('textbox', { name: '咨询内容' }).fill('为订单 10086 申请赔偿 2.35 元')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  const card = page.getByRole('region', { name: '审批草稿' })
  await expect(card.getByText('待确认')).toBeVisible()
  const amount = card.getByRole('spinbutton', { name: '赔偿金额（元）' })
  await expect(amount).toHaveValue('2.35')
  expect((await (await request.get(approvals, { headers: customer })).json()).data).toEqual([])
  await amount.fill('2.46')
  await card.getByRole('textbox', { name: '申请原因' }).fill('已核对物流记录')
  const duplicate = page.waitForRequest((candidate) =>
    candidate.url().endsWith(approvals) && candidate.method() === 'POST').then((candidate) =>
    request.post(approvals, {
      headers: { ...customer, 'Assistant-Draft-Id': candidate.headers()['assistant-draft-id']! },
      data: candidate.postDataJSON(),
    }))
  await card.getByRole('button', { name: '确认提交' }).click()
  await expect(card.getByText('已提交')).toBeVisible()
  expect((await duplicate).status()).toBe(201)
  const { data } = await (await request.get(approvals, { headers: customer })).json()
  expect(data).toHaveLength(1)
  expect(data[0]).toMatchObject({ state: 'PENDING', amountCents: 246, executedAt: null })
  await card.getByRole('link', { name: /查看工单/ }).click()
  await expect(page.getByText('等待审批', { exact: true })).toBeVisible()
  const reject = await request.post(`/api/approvals/${data[0].id}/review`, {
    headers: agent, data: { approved: false, opinion: '结束浏览器验收审批' },
  })
  expect(reject.ok()).toBe(true)
  for (const status of ['RESOLVED', 'CLOSED']) {
    expect((await request.post(`${path}/status`, { headers: agent, data: { status } })).ok()).toBe(true)
  }
})

test('未关联会话可搜索并选择本人正在处理的工单来申请审批', async ({ page, request }) => {
  const subject = `未关联审批验收 ${Date.now()}`
  const { ticket, path, customer, agent } = await activeTicket(request, subject)
  const resolvedSubject = `已解决 ${subject}`
  const inactive = await activeTicket(request, resolvedSubject)
  expect((await request.post(`${inactive.path}/status`, { headers: agent, data: { status: 'RESOLVED' } })).ok()).toBe(true)
  await login(page, 'customer')
  await page.getByRole('link', { name: '智能助手', exact: true }).click()
  await page.getByRole('button', { name: '新建会话' }).click()
  await page.getByRole('textbox', { name: '咨询内容' }).fill('为订单 10086 申请赔偿 1.26 元')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  const card = page.getByRole('region', { name: '审批草稿' })
  await expect(card.getByRole('button', { name: '确认提交' })).toBeDisabled()
  const picker = card.getByRole('combobox', { name: '选择处理中工单' })
  await picker.press('Enter')
  await picker.fill(`无匹配工单 ${Date.now()}`)
  await expect(card.getByText('没有符合搜索条件的处理中工单。')).toBeVisible()
  await picker.fill(subject)
  const option = page.getByRole('option', { name: `#${ticket.id} · ${subject}`, exact: true })
  await expect(option).toBeVisible()
  await expect(page.getByRole('option', { name: new RegExp(resolvedSubject) })).toHaveCount(0)
  await option.click()
  await card.getByRole('button', { name: '确认提交' }).click()
  await expect(card.getByText('已提交')).toBeVisible()
  const { data } = await (await request.get(`/api/approvals/tickets/${ticket.id}`, { headers: customer })).json()
  expect(data).toHaveLength(1)
  expect(data[0]).toMatchObject({ state: 'PENDING', amountCents: 126, executedAt: null })
  expect((await request.post(`/api/approvals/${data[0].id}/review`, {
    headers: agent, data: { approved: false, opinion: '结束下拉选择验收' },
  })).ok()).toBe(true)
  for (const status of ['RESOLVED', 'CLOSED']) {
    expect((await request.post(`${path}/status`, { headers: agent, data: { status } })).ok()).toBe(true)
  }
  expect((await request.post(`${inactive.path}/status`, { headers: agent, data: { status: 'CLOSED' } })).ok()).toBe(true)
})

test('其他客服不能解除人工接管，客户在发送前看见接管提示', async ({ page, context, request }) => {
  const { ticket, path } = await activeTicket(request, `接管权限验收 ${Date.now()}`)
  const signedIn = await request.post('/api/auth/login', {
    data: { tenantCode: 'alpha', username: 'admin', password: demoPassword() },
  })
  expect(signedIn.ok()).toBe(true)
  const { data } = await signedIn.json()
  const headers = { Authorization: `Bearer ${data.token}` }
  expect((await request.put(`${path}/takeover`, { headers, data: { enabled: true } })).ok()).toBe(true)
  try {
    await login(page, 'agent')
    await page.goto(`/tickets/${ticket.id}`)
    await expect(page.getByRole('button', { name: '解除人工接管' })).toBeDisabled()
    await expect(page.getByText(/仅接管人或企业管理员可解除/)).toBeVisible()
    const customer = await context.newPage()
    await login(customer, 'customer')
    await customer.goto(`/assistant?ticketId=${ticket.id}`)
    await expect(customer.getByText('当前由人工客服服务中，助手仅提供查询，沟通请前往工单留言。')).toBeVisible()
    await expect(customer.getByRole('link', { name: '前往工单留言与客服沟通' })).toBeVisible()
  } finally {
    expect((await request.put(`${path}/takeover`, { headers, data: { enabled: false } })).ok()).toBe(true)
  }
})
