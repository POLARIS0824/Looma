import React from "react";
import { Easing, interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { EyebrowPill, GlassCard } from "../components/GlassBadge";
import { PhoneFrame } from "../components/PhoneFrame";
import { SceneBackdrop } from "../components/SceneBackdrop";
import { COLORS, FONTS, SAFE, VIDEO } from "../theme";

const FEATURES = [
  {
    accent: COLORS.blueBrand,
    title: "纯文本 UTF-8 .md 真源",
    desc: "兼容桌面端 Obsidian，支持 YAML、表格、任务与 [[双链]]",
  },
  {
    accent: COLORS.green,
    title: "三层 Safe Writes 写入防护",
    desc: "路径级 Mutex · SHA-256 修订校验 · 崩溃可续跑 Journal",
  },
  {
    accent: COLORS.yellow,
    title: "verifyFeatureBoundaries 架构门禁",
    desc: "251 个 Kotlin 文件严格分层，core/markdown 零 Android 依赖",
  },
];

export const Scene2Vault: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();

  const enterOp = interpolate(frame, [5, 14], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const exitOp = interpolate(
    frame,
    [VIDEO.scenes.vault - 11, VIDEO.scenes.vault - 5],
    [1, 0],
    { extrapolateLeft: "clamp", extrapolateRight: "clamp" },
  );
  const exitX = interpolate(
    frame,
    [VIDEO.scenes.vault - 10, VIDEO.scenes.vault],
    [0, -24],
    { extrapolateLeft: "clamp", extrapolateRight: "clamp" },
  );

  const headerOp = interpolate(frame, [2, 18], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const headerY = interpolate(frame, [2, 22], [22, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  const phoneSpring = spring({
    frame: Math.max(0, frame - 3),
    fps,
    config: { damping: 20, stiffness: 120, mass: 0.95 },
  });
  const phoneFloat = Math.sin(frame / 48) * 5;
  const phoneTilt = interpolate(frame, [0, VIDEO.scenes.vault], [-3.0, -1.0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });

  const isSecondBeat = frame >= 152;
  const beatLabel = isSecondBeat ? "实录：Safe Writes 与反链" : "实录：分层表格与大纲跳转";
  const beatColor = isSecondBeat ? COLORS.green : COLORS.blueBright;

  return (
    <SceneBackdrop
      primaryGlow={COLORS.blueBrand}
      secondaryGlow={COLORS.teal}
      glowX={74}
      glowY={50}
      secondaryX={18}
      secondaryY={20}
    >
      <div
        style={{
          position: "absolute",
          inset: 0,
          padding: `${SAFE.y}px ${SAFE.x}px`,
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          gap: 64,
          fontFamily: FONTS.sans,
          boxSizing: "border-box",
          opacity: enterOp * exitOp,
          translate: `${exitX}px 0px`,
        }}
      >
        {/* Left editorial column */}
        <div
          style={{
            width: 840,
            display: "flex",
            flexDirection: "column",
            gap: 28,
          }}
        >
          <div
            style={{
              opacity: headerOp,
              translate: `0px ${headerY}px`,
              display: "flex",
              flexDirection: "column",
              gap: 22,
            }}
          >
            <EyebrowPill dotColor={COLORS.blueBrand} text="01 · 架构与离线掌控" />
            <h2
              style={{
                margin: 0,
                fontSize: 68,
                fontWeight: 700,
                lineHeight: 1.15,
                letterSpacing: "-0.025em",
                color: COLORS.fg,
              }}
            >
              纯文本真源，
              <br />
              安全掌控每一次落盘
            </h2>
            <p
              style={{
                margin: 0,
                fontSize: 26,
                lineHeight: 1.5,
                color: COLORS.fgMuted,
                maxWidth: 780,
              }}
            >
              通过 java.io.File 原地读写本地 Markdown 文件夹；索引与向量库物理隔离且随时可重建。
            </p>
          </div>

          <div style={{ display: "flex", flexDirection: "column", gap: 18, marginTop: 8 }}>
            {FEATURES.map((feat, idx) => {
              const start = 16 + idx * 11;
              const op = interpolate(frame, [start, start + 16], [0, 1], {
                extrapolateLeft: "clamp",
                extrapolateRight: "clamp",
              });
              const tx = interpolate(frame, [start, start + 20], [-22, 0], {
                extrapolateLeft: "clamp",
                extrapolateRight: "clamp",
                easing: Easing.bezier(0.16, 1, 0.3, 1),
              });
              return (
                <GlassCard
                  key={feat.title}
                  style={{
                    display: "flex",
                    alignItems: "center",
                    gap: 22,
                    padding: "20px 26px",
                    opacity: op,
                    translate: `${tx}px 0px`,
                  }}
                >
                  <div
                    style={{
                      width: 6,
                      height: 52,
                      borderRadius: 99,
                      backgroundColor: feat.accent,
                      flexShrink: 0,
                      boxShadow: `0 0 18px ${feat.accent}`,
                    }}
                  />
                  <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
                    <div
                      style={{
                        fontSize: 28,
                        fontWeight: 700,
                        color: COLORS.fg,
                        letterSpacing: "-0.01em",
                      }}
                    >
                      {feat.title}
                    </div>
                    <div style={{ fontSize: 21, color: COLORS.fgMuted }}>
                      {feat.desc}
                    </div>
                  </div>
                </GlassCard>
              );
            })}
          </div>

          <div
            style={{
              display: "inline-flex",
              alignItems: "center",
              gap: 12,
              marginTop: 4,
              opacity: interpolate(frame, [38, 54], [0, 1], {
                extrapolateLeft: "clamp",
                extrapolateRight: "clamp",
              }),
            }}
          >
            <span
              style={{
                display: "inline-flex",
                alignItems: "center",
                gap: 10,
                padding: "9px 18px",
                borderRadius: 999,
                backgroundColor: "rgba(255,255,255,0.06)",
                border: `1px solid ${COLORS.border}`,
                fontSize: 20,
                fontWeight: 700,
                color: beatColor,
              }}
            >
              <span
                style={{
                  width: 9,
                  height: 9,
                  borderRadius: "50%",
                  backgroundColor: beatColor,
                  boxShadow: `0 0 10px ${beatColor}`,
                }}
              />
              {beatLabel}
            </span>
          </div>
        </div>

        {/* Right hero device column */}
        <div
          style={{
            flex: 1,
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            height: "100%",
          }}
        >
          <div
            style={{
              opacity: interpolate(phoneSpring, [0, 0.45], [0, 1], {
                extrapolateLeft: "clamp",
                extrapolateRight: "clamp",
              }),
              translate: `0px ${interpolate(phoneSpring, [0, 1], [46, 0]) + phoneFloat}px`,
              scale: interpolate(phoneSpring, [0, 1], [0.95, 1]),
            }}
          >
            <PhoneFrame
              width={408}
              videoSrc="assets/videos/01-vault-safe-writes.mp4"
              accentGlow="rgba(37, 139, 253, 0.34)"
              tiltDeg={phoneTilt}
            />
          </div>
        </div>
      </div>
    </SceneBackdrop>
  );
};
