<script setup lang="ts">
import { ElAlert, ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElOption, ElSelect, ElSwitch } from 'element-plus'
import { computed, reactive, shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { roleLabels, saveUser, type Role, type User, type UserInput } from '../../api/identity'

const props = defineProps<{ user?: User }>()
const emit = defineEmits<{ close: []; saved: [] }>()
const form = reactive<UserInput>({
  username: props.user?.username ?? '',
  displayName: props.user?.displayName ?? '',
  role: props.user?.role ?? 'AGENT',
  active: props.user?.active ?? true,
  password: '',
})
const error = shallowRef('')
const saving = shallowRef(false)
const touched = reactive({ username: false, name: false, password: false })
const usernameError = computed(() => !props.user && !/^[a-zA-Z0-9_.-]{1,40}$/.test(form.username)
  ? '请输入 1–40 个字符的账号，仅支持字母、数字、点、下划线和连字符。' : '')
const nameError = computed(() => !form.displayName.trim() ? '请输入姓名。' : '')
const passwordError = computed(() => {
  if (props.user && form.password === '') return ''
  if (!form.password.trim()) return '请输入非空白密码。'
  if (form.password.length < 12 || new TextEncoder().encode(form.password).length > 72) {
    return '密码至少 12 个字符，最多 72 字节。'
  }
  return ''
})
const invalid = computed(() => Boolean(usernameError.value || nameError.value || passwordError.value))
const allowedRoles = computed<Role[]>(() => {
  if (!props.user) return ['TENANT_ADMIN', 'AGENT', 'CUSTOMER']
  return props.user.role === 'CUSTOMER' ? ['CUSTOMER'] : ['TENANT_ADMIN', 'AGENT']
})

async function submit() {
  if (saving.value || invalid.value) return
  saving.value = true
  error.value = ''
  try {
    await saveUser(props.user?.id, { ...form, displayName: form.displayName.trim() })
    emit('saved')
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog :model-value="true" :title="user ? '编辑用户' : '新建用户'" width="min(480px, 92vw)"
    :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" @close="emit('close')">
    <ElForm label-position="top" @submit.prevent="submit">
      <ElAlert v-if="error" :title="error" type="error" :closable="false" show-icon />
      <ElFormItem label="账号" for="editor-username" :error="form.username || touched.username ? usernameError : ''">
        <ElInput id="editor-username" v-model="form.username" :disabled="Boolean(user)" maxlength="40" autocomplete="off"
          @blur="touched.username = true" />
      </ElFormItem>
      <ElFormItem label="姓名" for="editor-name" :error="form.displayName || touched.name ? nameError : ''">
        <ElInput id="editor-name" v-model="form.displayName" maxlength="80" @blur="touched.name = true" />
      </ElFormItem>
      <ElFormItem label="角色" for="editor-role">
        <ElSelect id="editor-role" v-model="form.role">
          <ElOption v-for="role in allowedRoles" :key="role" :value="role" :label="roleLabels[role]" />
        </ElSelect>
      </ElFormItem>
      <ElFormItem v-if="user" label="启用账号">
        <ElSwitch v-model="form.active" aria-label="启用账号" />
      </ElFormItem>
      <ElFormItem :label="user ? '重置密码（可选）' : '初始密码'" for="editor-password"
        :error="form.password || touched.password ? passwordError : ''">
        <ElInput id="editor-password" v-model="form.password" type="password" show-password
          maxlength="72" autocomplete="new-password" placeholder="至少 12 个字符" @blur="touched.password = true" />
      </ElFormItem>
      <ElButton type="primary" native-type="submit" :loading="saving" :disabled="invalid">保存用户</ElButton>
      <ElButton :disabled="saving" @click="emit('close')">取消</ElButton>
    </ElForm>
  </ElDialog>
</template>
