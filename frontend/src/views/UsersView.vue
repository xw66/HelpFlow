<script setup lang="ts">
import { ElAlert, ElButton } from 'element-plus'
import { shallowRef } from 'vue'
import { apiError } from '../api/http'
import { fetchUsers, type User, type UserPage } from '../api/identity'
import RolePermissions from '../components/identity/RolePermissions.vue'
import UserEditor from '../components/identity/UserEditor.vue'
import UserTable from '../components/identity/UserTable.vue'

const result = shallowRef<UserPage>()
const error = shallowRef('')
const loading = shallowRef(false)
const editorOpen = shallowRef(false)
const selected = shallowRef<User>()

async function load(page = 1) {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    result.value = await fetchUsers(page, 20)
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    loading.value = false
  }
}

function edit(user?: User) {
  selected.value = user
  editorOpen.value = true
}

function saved() {
  editorOpen.value = false
  void load(result.value?.page)
}

void load()
</script>

<template>
  <section>
    <div class="page-header">
      <div><h1>用户与角色</h1><p>管理当前企业的成员、账号状态和角色权限。</p></div>
      <ElButton type="primary" @click="edit()">新建用户</ElButton>
    </div>
    <div class="directory">
      <section class="surface" aria-label="成员列表" :aria-busy="loading">
        <ElAlert v-if="error" :title="error" type="error" :closable="false" show-icon />
        <ElButton v-if="error" @click="load(result?.page)">重新加载</ElButton>
        <p v-if="loading && !result" role="status">正在加载用户…</p>
        <UserTable :result="result" @edit="edit" @page="load" />
      </section>
      <RolePermissions />
    </div>
    <UserEditor v-if="editorOpen" :user="selected" @close="editorOpen = false" @saved="saved" />
  </section>
</template>

<style scoped>
.directory { display: grid; grid-template-columns: minmax(0, 1fr) 255px; gap: 18px; align-items: start; }
@media (max-width: 960px) { .directory { grid-template-columns: minmax(0, 1fr); } }
</style>
