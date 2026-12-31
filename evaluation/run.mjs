import { existsSync } from 'node:fs'
import { readFile, mkdir, writeFile } from 'node:fs/promises'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { setTimeout as delay } from 'node:timers/promises'
import { performance } from 'node:perf_hooks'

const root = dirname(fileURLToPath(import.meta.url))
const env = resolve(root, '../.env')
if (existsSync(env)) process.loadEnvFile(env)
const base = process.env.HELPFLOW_EVAL_URL ?? `http://127.0.0.1:${process.env.HELPFLOW_PORT ?? 8088}`
const password = process.env.DEMO_PASSWORD
if (!password) throw new Error('DEMO_PASSWORD is required for the demonstration tenant.')
const version = 'helpflow-zh-1'
const corpus = JSON.parse(await readFile(resolve(root, 'knowledge.json'), 'utf8'))
const toolCases = JSON.parse(await readFile(resolve(root, 'agent.json'), 'utf8'))
const ragCount = corpus.reduce((sum, doc) => sum + doc.questions.length, 0)
const agentCount = toolCases.reduce((sum, item) => sum + item.questions.length, 0)
if (ragCount !== 50 || agentCount !== 30) throw new Error('Expected 50 RAG and 30 Agent questions.')

async function api(method, path, token, payload) {
  const headers = token ? { Authorization: `Bearer ${token}` } : {}
  let body
  if (payload instanceof FormData) {
    body = payload
  } else if (payload !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(payload)
  }
  const started = performance.now()
  const response = await fetch(base + path, { method, headers, body, signal: AbortSignal.timeout(175_000) })
  if (!response.ok) throw new Error(`${method} ${path.split('?')[0]}: HTTP ${response.status}`)
  const data = response.status === 204 || response.headers.get('content-length') === '0'
    ? undefined : (await response.json()).data
  return { data, latency: Math.round((performance.now() - started) * 100) / 100 }
}

async function login(username) {
  return (await api('POST', '/api/auth/login', undefined, { tenantCode: 'alpha', username, password })).data.token
}

async function waitIndexed(admin, id) {
  const deadline = Date.now() + 120_000
  while (Date.now() < deadline) {
    const { data } = await api('GET', `/api/knowledge/documents/${id}`, admin)
    if (data.document.status === 'COMPLETED') return
    if (data.document.status === 'FAILED') throw new Error(`Evaluation document ${id} failed indexing.`)
    await delay(500)
  }
  throw new Error(`Evaluation document ${id} timed out.`)
}

const fraction = (n, d) => d ? Math.round(n * 1e6 / d) / 1e6 : null
const percentile = (values, q) => values.length
  ? [...values].sort((a, b) => a - b)[Math.ceil(q * values.length) - 1] : null
const documentIds = new Map()
const ticketIds = []
const rag = []
const agent = []
const tokens = []
const failures = []
const admin = await login('admin')
const customer = await login('customer')
const operator = await login('agent')
const { data: status } = await api('GET', '/api/ai/status', admin)
const mode = status.mode
console.log(`Evaluation mode: ${mode}`)

function usage(response) {
  if (Number.isInteger(response.promptTokens) && Number.isInteger(response.completionTokens)) {
    tokens.push(response.promptTokens + response.completionTokens)
  }
}

try {
  for (const doc of corpus) {
    const form = new FormData()
    form.append('file', new Blob([`# ${doc.title}\n\n${doc.body}\n`], { type: 'text/markdown' }), `eval-${doc.id}.md`)
    form.append('visibility', 'CUSTOMER')
    const upload = await api('POST', '/api/knowledge/documents', admin, form)
    documentIds.set(doc.id, upload.data.id)
  }
  await Promise.all([...documentIds.values()].map((id) => waitIndexed(admin, id)))

  for (const doc of corpus) {
    for (const question of doc.questions) {
      const expected = documentIds.get(doc.id)
      try {
        const retrieved = await api('GET', `/api/knowledge/search?limit=10&q=${encodeURIComponent(question)}`, customer)
        const answered = await api('POST', '/api/knowledge/answer', customer, { question })
        const rank = retrieved.data.sources.findIndex((source) => source.documentId === expected) + 1
        const cited = answered.data.sources.some((source) =>
          source.documentId === expected && source.name && source.location && source.text)
        rag.push({ topic: doc.id, question, rank, cited, searchMs: retrieved.latency, answerMs: answered.latency })
        usage(answered.data)
      } catch (failure) {
        failures.push({ kind: 'rag', question, error: failure.message })
        rag.push({ topic: doc.id, question, rank: 0, cited: false })
      }
    }
  }

  for (const item of toolCases) {
    for (const question of item.questions) {
      try {
        const result = await api('POST', '/api/agent/runs', customer, {
          question, allowTicketCreation: Boolean(item.write),
        })
        if (result.data.createdTicketId) ticketIds.push(result.data.createdTicketId)
        const trace = result.data.tools
        const expected = item.order
          ? [{ tool: 'queryOrder', field: 'orderNumber', value: '****' + item.order.slice(-4) },
            ...(item.tools.includes('queryLogistics') ? [{ tool: 'queryLogistics', field: 'orderNumber',
              value: '****' + item.order.slice(-4) }] : [])]
          : item.write ? [{ tool: 'createTicket', field: 'priority', value: 'P3' }] : []
        const passed = expected.filter(({ tool, field, value }) =>
          trace.some((entry) => entry.tool === tool && JSON.parse(entry.arguments)[field] === value)).length
        agent.push({
          case: item.case, question, status: result.data.status, expected: item.tools,
          actual: trace.map((entry) => entry.tool),
          calls: trace.length, successes: trace.filter((entry) => entry.status === 'SUCCESS').length,
          parameterChecks: expected.length, parameterPasses: passed, latencyMs: result.latency,
        })
        usage(result.data)
      } catch (failure) {
        failures.push({ kind: 'agent', question, error: failure.message })
        agent.push({
          case: item.case, question, status: 'ERROR', expected: item.tools, actual: [],
          calls: 0, successes: 0,
          parameterChecks: item.order ? (item.tools.includes('queryLogistics') ? 2 : 1) : Number(Boolean(item.write)),
          parameterPasses: 0,
        })
      }
    }
  }

  const lookup = []
  for (let batch = 0; batch < 20; batch++) {
    const rows = await Promise.all(Array.from({ length: 4 }, () => api('GET', '/api/tickets?page=1&size=20', operator)))
    lookup.push(...rows.map((row) => row.latency))
  }
  const reduce = (field) => agent.reduce((sum, row) => sum + row[field], 0)
  const readings = (rows, field) => rows.map((row) => row[field]).filter(Number.isFinite)
  const metrics = {
    recallAt5: fraction(rag.filter((item) => 0 < item.rank && item.rank <= 5).length, ragCount),
    mrrAt10: fraction(rag.reduce((sum, item) => sum + (item.rank ? 1 / item.rank : 0), 0), ragCount),
    citationCompleteness: fraction(rag.filter((item) => item.cited).length, ragCount),
    toolCallSuccessRate: fraction(reduce('successes'), reduce('calls')),
    toolParameterAccuracy: fraction(reduce('parameterPasses'), reduce('parameterChecks')),
    toolPlanExactMatch: fraction(agent.filter((row) => row.actual.join(',') === row.expected.join(',')).length, agentCount),
    ragSearchP50Ms: percentile(readings(rag, 'searchMs'), 0.50), ragSearchP95Ms: percentile(readings(rag, 'searchMs'), 0.95),
    ragAnswerP50Ms: percentile(readings(rag, 'answerMs'), 0.50), ragAnswerP95Ms: percentile(readings(rag, 'answerMs'), 0.95),
    agentP50Ms: percentile(readings(agent, 'latencyMs'), 0.50), agentP95Ms: percentile(readings(agent, 'latencyMs'), 0.95),
    listP50Ms: percentile(lookup, 0.50), listP95Ms: percentile(lookup, 0.95), listSamples: lookup.length,
    tokens: tokens.length ? tokens.reduce((sum, item) => sum + item, 0) : null,
    usageSamples: tokens.length, failedRequests: failures.length,
  }
  const row = await api('POST', '/api/evaluations', admin, { datasetVersion: version, ragCases: ragCount, agentCases: agentCount, metrics })
  const output = resolve(process.env.HELPFLOW_EVAL_OUTPUT ?? resolve(root, 'results/latest.json'))
  await mkdir(dirname(output), { recursive: true })
  await writeFile(output, JSON.stringify({
    evaluatedAt: new Date().toISOString(), mode, datasetVersion: version, recordId: row.data.id,
    ragCases: ragCount, agentCases: agentCount, metrics, rag, agent, failures,
  }, null, 2) + '\n')
  console.log(JSON.stringify({ mode, ragCases: ragCount, agentCases: agentCount, metrics, output }, null, 2))
} finally {
  for (const id of documentIds.values()) await api('DELETE', `/api/knowledge/documents/${id}`, admin)
  for (const id of ticketIds) {
    await api('POST', `/api/tickets/${id}/assign`, operator, {})
    for (const status of ['IN_PROGRESS', 'RESOLVED', 'CLOSED']) {
      await api('POST', `/api/tickets/${id}/status`, operator, { status })
    }
    await api('DELETE', `/api/tickets/${id}`, operator)
  }
  for (const token of [customer, operator, admin]) await api('POST', '/api/auth/logout', token)
}
