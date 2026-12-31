import { expect, test, type Page } from '@playwright/test'
import { demoPassword, login } from './login'

async function authHeaders(page: Page) {
  const token = await page.evaluate(() => sessionStorage.getItem('helpflow.session'))
  expect(token).toBeTruthy()
  return { Authorization: `Bearer ${token}` }
}

test('HTTP 401 清理会话并停止轮询，重新登录后回到原工单筛选', async ({ page, request }) => {
  await page.clock.install()
  await login(page, 'customer')
  await page.getByRole('link', { name: '工单管理' }).click()
  await expect(page.getByRole('heading', { name: '工单管理' })).toBeVisible()
  const headers = await authHeaders(page)
  const revoked = await request.post('/api/auth/logout', { headers })
  expect(revoked.status()).toBe(204)
  await page.getByRole('textbox', { name: '搜索工单' }).fill('物流')
  await page.getByRole('button', { name: '应用筛选' }).click()
  await expect(page.getByRole('heading', { name: '登录 HelpFlow' })).toBeVisible()
  const redirect = new URL(new URL(page.url()).searchParams.get('redirect')!, page.url())
  expect(redirect.pathname).toBe('/tickets')
  expect(redirect.searchParams.get('q')).toBe('物流')
  expect(await page.evaluate(() => sessionStorage.getItem('helpflow.session'))).toBeNull()
  let backgroundRequests = 0
  page.on('request', (outgoing) => {
    if (outgoing.url().includes('/api/notifications/') || outgoing.url().endsWith('/collaboration')) backgroundRequests++
  })
  await page.clock.fastForward(35_000)
  expect(backgroundRequests).toBe(0)

  await page.getByLabel('企业标识', { exact: true }).fill('alpha')
  await page.getByLabel('账号', { exact: true }).fill('customer')
  await page.getByLabel('密码', { exact: true }).fill('wrong-password')
  const loginPage = page.url()
  await page.getByRole('button', { name: '登录工作台' }).click()
  await expect(page.getByRole('alert')).toContainText(/密码|账号/)
  await expect(page).toHaveURL(loginPage)
  await page.getByLabel('密码', { exact: true }).fill(demoPassword())
  await page.getByRole('button', { name: '登录工作台' }).click()
  await expect(page.getByRole('textbox', { name: '搜索工单' })).toHaveValue('物流')
})

test('SSE 401 走相同的会话清理路径', async ({ page, request }) => {
  await page.clock.install()
  await login(page, 'customer')
  const headers = await authHeaders(page)
  const created = await request.post('/api/tickets', {
    headers: { ...headers, 'Idempotency-Key': crypto.randomUUID() },
    data: { subject: '关联会话失效验收', description: '核对鉴权退出后的轮询', priority: 'P3' },
  })
  expect(created.status()).toBe(201)
  const { data: ticket } = await created.json()
  const collaborationPath = `/api/tickets/${ticket.id}/collaboration`
  const collaboration = page.waitForResponse((response) => response.url().endsWith(collaborationPath))
  const assistantPath = `/assistant?ticketId=${ticket.id}`
  await page.goto(assistantPath)
  expect((await collaboration).ok()).toBe(true)
  await expect(page.getByRole('textbox', { name: '咨询内容' })).toBeEnabled()
  expect((await request.post('/api/auth/logout', { headers })).status()).toBe(204)
  const stream = page.waitForResponse((response) => response.url().endsWith('/stream'))
  await page.getByRole('textbox', { name: '咨询内容' }).fill('查看物流')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  expect((await stream).status()).toBe(401)
  await expect(page.getByRole('heading', { name: '登录 HelpFlow' })).toBeVisible()
  expect(new URL(page.url()).searchParams.get('redirect')).toBe(assistantPath)
  expect(await page.evaluate(() => sessionStorage.getItem('helpflow.session'))).toBeNull()
  let polls = 0
  page.on('request', (outgoing) => {
    if (outgoing.url().endsWith(collaborationPath)) polls++
  })
  await page.clock.fastForward(10_000)
  expect(polls).toBe(0)
})

test('工单筛选和分页可从 URL 复原，从详情返回仍保留，取消超时同步清除', async ({ page, request }) => {
  await login(page, 'customer')
  const created = await request.post('/api/tickets', {
    headers: { ...await authHeaders(page), 'Idempotency-Key': crypto.randomUUID() },
    data: { subject: `物流筛选验收 ${Date.now()}`, description: '核对筛选和分页', priority: 'P3' },
  })
  expect(created.status()).toBe(201)
  const { data: ticket } = await created.json()
  // Supply a second page without creating 20 more tickets. The detail still uses the real API.
  await page.route(/\/api\/tickets\?/, async (route) => {
    const params = new URL(route.request().url()).searchParams
    if (params.get('page') !== '2') return route.continue()
    expect(Object.fromEntries(params)).toMatchObject({
      q: '物流', status: 'NEW', priority: 'P3', archived: 'false', overdue: 'true',
    })
    await route.fulfill({ json: { data: { items: [ticket], page: 2, size: 20, total: 21 } } })
  })
  await page.goto('/tickets?q=%E7%89%A9%E6%B5%81&status=NEW&priority=P3&overdue=true&page=2')
  await expect(page.getByRole('textbox', { name: '搜索工单' })).toHaveValue('物流')
  await expect(page.getByText('待分配', { exact: true }).first()).toBeVisible()
  await expect(page.getByRole('checkbox', { name: '仅看超时' })).toBeChecked()
  await page.getByRole('link', { name: new RegExp(ticket.subject) }).click()
  await expect(page.getByRole('heading', { name: ticket.subject })).toBeVisible()
  await page.getByRole('link', { name: /返回工单列表/ }).click()
  await expect(page).toHaveURL(/page=2/)
  await expect(page.getByRole('textbox', { name: '搜索工单' })).toHaveValue('物流')
  await page.getByText('仅看超时', { exact: true }).click()
  await expect(page).not.toHaveURL(/overdue=|page=2/)
  expect(new URL(page.url()).searchParams.get('status')).toBe('NEW')
})

test('建单重试复用原键，编辑和确定的 409 冲突可以在原弹窗恢复', async ({ page }) => {
  await login(page, 'customer')
  await page.getByRole('link', { name: /提交新工单/ }).click()
  const subject = `幂等恢复验收 ${Date.now()}`
  const keys: string[] = []
  await page.route('**/api/tickets', async (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    const key = route.request().headers()['idempotency-key']
    expect(key).toBeTruthy()
    keys.push(key)
    if (keys.length <= 2) await route.fulfill({ status: 503, json: { detail: '临时连接失败' } })
    else if (keys.length === 3) {
      await route.fulfill({ status: 409, json: { detail: '此提交标识已用于另一笔工单' } })
    } else await route.continue()
  })
  await page.getByLabel('工单标题').fill(subject)
  const description = page.getByLabel('问题描述')
  await description.fill('原始描述')
  const save = page.getByRole('button', { name: '保存工单' })
  for (let attempt = 1; attempt <= 2; attempt++) {
    await save.click()
    await expect(page.getByText('临时连接失败')).toBeVisible()
    expect(keys).toHaveLength(attempt)
  }
  await description.fill('已更新的描述')
  await save.click()
  await expect(page.getByText(/表单已保留，可再次保存/)).toBeVisible()
  await expect(description).toHaveValue('已更新的描述')
  await save.click()
  await expect(page.getByRole('heading', { name: subject })).toBeVisible()
  expect(keys).toHaveLength(4)
  expect(keys[1]).toBe(keys[0])
  expect(keys[2]).not.toBe(keys[1])
  expect(keys[3]).not.toBe(keys[2])
})

test('员工工单草稿无需点开客户选择器即可回显预填客户姓名', async ({ page, request }) => {
  await login(page, 'agent')
  const customers = await request.get('/api/tickets/customers?q=customer', { headers: await authHeaders(page) })
  expect(customers.ok()).toBe(true)
  const { data } = await customers.json()
  const customer = data.find((row: { username: string }) => row.username === 'customer')
  expect(customer).toBeTruthy()
  await page.getByRole('link', { name: '智能助手', exact: true }).click()
  await page.getByRole('button', { name: '新建会话' }).click()
  await expect(page.getByRole('heading', { name: '新会话', exact: true })).toBeVisible()
  await page.route('**/api/conversations/*/stream', async (route) => {
    const message = {
      id: 812300, role: 'ASSISTANT', content: '请确认工单信息。', runId: crypto.randomUUID(), modelMode: 'MOCK',
      status: 'COMPLETED', createdTicketId: null, sources: [], elapsedMs: 7, resolved: null,
      createdAt: new Date().toISOString(), pendingAction: {
        type: 'CREATE_TICKET', state: 'PENDING', ticketId: null, approvalId: null, payload: {
          subject: '客户回显验收', description: '确认姓名。', priority: 'P3', customerUserId: customer.userId,
          ticketId: null, action: null, orderNumber: '', amountCents: null, reason: null,
        },
      },
    }
    await route.fulfill({ contentType: 'text/event-stream',
      body: `event: done\ndata: ${JSON.stringify({ message, tools: [] })}\n\n` })
  })
  const options = page.waitForRequest((outgoing) => new URL(outgoing.url()).pathname === '/api/tickets/customers')
  await page.getByRole('textbox', { name: '咨询内容' }).fill('提交给这位客户')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  expect(new URL((await options).url()).searchParams.get('includeUserId')).toBe(String(customer.userId))
  await expect(page.getByRole('region', { name: '工单草稿' })).toContainText(`${customer.displayName}（customer）`)
})

test('新建用户提示空白密码及字节上限，修改角色勾选会清除旧成功提示', async ({ page }) => {
  await login(page, 'admin')
  await page.getByRole('link', { name: '用户与角色' }).click()
  await page.getByRole('button', { name: '新建用户' }).click()
  const dialog = page.getByRole('dialog', { name: '新建用户' })
  await dialog.getByLabel('账号', { exact: true }).fill('validation-user')
  await dialog.getByLabel('姓名', { exact: true }).fill('验证账号')
  const password = dialog.getByLabel('初始密码', { exact: true })
  await password.fill(' '.repeat(12))
  await expect(dialog.getByText('请输入非空白密码。')).toBeVisible()
  const save = dialog.getByRole('button', { name: '保存用户' })
  await expect(save).toBeDisabled()
  await password.fill('密'.repeat(25))
  await expect(dialog.getByText('密码至少 12 个字符，最多 72 字节。')).toBeVisible()
  await expect(save).toBeDisabled()
  await password.fill('valid-fixture-password')
  await expect(save).toBeEnabled()
  await dialog.getByRole('button', { name: '取消' }).click()

  await page.getByRole('button', { name: '保存权限' }).click()
  await expect(page.getByText('角色权限已保存')).toBeVisible()
  await page.getByText('使用智能助手', { exact: true }).click()
  await expect(page.getByText('角色权限已保存')).toHaveCount(0)
})
