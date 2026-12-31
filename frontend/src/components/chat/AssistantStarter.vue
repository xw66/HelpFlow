<script setup lang="ts">
defineProps<{ busy: boolean }>()
defineEmits<{ select: [question: string] }>()
const questions = ['查询订单发货进度', '了解退换货政策', '查询我的历史工单', '转人工处理']
</script>

<template>
  <div class="starter">
    <h2>有什么可以帮你？</h2>
    <p>你可以查订单、了解售后政策，或请客服进一步处理。</p>
    <div class="suggestions" aria-label="快捷提问">
      <button v-for="question in questions" :key="question" type="button" :disabled="busy"
        @click="$emit('select', question)">{{ question }}</button>
    </div>
  </div>
</template>

<style scoped>
.starter { display: grid; place-items: center; text-align: center; padding: clamp(24px, 6vw, 65px) 12px; }
h2 { margin: 0; font-size: clamp(21px, 3vw, 30px); }
p { color: var(--muted); margin: 10px 0 22px; }
.suggestions { display: flex; flex-wrap: wrap; justify-content: center; gap: 8px; }
button { padding: 8px 13px; border: 1px solid #caddd1; background: #f4f8f5; color: #175b43; font: inherit;
  font-size: 13px; border-radius: 20px; cursor: pointer; }
button:hover:not(:disabled) { background: #e6f2ea; }
button:disabled { opacity: .55; cursor: wait; }
</style>
