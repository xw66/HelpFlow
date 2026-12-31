<template>
  <span class="brand" aria-label="HelpFlow">
    <span class="brand-mark" aria-hidden="true"><i></i><i></i><i></i></span>
    HelpFlow
  </span>
</template>

<style scoped>
.brand {
  display: inline-flex;
  width: fit-content;
  align-items: center;
  gap: 10px;
  font-size: 21px;
  font-weight: 750;
  letter-spacing: -0.06em;
  white-space: nowrap;
}
.brand-mark {
  display: grid;
  width: 30px;
  height: 30px;
  align-content: center;
  justify-items: center;
  gap: 3px;
  border-radius: 8px;
  background: var(--accent);
  transform: rotate(-8deg);
}
.brand-mark i {
  height: 3px;
  width: 14px;
  border-radius: 3px;
  background: #fff;
  transform: skew(-28deg);
}
.brand-mark i:first-child { width: 9px; margin-left: 5px; }
.brand-mark i:last-child { width: 9px; margin-right: 5px; }
</style>
