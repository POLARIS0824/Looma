import React from "react";
import { Easing, interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { EyebrowPill } from "../components/GlassBadge";
import { LoomaMark } from "../components/LoomaMark";
import { SceneBackdrop } from "../components/SceneBackdrop";
import { COLORS, FONTS, VIDEO } from "../theme";

export const Scene6Outro: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();

  const logoSpring = spring({
    frame,
    fps,
    config: { damping: 16, stiffness: 108 },
  });

  const breathe = interpolate(Math.sin(frame / 26), [-1, 1], [0.97, 1.03]);

  const enterOp = interpolate(frame, [5, 14], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const fadeOut = interpolate(
    frame,
    [VIDEO.scenes.outro - 22, VIDEO.scenes.outro - 1],
    [1, 0],
    {
      extrapolateLeft: "clamp",
      extrapolateRight: "clamp",
    },
  );

  const lockupOp = interpolate(frame, [12, 30], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const lockupY = interpolate(frame, [12, 34], [20, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  const subOp = interpolate(frame, [26, 46], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });

  const footerOp = interpolate(frame, [38, 58], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });

  return (
    <SceneBackdrop
      primaryGlow={COLORS.blueBrand}
      secondaryGlow={COLORS.green}
      glowX={44}
      glowY={44}
      secondaryX={60}
      secondaryY={56}
      intensity={1.15}
    >
      <div
        style={{
          position: "absolute",
          left: "50%",
          top: "38%",
          width: 620,
          height: 620,
          marginLeft: -310,
          marginTop: -310,
          borderRadius: "50%",
          background:
            "conic-gradient(from 0deg, rgba(250,68,56,0.16), rgba(254,201,17,0.16), rgba(25,185,78,0.18), rgba(37,139,253,0.18), rgba(250,68,56,0.16))",
          filter: "blur(72px)",
          scale: breathe,
          opacity: fadeOut * 0.85,
          pointerEvents: "none",
        }}
      />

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
          opacity: enterOp * fadeOut,
        }}
      >
        <div
          style={{
            scale: interpolate(logoSpring, [0, 1], [0.82, 1]) * breathe,
            marginBottom: 34,
          }}
        >
          <LoomaMark size={140} animateDraw={false} />
        </div>

        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: 22,
            opacity: lockupOp,
            translate: `0px ${lockupY}px`,
            marginBottom: 24,
          }}
        >
          <span
            style={{
              fontSize: 88,
              fontWeight: 700,
              letterSpacing: "-0.03em",
              color: COLORS.fg,
              lineHeight: 1,
            }}
          >
            Looma
          </span>
          <EyebrowPill
            dotColor={COLORS.green}
            text="v0.5.0"
            style={{ fontSize: 24, padding: "10px 22px" }}
          />
        </div>

        <div
          style={{
            fontSize: 36,
            fontWeight: 400,
            color: "rgba(244, 246, 250, 0.88)",
            letterSpacing: "0.01em",
            textAlign: "center",
            opacity: subOp,
            marginBottom: 22,
          }}
        >
          你的长期知识，理应掌握在自己手中。
        </div>

        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: 20,
            fontSize: 22,
            color: COLORS.fgMuted,
            opacity: footerOp,
            marginBottom: 60,
          }}
        >
          <span>纯文本 Markdown</span>
          <span style={{ color: COLORS.fgSubtle }}>·</span>
          <span>EmbeddingGemma 2</span>
          <span style={{ color: COLORS.fgSubtle }}>·</span>
          <span>Google ADK 2.2.0</span>
          <span style={{ color: COLORS.fgSubtle }}>·</span>
          <span>Cloudflare R2 / S3</span>
        </div>

        <div
          style={{
            fontSize: 20,
            color: COLORS.fgSubtle,
            letterSpacing: "0.03em",
            opacity: footerOp,
          }}
        >
          GPLv3 开源 · Android 9.0+ · 华中科技大学软件工程课程项目
        </div>
      </div>
    </SceneBackdrop>
  );
};
