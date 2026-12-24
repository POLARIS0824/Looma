import React from "react";
import { Easing, interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { EyebrowPill } from "../components/GlassBadge";
import { LoomaMark } from "../components/LoomaMark";
import { SceneBackdrop } from "../components/SceneBackdrop";
import { COLORS, FONTS, VIDEO } from "../theme";

const PILL_ITEMS = [
  { label: "UTF-8 .md 原地读写", color: COLORS.blueBrand },
  { label: "兼容桌面 Obsidian", color: COLORS.green },
  { label: "EmbeddingGemma 2 离线", color: COLORS.yellow },
  { label: "Google ADK 2.2.0", color: COLORS.purpleBright },
];

export const Scene1Intro: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();

  const logoSpring = spring({
    frame,
    fps,
    config: { damping: 16, stiffness: 150, mass: 0.85 },
  });

  // Crisp exit clearing BEFORE transition midpoint so text never ghosts into Scene 2
  const exitOp = interpolate(
    frame,
    [VIDEO.scenes.intro - 11, VIDEO.scenes.intro - 5],
    [1, 0],
    { extrapolateLeft: "clamp", extrapolateRight: "clamp" },
  );
  const exitScale = interpolate(
    frame,
    [VIDEO.scenes.intro - 12, VIDEO.scenes.intro],
    [1, 0.97],
    { extrapolateLeft: "clamp", extrapolateRight: "clamp" },
  );

  // Tightened entrances: everything 100% crisp and settled by ~2.1s (frame 63)
  const lockupOp = interpolate(frame, [6, 22], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const lockupY = interpolate(frame, [6, 24], [18, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  const titleOp = interpolate(frame, [12, 28], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const titleY = interpolate(frame, [12, 32], [26, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  const subOp = interpolate(frame, [20, 38], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const subY = interpolate(frame, [20, 40], [16, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  // Start partially drawn at Frame 0 so poster/first frame has unmistakable woven geometry
  const lineDraw = interpolate(frame, [0, 34], [0.38, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  return (
    <SceneBackdrop
      primaryGlow={COLORS.blueBrand}
      secondaryGlow={COLORS.green}
      glowX={50}
      glowY={42}
      secondaryX={24}
      secondaryY={76}
      intensity={1.25}
    >
      {/* Delicate geometric woven threads — visible from Frame 0 */}
      <svg
        viewBox="0 0 1920 1080"
        style={{
          position: "absolute",
          inset: 0,
          width: "100%",
          height: "100%",
          pointerEvents: "none",
          opacity: 0.28 * exitOp,
        }}
      >
        <path
          d="M -40 340 Q 520 340 960 540 T 1960 340"
          fill="none"
          stroke={COLORS.blueBrand}
          strokeWidth="1.8"
          strokeDasharray={2400}
          strokeDashoffset={2400 * (1 - lineDraw)}
        />
        <path
          d="M -40 740 Q 560 720 960 540 T 1960 720"
          fill="none"
          stroke={COLORS.green}
          strokeWidth="1.8"
          strokeDasharray={2400}
          strokeDashoffset={2400 * (1 - lineDraw)}
        />
        <path
          d="M 520 -40 L 1400 1120"
          fill="none"
          stroke={COLORS.yellow}
          strokeWidth="1.2"
          strokeOpacity="0.52"
          strokeDasharray={1600}
          strokeDashoffset={1600 * (1 - lineDraw)}
        />
        <path
          d="M 1400 -40 L 520 1120"
          fill="none"
          stroke={COLORS.red}
          strokeWidth="1.2"
          strokeOpacity="0.42"
          strokeDasharray={1600}
          strokeDashoffset={1600 * (1 - lineDraw)}
        />
      </svg>

      {/* Subtle warm halo behind logo even on Frame 0 */}
      <div
        style={{
          position: "absolute",
          left: "50%",
          top: "38%",
          width: 480,
          height: 480,
          marginLeft: -240,
          marginTop: -240,
          borderRadius: "50%",
          background:
            "radial-gradient(circle, rgba(37,139,253,0.22) 0%, rgba(25,185,78,0.12) 45%, transparent 72%)",
          filter: "blur(42px)",
          opacity: exitOp,
          pointerEvents: "none",
        }}
      />

      {/* Main centered composition */}
      <div
        style={{
          position: "absolute",
          inset: 0,
          display: "flex",
          flexDirection: "column",
          alignItems: "center",
          justifyContent: "center",
          padding: "0 120px",
          fontFamily: FONTS.sans,
          opacity: exitOp,
          scale: exitScale,
        }}
      >
        {/* Looma woven icon — already partially woven on Frame 0 */}
        <div
          style={{
            scale: interpolate(logoSpring, [0, 1], [0.88, 1]),
            marginBottom: 34,
          }}
        >
          <LoomaMark size={136} animateDraw startFrame={0} initialProgress={0.42} />
        </div>

        {/* Brand name + version pill */}
        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: 18,
            opacity: lockupOp,
            translate: `0px ${lockupY}px`,
            marginBottom: 28,
          }}
        >
          <span
            style={{
              fontSize: 48,
              fontWeight: 700,
              letterSpacing: "-0.02em",
              color: COLORS.fg,
            }}
          >
            Looma
          </span>
          <EyebrowPill
            dotColor={COLORS.green}
            text="v0.5.0 · Android 9.0+"
            style={{ padding: "8px 18px", fontSize: 20 }}
          />
        </div>

        {/* Hero headline */}
        <h1
          style={{
            margin: 0,
            fontSize: 98,
            fontWeight: 700,
            lineHeight: 1.12,
            letterSpacing: "-0.03em",
            textAlign: "center",
            color: COLORS.fg,
            opacity: titleOp,
            translate: `0px ${titleY}px`,
            textShadow: "0 20px 60px rgba(0,0,0,0.5)",
          }}
        >
          你的笔记，只属于本地。
        </h1>

        {/* Clean supporting tagline */}
        <p
          style={{
            margin: "30px 0 0",
            fontSize: 30,
            fontWeight: 400,
            lineHeight: 1.45,
            color: COLORS.fgMuted,
            textAlign: "center",
            opacity: subOp,
            translate: `0px ${subY}px`,
          }}
        >
          纯文本 Markdown 知识库 · 端侧语义检索 · Google ADK 2.2.0 助手
        </p>

        {/* Bottom capability pills — all 4 crisp and settled by frame 63 (2.1s) */}
        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: 18,
            marginTop: 58,
          }}
        >
          {PILL_ITEMS.map((item, idx) => {
            const delay = 30 + idx * 6;
            const op = interpolate(frame, [delay, delay + 14], [0, 1], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
            });
            const ty = interpolate(frame, [delay, delay + 16], [14, 0], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
              easing: Easing.bezier(0.16, 1, 0.3, 1),
            });
            return (
              <div
                key={item.label}
                style={{
                  display: "inline-flex",
                  alignItems: "center",
                  gap: 10,
                  padding: "12px 22px",
                  borderRadius: 999,
                  backgroundColor: "rgba(18, 20, 28, 0.78)",
                  border: `1px solid ${COLORS.border}`,
                  fontSize: 21,
                  color: "rgba(244, 246, 250, 0.90)",
                  opacity: op,
                  translate: `0px ${ty}px`,
                }}
              >
                <span
                  style={{
                    width: 8,
                    height: 8,
                    borderRadius: "50%",
                    backgroundColor: item.color,
                  }}
                />
                {item.label}
              </div>
            );
          })}
        </div>
      </div>
    </SceneBackdrop>
  );
};
