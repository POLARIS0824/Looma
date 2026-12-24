import React from "react";
import { Easing, interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { EyebrowPill, GlassCard } from "../components/GlassBadge";
import { PhoneFrame } from "../components/PhoneFrame";
import { SceneBackdrop } from "../components/SceneBackdrop";
import { COLORS, FONTS, SAFE, VIDEO } from "../theme";

interface KpiItem {
  target: number;
  decimals?: number;
  suffix?: string;
  color: string;
  label: string;
  sub: string;
}

const KPIS: KpiItem[] = [
  {
    target: 398,
    color: COLORS.greenBright,
    label: "活跃单元测试通过",
    sub: "60 套 · 0 失败 / 0 错误",
  },
  {
    target: 0,
    color: COLORS.greenBright,
    label: "Lint 错误 / 致命",
    sub: "lintDebug 自动化门禁",
  },
  {
    target: 37.93,
    decimals: 2,
    suffix: " MiB",
    color: COLORS.purpleBright,
    label: "Release APK 体积",
    sub: "arm64-v8a · R8 · Baseline Profile",
  },
  {
    target: 251,
    color: COLORS.blueBright,
    label: "Kotlin 源文件",
    sub: "2 Gradle 模块 · 双重门禁",
  },
];

export const Scene5SyncMetrics: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();

  const enterOp = interpolate(frame, [5, 14], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const exitOp = interpolate(
    frame,
    [VIDEO.scenes.sync - 11, VIDEO.scenes.sync - 5],
    [1, 0],
    { extrapolateLeft: "clamp", extrapolateRight: "clamp" },
  );

  const headerY = interpolate(frame, [2, 22], [20, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  const leftSpring = spring({
    frame: Math.max(0, frame - 8),
    fps,
    config: { damping: 18, stiffness: 108 },
  });
  const centerSpring = spring({
    frame: Math.max(0, frame - 2),
    fps,
    config: { damping: 18, stiffness: 112 },
  });
  const rightSpring = spring({
    frame: Math.max(0, frame - 14),
    fps,
    config: { damping: 18, stiffness: 108 },
  });

  const countProgress = interpolate(frame, [22, 80], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  return (
    <SceneBackdrop
      primaryGlow={COLORS.green}
      secondaryGlow={COLORS.blueBrand}
      glowX={34}
      glowY={60}
      secondaryX={82}
      secondaryY={30}
      intensity={1.0}
    >
      <div
        style={{
          position: "absolute",
          inset: 0,
          padding: `${SAFE.y}px ${SAFE.x}px`,
          display: "flex",
          flexDirection: "column",
          justifyContent: "space-between",
          fontFamily: FONTS.sans,
          boxSizing: "border-box",
          opacity: enterOp * exitOp,
        }}
      >
        {/* Top header */}
        <div
          style={{
            display: "flex",
            flexDirection: "column",
            gap: 16,
            translate: `0px ${headerY}px`,
          }}
        >
          <EyebrowPill
            dotColor={COLORS.green}
            text="04 · Cloudflare R2 / S3 同步与工程品质"
          />
          <h2
            style={{
              margin: 0,
              fontSize: 60,
              fontWeight: 700,
              lineHeight: 1.15,
              letterSpacing: "-0.025em",
              color: COLORS.fg,
            }}
          >
            无需账号的双向同步，经得起真机与门禁验证
          </h2>
        </div>

        {/* Lower split: 3-phone fan left + 2x2 verified KPI grid right */}
        <div
          style={{
            display: "flex",
            alignItems: "center",
            justifyContent: "space-between",
            gap: 48,
            flex: 1,
            marginTop: 18,
          }}
        >
          {/* Fanned 3-phone showcase of verified v0.5.0 screenshots */}
          <div
            style={{
              position: "relative",
              width: 930,
              height: 696,
              display: "flex",
              alignItems: "center",
              justifyContent: "center",
            }}
          >
            {/* Left back phone: sync-preview.png (center x ≈ 154) */}
            <div
              style={{
                position: "absolute",
                left: 20,
                top: 48,
                opacity: leftSpring,
                translate: `${interpolate(leftSpring, [0, 1], [-34, 0])}px ${Math.sin(frame / 55) * 4}px`,
                zIndex: 1,
              }}
            >
              <PhoneFrame
                width={268}
                imageSrc="assets/screenshots/sync-preview.png"
                accentGlow="rgba(66, 133, 244, 0.25)"
                tiltDeg={-5.8}
              />
            </div>

            {/* Right back phone: dark-read.png (center x ≈ 776) */}
            <div
              style={{
                position: "absolute",
                right: 20,
                top: 48,
                opacity: rightSpring,
                translate: `${interpolate(rightSpring, [0, 1], [34, 0])}px ${Math.cos(frame / 52) * 4}px`,
                zIndex: 1,
              }}
            >
              <PhoneFrame
                width={268}
                imageSrc="assets/screenshots/dark-read.png"
                accentGlow="rgba(126, 87, 194, 0.25)"
                tiltDeg={5.8}
              />
            </div>

            {/* Center hero phone: sync.png (center x = 465) */}
            <div
              style={{
                position: "relative",
                zIndex: 3,
                marginTop: -30,
                opacity: centerSpring,
                scale: interpolate(centerSpring, [0, 1], [0.92, 1]),
                translate: `0px ${Math.sin(frame / 46 + 1) * 5}px`,
              }}
            >
              <PhoneFrame
                width={296}
                imageSrc="assets/screenshots/sync.png"
                accentGlow="rgba(25, 185, 78, 0.36)"
                tiltDeg={0}
              />
            </div>

            {/* Caption pills precisely centered beneath each phone */}
            {[
              { label: "首次预览 · 零删除", color: COLORS.blueBright, cx: 154 },
              { label: "15 up · 0 conflicts", color: COLORS.greenBright, cx: 465 },
              { label: "深色模式 · RaTeX", color: COLORS.purpleBright, cx: 776 },
            ].map((cap) => (
              <div
                key={cap.label}
                style={{
                  position: "absolute",
                  bottom: 6,
                  left: cap.cx,
                  translate: "-50% 0px",
                  padding: "9px 20px",
                  borderRadius: 999,
                  backgroundColor: "rgba(12, 14, 20, 0.90)",
                  border: `1px solid ${COLORS.border}`,
                  fontSize: 19,
                  fontWeight: 700,
                  color: cap.color,
                  whiteSpace: "nowrap",
                  zIndex: 4,
                  boxShadow: "0 10px 24px -10px rgba(0,0,0,0.7)",
                }}
              >
                {cap.label}
              </div>
            ))}
          </div>

          {/* Right verified KPI grid */}
          <div
            style={{
              width: 730,
              display: "flex",
              flexDirection: "column",
              gap: 20,
            }}
          >
            <div
              style={{
                display: "grid",
                gridTemplateColumns: "1fr 1fr",
                gap: 20,
              }}
            >
              {KPIS.map((kpi, idx) => {
                const enterOpK = interpolate(frame, [14 + idx * 7, 30 + idx * 7], [0, 1], {
                  extrapolateLeft: "clamp",
                  extrapolateRight: "clamp",
                });
                const enterY = interpolate(frame, [14 + idx * 7, 34 + idx * 7], [20, 0], {
                  extrapolateLeft: "clamp",
                  extrapolateRight: "clamp",
                  easing: Easing.bezier(0.16, 1, 0.3, 1),
                });
                const currentVal = kpi.target * countProgress;
                const formatted =
                  kpi.decimals !== undefined
                    ? currentVal.toFixed(kpi.decimals)
                    : Math.round(currentVal).toString();
                return (
                  <GlassCard
                    key={kpi.label}
                    style={{
                      padding: "26px 26px",
                      display: "flex",
                      flexDirection: "column",
                      gap: 8,
                      opacity: enterOpK,
                      translate: `0px ${enterY}px`,
                    }}
                  >
                    <div
                      style={{
                        fontSize: kpi.suffix ? 56 : 70,
                        fontWeight: 700,
                        lineHeight: 1.05,
                        color: kpi.color,
                        fontVariantNumeric: "tabular-nums",
                        letterSpacing: "-0.02em",
                      }}
                    >
                      {formatted}
                      {kpi.suffix ? (
                        <span style={{ fontSize: 30, marginLeft: 4, color: COLORS.fgMuted }}>
                          {kpi.suffix}
                        </span>
                      ) : null}
                    </div>
                    <div style={{ fontSize: 23, fontWeight: 700, color: COLORS.fg, marginTop: 4 }}>
                      {kpi.label}
                    </div>
                    <div style={{ fontSize: 18, color: COLORS.fgSubtle }}>{kpi.sub}</div>
                  </GlassCard>
                );
              })}
            </div>

            {/* Verified device fixes callout */}
            <GlassCard
              style={{
                padding: "18px 24px",
                display: "flex",
                alignItems: "center",
                justifyContent: "space-between",
                gap: 16,
                opacity: interpolate(frame, [46, 64], [0, 1], {
                  extrapolateLeft: "clamp",
                  extrapolateRight: "clamp",
                }),
              }}
            >
              <div style={{ fontSize: 19, color: COLORS.fgMuted, lineHeight: 1.45 }}>
                <span style={{ color: COLORS.fg, fontWeight: 700 }}>真机闭环修复：</span>
                <span style={{ fontFamily: FONTS.mono, color: COLORS.greenBright }}>1e4724b</span>
                <span> R2 弱 ETag 删除 · </span>
                <span style={{ fontFamily: FONTS.mono, color: COLORS.yellowBright }}>0506731</span>
                <span> R8 SnakeYAML 解析</span>
              </div>
            </GlassCard>

            {/* Brightened footer caption for high legibility */}
            <div
              style={{
                fontSize: 19,
                color: COLORS.fgSubtle,
                paddingLeft: 4,
                opacity: interpolate(frame, [52, 70], [0, 1], {
                  extrapolateLeft: "clamp",
                  extrapolateRight: "clamp",
                }),
              }}
            >
              兼容 Obsidian Remotely Save（未加密） · 独立 Keystore AES-256-GCM 凭据加密
            </div>
          </div>
        </div>
      </div>
    </SceneBackdrop>
  );
};
