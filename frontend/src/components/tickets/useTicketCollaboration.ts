import { shallowRef, watch } from 'vue'
import { getCollaboration, type Collaboration } from '../../api/tickets'

export function useTicketCollaboration(ticketId: () => number | undefined) {
  const state = shallowRef<Collaboration>()
  const unavailable = shallowRef(false)

  watch(ticketId, (id, _, onCleanup) => {
    state.value = undefined
    unavailable.value = false
    if (!id) return
    const abort = new AbortController()
    let timer: ReturnType<typeof setTimeout>

    async function refresh(ticket: number) {
      try {
        if (!document.hidden) {
          const result = await getCollaboration(ticket, abort.signal)
          if (abort.signal.aborted) return
          state.value = result
          unavailable.value = false
        }
      } catch {
        if (!abort.signal.aborted) unavailable.value = true
      } finally {
        if (!abort.signal.aborted && state.value?.status !== 'CLOSED') timer = setTimeout(() => void refresh(ticket), 5000)
      }
    }

    void refresh(id)
    onCleanup(() => {
      abort.abort()
      clearTimeout(timer)
    })
  }, { immediate: true })

  return { state, unavailable }
}
