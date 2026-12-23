export function renderSymbolsSprite(): string {
  return `
<svg width="0" height="0" style="position:absolute" aria-hidden="true">
  <defs>
    <!-- Looma woven geometric tiles (matching Edge Apps physics palette & Looma brand colors) -->
    <symbol id="g-red" viewBox="104 20 68 68">
      <path fill="#fa4438" d="M112.54,79.46c-11.39-11.39-11.39-29.85,0-41.24l9.68-9.68c11.39-11.39,29.85-11.39,41.24,0,11.39,11.39,11.39,29.85,0,41.24l-9.68,9.68c-11.39,11.39-29.85,11.39-41.24,0Z"/>
    </symbol>
    <symbol id="g-green" viewBox="20 104 68 68">
      <path fill="#19b94e" d="M88,138c0-18.78-15.22-34-34-34s-34,15.22-34,34,15.22,34,34,34,34-15.22,34-34Z"/>
    </symbol>
    <symbol id="g-blue" viewBox="103 103 70 70">
      <path fill="#258bfd" d="M105.51,128.59c-6.34-14.6,8.48-29.42,23.08-23.08,5.91,3.25,12.9,3.25,18.81,0,14.61-6.34,29.42,8.48,23.08,23.08-2.64,5.07-3.47,11.08-1.05,16.39,9.29,16.04-8.4,33.75-24.45,24.45-5.32-2.43-11.32-1.58-16.39,1.05-14.6,6.34-29.42-8.48-23.08-23.08,3.25-5.91,3.25-12.9,0-18.81Z"/>
    </symbol>
    <symbol id="g-yellow" viewBox="21 21 66 66">
      <path fill="#fec911" d="M48.64,21.86c3.16-2.48,7.56-2.48,10.72,0l7.95,6.24c.61.48,1.28.88,2,1.18l9.26,3.91c3.68,1.56,5.88,5.45,5.36,9.49l-1.31,10.15c-.1.78-.1,1.57,0,2.35l1.31,10.15c.52,4.04-1.68,7.93-5.36,9.49l-9.26,3.91c-.71.3-1.38.7-2,1.18l-7.95,6.24c-3.16,2.48-7.56,2.48-10.72,0l-7.95-6.24c-.61-.48-1.28-.87-2-1.18l-9.26-3.91c-3.68-1.56-5.88-5.45-5.36-9.49l1.31-10.15c.1-.78.1-1.57,0-2.35l-1.31-10.15c-.52-4.04,1.68-7.93,5.36-9.49l9.26-3.91c.71-.3,1.38-.7,2-1.18l7.95-6.24Z"/>
    </symbol>
    <symbol id="g-logo" viewBox="0 0 192 192">
      <use href="#g-red" x="104" y="20" width="68" height="68"/>
      <use href="#g-green" x="20" y="104" width="68" height="68"/>
      <use href="#g-blue" x="103" y="103" width="70" height="70"/>
      <use href="#g-yellow" x="21" y="21" width="66" height="66"/>
    </symbol>

    <symbol id="i-android" viewBox="0 0 24 24">
      <path fill="currentColor" d="M16.61 15.15c.61 0 1.1-.49 1.1-1.1 0-.61-.49-1.1-1.1-1.1-.61 0-1.1.49-1.1 1.1 0 .61.49 1.1 1.1 1.1M7.39 15.15c.61 0 1.1-.49 1.1-1.1 0-.61-.49-1.1-1.1-1.1-.61 0-1.1.49-1.1 1.1 0 .61.49 1.1 1.1 1.1M16.87 8.24l1.66-2.88a.434.434 0 0 0-.16-.59.447.447 0 0 0-.59.16l-1.69 2.93C14.85 7.32 13.48 7 12 7c-1.48 0-2.85.32-4.09.86L6.22 4.93a.447.447 0 0 0-.59-.16.434.434 0 0 0-.16.59l1.66 2.88C4.29 9.92 2 12.69 2 16h20c0-3.31-2.29-6.08-5.13-7.76z"/>
    </symbol>
    <symbol id="i-phone" viewBox="0 0 24 24">
      <path fill="currentColor" d="M7 23q-.825 0-1.412-.587T5 21V3q0-.825.588-1.412T7 1h10q.825 0 1.413.588T19 3v18q0 .825-.587 1.413T17 23H7Zm0-5v3h10v-3H7Zm5 2.5q.425 0 .713-.288T13 19.5q0-.425-.288-.712T12 18.5q-.425 0-.712.288T11 19.5q0 .425.288.713T12 20.5ZM7 16h10V6H7v10ZM7 4h10V3H7v1Z"/>
    </symbol>
    <symbol id="i-tablet" viewBox="0 0 24 24">
      <path fill="currentColor" d="M4 21q-.825 0-1.412-.587T2 19V5q0-.825.588-1.412T4 3h16q.825 0 1.413.588T22 5v14q0 .825-.587 1.413T20 21H4Zm2-2h12V5H6v14Z"/>
    </symbol>
    <symbol id="i-github" viewBox="0 0 24 24">
      <path fill="currentColor" d="M12 .5a11.5 11.5 0 0 0-3.64 22.41c.58.1.79-.25.79-.56v-2c-3.2.7-3.88-1.37-3.88-1.37-.52-1.33-1.28-1.69-1.28-1.69-1.05-.71.08-.7.08-.7 1.16.08 1.77 1.19 1.77 1.19 1.03 1.77 2.7 1.26 3.36.96.1-.75.4-1.26.73-1.55-2.55-.29-5.24-1.28-5.24-5.69 0-1.26.45-2.29 1.19-3.09-.12-.29-.52-1.46.11-3.05 0 0 .97-.31 3.17 1.18a11 11 0 0 1 5.77 0c2.2-1.49 3.17-1.18 3.17-1.18.63 1.59.23 2.76.11 3.05.74.8 1.19 1.83 1.19 3.09 0 4.42-2.7 5.39-5.26 5.68.41.36.78 1.06.78 2.14v3.17c0 .31.21.67.8.56A11.5 11.5 0 0 0 12 .5Z"/>
    </symbol>
    <symbol id="i-arrow" viewBox="0 0 24 24">
      <path fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" d="M5 12h14M13 6l6 6-6 6"/>
    </symbol>
    <symbol id="i-code" viewBox="0 0 24 24">
      <path fill="currentColor" d="m8 18-6-6 6-6 1.4 1.4L4.8 12l4.6 4.6L8 18Zm8 0-1.4-1.4 4.6-4.6-4.6-4.6L16 6l6 6-6 6Z"/>
    </symbol>
    <symbol id="i-cpu" viewBox="0 0 24 24">
      <path fill="currentColor" d="M9 17h6V9H9v8Zm2-2v-4h2v4h-2Zm-4 6v-2H5q-.825 0-1.412-.587T3 17v-2H1v-2h2v-2H1V9h2V7q0-.825.588-1.412T5 5h2V3h2v2h2V3h2v2h2V3h2v2h2q.825 0 1.413.588T21 7v2h2v2h-2v2h2v2h-2v2q0 .825-.587 1.413T19 19h-2v2h-2v-2h-2v2h-2v-2H9v2H7Zm12-4V7H5v10h14Z"/>
    </symbol>
    <symbol id="i-obsidian" viewBox="0 0 24 24">
      <path fill="currentColor" d="M12 2 5 6.2 3 15l7 7 8-2.5L21 9 12 2Zm0 3.2 5.4 4.4-2.1 7.2-5.3 1.7-4-4.1L7.3 7 12 5.2Z"/>
    </symbol>
    <symbol id="i-spark" viewBox="0 0 24 24">
      <path fill="currentColor" d="m12 2 2.4 7.6L22 12l-7.6 2.4L12 22l-2.4-7.6L2 12l7.6-2.4L12 2Z"/>
    </symbol>
    <symbol id="i-menu" viewBox="0 0 24 24">
      <path fill="currentColor" d="M4 7h16v2H4V7Zm0 8h16v2H4v-2Z"/>
    </symbol>
    <symbol id="i-sync" viewBox="0 0 24 24">
      <path fill="currentColor" d="M12 4V1L8 5l4 4V6c3.31 0 6 2.69 6 6 0 1.01-.25 1.97-.7 2.8l1.46 1.46A7.93 7.93 0 0 0 20 12c0-4.42-3.58-8-8-8Zm0 14c-3.31 0-6-2.69-6-6 0-1.01.25-1.97.7-2.8L5.24 7.74A7.93 7.93 0 0 0 4 12c0 4.42 3.58 8 8 8v3l4-4-4-4v3Z"/>
    </symbol>
    <symbol id="i-shield" viewBox="0 0 24 24">
      <path fill="currentColor" d="M12 2 4 5v6.09c0 5.05 3.41 9.76 8 10.91 4.59-1.15 8-5.86 8-10.91V5l-8-3Zm-1 14.5-3.5-3.5 1.41-1.41L11 13.67l4.59-4.59L17 10.5l-6 6Z"/>
    </symbol>
    <symbol id="i-layers" viewBox="0 0 24 24">
      <path fill="currentColor" d="m12 2 9 5-9 5-9-5 9-5Zm0 11.4 6.5-3.6L21 11l-9 5-9-5 2.5-1.2L12 13.4Zm0 4.2 6.5-3.6L21 15.2l-9 5-9-5 2.5-1.2 6.5 3.6Z"/>
    </symbol>
    <symbol id="i-bot" viewBox="0 0 24 24">
      <path fill="currentColor" d="M11 2h2v3h4a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3h4V2Zm-4 5a1 1 0 0 0-1 1v8a1 1 0 0 0 1 1h10a1 1 0 0 0 1-1V8a1 1 0 0 0-1-1H7Zm2.5 4a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3Zm5 0a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3Z"/>
    </symbol>
    <symbol id="i-check" viewBox="0 0 24 24">
      <path fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" d="m5 12 4.5 4.5L19 7"/>
    </symbol>
  </defs>
</svg>
`;
}
