<script setup lang="ts">
import { ElAlert, ElButton, ElCheckbox, ElCheckboxGroup, ElOption, ElSelect } from 'element-plus'
import { computed, shallowRef, watch } from 'vue'
import { apiError } from '../../api/http'
import { fetchRoles, permissionLabels, roleLabels, saveRole, type Permission, type Role, type RoleGrant } from '../../api/identity'

const roles = shallowRef<RoleGrant[]>()
const selected = shallowRef<Role>('AGENT')
const active = computed(() => roles.value?.find((role) => role.code === selected.value))
const permissions = shallowRef<Permission[]>([])
const saving = shallowRef(false)
const error = shallowRef('')
const saved = shallowRef(false)
watch(active, (role) => {
  if (role) permissions.value = [...role.permissions]
})

async function load() {
  error.value = ''
  try {
    roles.value = await fetchRoles()
  } catch (failure) {
    error.value = apiError(failure)
  }
}

async function save() {
  if (!roles.value) return
  const role = selected.value
  saving.value = true
  error.value = ''
  saved.value = false
  try {
    const result = await saveRole(role, permissions.value)
    roles.value = roles.value.map((entry) => entry.code === role ? result : entry)
    saved.value = true
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    saving.value = false
  }
}

void load()
</script>

<template>
  <section class="surface" aria-labelledby="roles-title">
    <h2 id="roles-title">角色权限</h2>
    <ElAlert v-if="error" type="error" :title="error" :closable="false" show-icon />
    <ElAlert v-else-if="saved" type="success" title="角色权限已保存" :closable="false" show-icon />
    <ElButton v-if="error && !roles" @click="load">重新加载</ElButton>
    <template v-if="active">
      <ElSelect v-model="selected" :disabled="saving" aria-label="角色" @change="saved = false">
        <ElOption v-for="role in roles" :key="role.code" :value="role.code" :label="roleLabels[role.code]" />
      </ElSelect>
      <ElCheckboxGroup v-model="permissions" class="permission-list" aria-label="权限列表"
        :disabled="active.code === 'TENANT_ADMIN' || saving" @change="saved = false">
        <ElCheckbox v-for="code in active.availablePermissions" :key="code" :value="code">
          {{ permissionLabels[code] }}
        </ElCheckbox>
      </ElCheckboxGroup>
      <ElButton v-if="active.code !== 'TENANT_ADMIN'" type="primary" :loading="saving" @click="save">保存权限</ElButton>
    </template>
  </section>
</template>

<style scoped>
h2 { margin: 0 0 18px; font-size: 17px; }
.el-alert { margin-bottom: 12px; }
.permission-list { margin: 10px 0 15px; display: grid; }
</style>
