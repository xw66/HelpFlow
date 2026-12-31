<script setup lang="ts">
import { ElAlert, ElAutocomplete, ElButton, ElForm, ElFormItem, ElInput, ElOption, ElPopconfirm, ElSelect, ElTag } from 'element-plus'
import { computed, reactive, shallowRef } from 'vue'
import { apiError } from '../api/http'
import { discoverModels, getModelSettings, resetModelSettings, saveModelSettings, testModel,
  type ModelConfiguration, type ModelSettings, type Provider } from '../api/modelSettings'
import { useModelStatus } from '../stores/modelStatus'

const status = useModelStatus()
const settings = shallowRef<ModelSettings>()
const form = reactive({ provider: undefined as Provider | undefined, baseUrl: '', apiKey: '', model: '' })
const discovered = shallowRef<string[]>([])
const action = shallowRef<'load' | 'save' | 'reset' | 'discover' | 'test'>()
const feedback = shallowRef('')
const error = shallowRef('')
const preset = computed(() => settings.value?.presets.find(({ id }) => id === form.provider))
const activeProvider = computed(() => settings.value?.presets.find(({ id }) => id === settings.value?.current.provider)?.name)
const canReuseKey = computed(() => {
  const current = settings.value?.current
  if (!current?.hasApiKey || current.provider !== form.provider) return false
  return form.provider !== 'CUSTOM' || current.baseUrl === form.baseUrl.trim()
})
const options = computed(() => Array.from(new Set([...(preset.value?.suggestedModels ?? []), ...discovered.value])))
const canProbe = computed(() => form.provider && form.provider !== 'MOCK' && Boolean(form.apiKey.trim() || canReuseKey.value)
  && (form.provider !== 'CUSTOM' || Boolean(form.baseUrl.trim())))
const canSave = computed(() => form.provider === 'MOCK' || (canProbe.value && Boolean(form.model?.trim())))

function apply(data: ModelSettings) {
  settings.value = data
  form.provider = data.current.provider ?? undefined
  form.baseUrl = data.current.baseUrl ?? ''
  form.model = data.current.provider ? data.current.chatModel ?? '' : ''
  form.apiKey = ''
  discovered.value = []
  status.set(data.current.mode)
}

function changeProvider() {
  const current = settings.value?.current
  const restore = current?.provider === form.provider ? current : undefined
  form.baseUrl = restore?.baseUrl ?? ''
  form.apiKey = ''
  form.model = restore?.chatModel ?? preset.value?.suggestedModels[0] ?? ''
  discovered.value = []
  feedback.value = ''
  error.value = ''
}

function suggestModels(query: string) {
  const term = query.trim().toLowerCase()
  return options.value.filter((model) => model.toLowerCase().includes(term)).map((value) => ({ value }))
}

function input(): ModelConfiguration {
  return { provider: form.provider!, baseUrl: form.baseUrl.trim() || undefined,
    chatModel: form.model?.trim() || undefined, apiKey: form.apiKey.trim() || undefined }
}

async function run(kind: NonNullable<typeof action.value>) {
  if (action.value || (kind === 'save' || kind === 'test') && !canSave.value
    || kind === 'discover' && !canProbe.value) return
  error.value = ''
  feedback.value = ''
  action.value = kind
  try {
    switch (kind) {
      case 'load': apply(await getModelSettings()); break
      case 'save':
        apply(await saveModelSettings(input()))
        feedback.value = '设置已保存，当前企业的新请求将使用该模型。'
        break
      case 'reset':
        apply(await resetModelSettings())
        feedback.value = '已恢复部署默认配置。'
        break
      case 'discover':
        discovered.value = await discoverModels(input())
        feedback.value = discovered.value.length ? `已获取 ${discovered.value.length} 个模型。` : '供应商返回空列表，可以手动输入模型 ID。'
        break
      case 'test':
        await testModel(input())
        feedback.value = '模型已返回答复，连接测试通过。'
        break
    }
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    action.value = undefined
  }
}

void run('load')
</script>

<template>
  <section>
    <header class="page-header"><div><h1>模型设置</h1><p>为当前企业选择智能助手使用的对话模型。</p></div></header>
    <ElAlert v-if="error" class="message" :title="error" type="error" :closable="false" show-icon />
    <ElAlert v-if="feedback" class="message" :title="feedback" type="success" :closable="false" show-icon />
    <p v-if="action === 'load'" role="status">正在读取模型设置…</p>
    <ElButton v-if="!settings && action !== 'load'" @click="run('load')">重新加载</ElButton>
    <template v-if="settings">
      <section class="surface current" aria-label="当前对话模型">
        <div>
          <h2>当前对话模型</h2>
          <p>{{ settings.current.inherited ? '部署默认配置' : activeProvider }}
            <span v-if="settings.current.chatModel"> · {{ settings.current.chatModel }}</span>
          </p>
        </div>
        <ElTag :type="settings.current.mode === 'MOCK' ? 'warning' : 'success'" effect="plain">
          {{ settings.current.mode === 'MOCK' ? 'MOCK 演示' : 'API 模型' }}
        </ElTag>
      </section>
      <section class="surface editor">
        <ElForm label-position="top" :disabled="Boolean(action)" @submit.prevent="run('save')">
          <ElFormItem label="模型提供商">
            <ElSelect v-model="form.provider" aria-label="模型提供商" placeholder="选择提供商" @change="changeProvider">
              <ElOption v-for="item in settings.presets" :key="item.id" :label="item.name" :value="item.id" />
            </ElSelect>
          </ElFormItem>
          <template v-if="form.provider && form.provider !== 'MOCK'">
            <ElFormItem label="API 地址" for="model-base-url">
              <ElInput id="model-base-url" :model-value="form.provider === 'CUSTOM' ? form.baseUrl : preset?.baseUrl ?? ''"
                :readonly="form.provider !== 'CUSTOM'" maxlength="500" placeholder="https://api.example.com/v1"
                @update:model-value="form.baseUrl = $event; discovered = []" />
            </ElFormItem>
            <ElFormItem label="API 密钥" for="model-api-key">
              <ElInput id="model-api-key" v-model="form.apiKey" type="password" show-password autocomplete="new-password"
                maxlength="512" :placeholder="canReuseKey ? '已保存密钥，留空继续使用' : '输入该提供商的 API 密钥'" />
            </ElFormItem>
            <ElFormItem label="对话模型" for="chat-model">
              <div class="model-row">
                <ElAutocomplete id="chat-model" v-model="form.model" :fetch-suggestions="suggestModels"
                  maxlength="160" placeholder="输入模型 ID，或从建议中选择" />
                <ElButton :disabled="!canProbe" :loading="action === 'discover'" @click="run('discover')">获取模型列表</ElButton>
              </div>
              <p class="hint">{{ form.provider === 'VOLCENGINE' ? '可输入模型 ID 或方舟推理接入点 ID。' : '可以使用供应商返回的模型，或手动输入模型 ID。' }}</p>
            </ElFormItem>
          </template>
          <p class="hint embedding">知识库向量模型沿用部署配置。</p>
          <div class="buttons">
            <ElButton type="primary" native-type="submit" :disabled="!canSave" :loading="action === 'save'">保存设置</ElButton>
            <ElButton v-if="form.provider && form.provider !== 'MOCK'" :disabled="!canSave" :loading="action === 'test'"
              @click="run('test')">测试对话</ElButton>
            <ElPopconfirm v-if="!settings.current.inherited" title="恢复部署默认配置并移除已保存的 API 密钥？"
              confirm-button-text="恢复默认" cancel-button-text="取消" :width="255" @confirm="run('reset')">
              <template #reference><ElButton :loading="action === 'reset'">使用部署默认</ElButton></template>
            </ElPopconfirm>
          </div>
        </ElForm>
      </section>
    </template>
  </section>
</template>

<style scoped>
.current, .editor, .message { max-width: 720px; margin-bottom: 14px; }
.current { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px; }
h2 { margin: 0; font-size: 17px; }
.current p { margin: 7px 0 0; color: var(--muted); overflow-wrap: anywhere; }
.model-row { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; width: 100%; }
.model-row .el-autocomplete { width: 100%; }
.hint { margin: 6px 0 0; color: var(--muted); font-size: 13px; line-height: 1.55; }
.embedding { margin: 0 0 14px; }
.buttons { display: flex; gap: 8px; flex-wrap: wrap; }
.buttons :deep(.el-button) { margin-left: 0; }
@media (max-width: 520px) { .model-row { grid-template-columns: 1fr; } .model-row .el-button { justify-self: start; } }
</style>
