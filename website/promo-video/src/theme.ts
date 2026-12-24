export const VIDEO = {
  width: 1920,
  height: 1080,
  fps: 30,
  transitionFrames: 10,
  scenes: {
    intro: 140,     // 4.67s  (T1 midpoint @ 4.50s / f135)
    vault: 285,     // 9.50s  (T2 midpoint @ 13.67s / f410)
    semantic: 345,  // 11.50s (T3 midpoint @ 24.83s / f745)
    agent: 370,     // 12.33s (T4 midpoint @ 36.83s / f1105)
    sync: 270,      // 9.00s  (T5 midpoint @ 45.50s / f1365)
    outro: 140,     // 4.67s  (ends @ 50.00s / f1500)
  },
} as const;

export const TOTAL_FRAMES =
  VIDEO.scenes.intro +
  VIDEO.scenes.vault +
  VIDEO.scenes.semantic +
  VIDEO.scenes.agent +
  VIDEO.scenes.sync +
  VIDEO.scenes.outro -
  5 * VIDEO.transitionFrames; // 1500 frames = 50.00s exact

export const COLORS = {
  bg: "#0a0b0d",
  bgElevated: "rgba(18, 20, 28, 0.78)",
  bgCard: "rgba(16, 18, 25, 0.84)",
  bgChip: "rgba(255, 255, 255, 0.06)",
  border: "rgba(255, 255, 255, 0.13)",
  borderStrong: "rgba(255, 255, 255, 0.22)",
  fg: "#f4f6fa",
  fgMuted: "rgba(244, 246, 250, 0.76)",
  fgSubtle: "#94a3b8",
  fgDim: "rgba(244, 246, 250, 0.56)",

  // Signature Looma woven mark + edge-showcase accents
  blue: "#4285f4",
  blueBright: "#8ab4f8",
  blueBrand: "#258bfd",
  green: "#19b94e",
  greenBright: "#81c995",
  mint: "#c4eed0",
  teal: "#0e4f5c",
  yellow: "#fec911",
  yellowBright: "#fdd663",
  red: "#fa4438",
  redSoft: "#f28b82",
  purple: "#7e57c2",
  indigo: "#566cde",
  purpleBright: "#c8b6ff",
} as const;

export const FONTS = {
  sans: '"LoomaNotoSC", "Noto Sans SC", "Microsoft YaHei", sans-serif',
  mono: '"Cascadia Code", "Consolas", "LoomaNotoSC", monospace',
} as const;

export const SAFE = {
  x: 96,
  y: 68,
} as const;
