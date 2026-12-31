<script setup lang="ts">
import { ElAlert, ElButton, ElInput } from 'element-plus'
import { shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { rateTicket, type TicketRating } from '../../api/tickets'

const props = defineProps<{ ticketId: number; rating: TicketRating | null; customer: boolean }>()
const emit = defineEmits<{ rated: [rating: TicketRating] }>()
const stars = shallowRef<number>()
const feedback = shallowRef('')
const busy = shallowRef(false)
const error = shallowRef('')

async function submit() {
  if (!stars.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    emit('rated', await rateTicket(props.ticketId, stars.value, feedback.value.trim()))
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section v-if="rating || customer" class="surface rating" aria-labelledby="rating-title">
    <h2 id="rating-title">服务评价</h2>
    <div v-if="rating">
      <strong>已评价 · {{ rating.stars }} / 5 星</strong>
      <p v-if="rating.feedback">{{ rating.feedback }}</p>
    </div>
    <form v-else @submit.prevent="submit">
      <ElAlert v-if="error" :title="error" type="error" :closable="false" show-icon />
      <fieldset :disabled="busy">
        <legend>你对这次服务满意吗？</legend>
        <label v-for="value in 5" :key="value"><input v-model="stars" type="radio" name="stars" :value="value" />{{ value }} 星</label>
      </fieldset>
      <ElInput v-model="feedback" maxlength="500" type="textarea" :rows="3" aria-label="评价内容" placeholder="填写评价（选填）" />
      <ElButton type="primary" native-type="submit" :disabled="!stars" :loading="busy">提交评价</ElButton>
    </form>
  </section>
</template>

<style scoped>
h2 { margin: 0 0 12px; font-size: 17px; }
form { display: grid; gap: 13px; justify-items: start; max-width: 570px; }
fieldset { display: flex; align-items: baseline; flex-wrap: wrap; gap: 10px; border: 0; padding: 5px 0 0; margin: 0; }
legend { color: var(--muted); font-size: 13px; }
label { display: flex; align-items: center; gap: 3px; cursor: pointer; }
p { margin: 7px 0 0; white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
