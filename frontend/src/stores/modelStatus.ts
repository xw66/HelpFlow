import { defineStore } from 'pinia'
import { shallowRef } from 'vue'
import { fetchModelStatus, type ModelMode } from '../api/knowledge'

export const useModelStatus = defineStore('model-status', () => {
  const mode = shallowRef<ModelMode>()
  const unavailable = shallowRef(false)
  let request = 0

  function set(value?: ModelMode) {
    ++request
    mode.value = value
    unavailable.value = false
  }

  async function load() {
    set()
    const started = request
    try {
      const status = await fetchModelStatus()
      if (request === started) mode.value = status.mode
    } catch {
      if (request === started) unavailable.value = true
    }
  }

  return { mode, unavailable, set, load }
})
