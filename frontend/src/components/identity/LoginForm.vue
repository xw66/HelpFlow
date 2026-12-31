<script setup lang="ts">
import { ElAlert, ElButton, ElForm, ElFormItem, ElInput } from 'element-plus'
import { computed, reactive } from 'vue'
import type { Login } from '../../api/identity'

const props = defineProps<{ loading: boolean; error: string; tenant: string }>()
const emit = defineEmits<{ submit: [credentials: Login] }>()
const form = reactive<Login>({ tenantCode: props.tenant, username: '', password: '' })
const incomplete = computed(() => !form.tenantCode.trim() || !form.username.trim() || !form.password)

function submit() {
  if (props.loading || incomplete.value) return
  emit('submit', { ...form, tenantCode: form.tenantCode.trim(), username: form.username.trim() })
}
</script>

<template>
  <ElForm label-position="top" size="large" @submit.prevent="submit">
    <ElAlert v-if="error" type="error" :closable="false" :title="error" show-icon class="login-error" />
    <ElFormItem v-if="!tenant" label="企业标识" for="tenant">
      <ElInput id="tenant" v-model="form.tenantCode" placeholder="输入企业标识" autocomplete="organization" maxlength="40" />
    </ElFormItem>
    <ElFormItem label="账号" for="username">
      <ElInput id="username" v-model="form.username" placeholder="输入账号" autocomplete="username" maxlength="40" />
    </ElFormItem>
    <ElFormItem label="密码" for="password">
      <ElInput id="password" v-model="form.password" type="password" show-password placeholder="输入密码"
        autocomplete="current-password" maxlength="72" />
    </ElFormItem>
    <ElButton type="primary" native-type="submit" :loading="loading" :disabled="incomplete" class="submit">
      登录工作台
    </ElButton>
  </ElForm>
</template>

<style scoped>
.login-error { margin-bottom: 18px; }
.submit { width: 100%; margin-top: 4px; }
</style>
