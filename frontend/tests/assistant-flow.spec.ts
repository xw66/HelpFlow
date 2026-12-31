import { expect, test } from '@playwright/test'
import { login } from './login'

test('助手续问保留订单上下文并显示已执行的工具', async ({ page }) => {
  await login(page, 'customer')
  await page.getByRole('link', { name: '智能助手', exact: true }).click()
  await page.getByRole('button', { name: '新建会话' }).click()
  const input = page.getByRole('textbox', { name: '咨询内容' })
  await input.fill('问'.repeat(1000))
  await page.getByRole('combobox', { name: '选择订单' }).press('Enter')
  await page.getByRole('option', { name: /10086/ }).click()
  await expect(page.getByText(/超出 \d+ 字，请缩短内容或取消关联订单/)).toBeVisible()
  await expect(page.getByRole('button', { name: '发送', exact: true })).toBeDisabled()
  await input.fill('请查询发货进度')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  await expect(page.getByText(/仓库调拨中/).first()).toBeVisible()
  await input.fill('那我应该怎么办？')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  const completed = page.getByText('处理过程', { exact: true })
  await expect(completed).toHaveCount(2)
  await expect(page.getByRole('article').filter({ hasText: '便携蓝牙音箱' })).toHaveCount(2)
  const latest = page.getByRole('article').filter({ has: completed }).last()
  await latest.getByText('处理过程', { exact: true }).click()
  await expect(latest.getByRole('list', { name: '工具执行过程' }).getByText('查询订单', { exact: true })).toBeVisible()
  await expect(page.getByText('脱敏参数与结果')).toHaveCount(0)
})

test('快捷提问支持取消及确认工单草稿，刷新后可从工单复用会话', async ({ page }) => {
  await login(page, 'customer')
  await expect(page.getByRole('heading', { name: '最近未关闭工单' })).toBeVisible()
  await page.getByRole('link', { name: /向智能助手提问/ }).click()
  const createChat = page.getByRole('button', { name: '新建会话' })
  await createChat.click()
  const thread = page.getByRole('region', { name: '当前会话' })
  await expect(thread.getByRole('heading', { name: '新会话', exact: true })).toBeVisible()
  await thread.getByRole('button', { name: '转人工处理' }).click()
  const cards = page.getByRole('region', { name: '工单草稿' })
  const first = cards.first()
  await expect(first.getByText('待确认')).toBeVisible()
  await expect(first.getByRole('link', { name: /查看工单/ })).toHaveCount(0)
  await first.getByRole('button', { name: '取消', exact: true }).click()
  await expect(first.getByText('已取消')).toBeVisible()
  await page.getByRole('textbox', { name: '咨询内容' }).fill('订单 10086 请继续转人工处理')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  const second = cards.nth(1)
  const subject = `助手确认工单 · ${Date.now()}`
  await second.getByRole('textbox', { name: '工单标题' }).fill(subject)
  await second.getByRole('textbox', { name: '问题描述' }).fill('请核对订单 10086 的物流。')
  await second.getByLabel('上传工单附件', { exact: true }).setInputFiles({
    name: 'assistant-proof.png',
    mimeType: 'image/png',
    buffer: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+r9xkAAAAASUVORK5CYII=', 'base64'),
  })
  await second.getByRole('button', { name: '确认提交' }).click()
  await expect(second.getByText('已提交')).toBeVisible()
  await page.reload()
  await expect(first.getByText('已取消')).toBeVisible()
  await second.getByRole('link', { name: /查看工单/ }).click()
  await expect(page.getByRole('heading', { name: subject })).toBeVisible()
  await expect(page.getByRole('button', { name: '下载 assistant-proof.png' })).toBeVisible()
  await page.getByRole('link', { name: '在智能助手中讨论' }).click()
  await expect(second.getByText('已提交')).toBeVisible()
  await expect(cards).toHaveCount(2)
})

test('客服运营页以业务 API 渲染排行图表', async ({ page }) => {
  await login(page, 'agent')
  await expect(page.getByRole('heading', { name: '我的待办工单' })).toBeVisible()
  await page.getByRole('link', { name: /待我处理的审批/ }).click()
  await expect(page.getByText('待我处理的审批', { exact: false })).toBeVisible()
  const approvals = page.waitForRequest((request) => {
    const url = new URL(request.url())
    return url.pathname === '/api/approvals' && url.searchParams.get('actionable') === 'false'
  })
  await page.getByRole('link', { name: '查看全部审批' }).click()
  expect(new URL((await approvals).url()).searchParams.has('state')).toBe(false)
  await expect(page.getByText('全部状态', { exact: true })).toBeVisible()
  await page.getByRole('link', { name: '运营分析', exact: true }).click()
  await expect(page.getByRole('heading', { name: '运营分析' })).toBeVisible()
  await expect(page.getByText('AI 自动处理率')).toBeVisible()
  await expect(page.getByRole('img', { name: '客服工作量排行' })).toBeVisible()
})

test('管理员工作台展示异常快捷入口与运营概览', async ({ page }) => {
  await login(page, 'admin')
  await expect(page.getByRole('heading', { name: '异常关注' })).toBeVisible()
  await expect(page.getByRole('heading', { name: '运营概览' })).toBeVisible()
  await page.getByRole('link', { name: /当前超时工单/ }).click()
  await expect(page.getByRole('checkbox', { name: '仅看超时' })).toBeChecked()
  await page.getByRole('link', { name: '工作台' }).last().click()
  await page.getByRole('link', { name: /失败知识文档/ }).click()
  await expect(page.getByRole('heading', { name: '失败知识文档' })).toBeVisible()
})

test('助手将 Markdown 格式化并拒绝原始 HTML 与危险链接', async ({ page }) => {
  await login(page, 'agent')
  await page.getByRole('link', { name: '智能助手', exact: true }).click()
  await page.getByRole('button', { name: '新建会话' }).click()
  await page.route('**/api/conversations/*/stream', async (route) => {
    const content = '**已核对** [业务文档](https://example.com/) [危险链接](javascript:alert(1))\n\n<script>invalid()</script>'
    const messages = {
      id: 9000001, role: 'ASSISTANT', content, runId: null, modelMode: 'OPENAI', status: 'COMPLETED',
      createdTicketId: null, sources: [], elapsedMs: 7, resolved: null, createdAt: new Date().toISOString(), pendingAction: null,
    }
    await route.fulfill({ contentType: 'text/event-stream',
      body: `event: delta\ndata: ${JSON.stringify({ text: content })}\n\nevent: done\ndata: ${JSON.stringify({ message: messages, tools: [] })}\n\n` })
  })
  await page.getByRole('textbox', { name: '咨询内容' }).fill('请核对')
  await page.getByRole('button', { name: '发送', exact: true }).click()
  const answer = page.getByRole('article').filter({ hasText: '已核对' }).last()
  await expect(answer.locator('strong', { hasText: '已核对' })).toBeVisible()
  await expect(answer.getByRole('link', { name: '业务文档' })).toBeVisible()
  await expect(answer.getByRole('link', { name: '危险链接' })).toHaveCount(0)
  await expect(answer.locator('script')).toHaveCount(0)
})
