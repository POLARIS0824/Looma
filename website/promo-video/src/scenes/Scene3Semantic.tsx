import React from "react";
import { Easing, Img, interpolate, spring, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import { EyebrowPill, GlassCard } from "../components/GlassBadge";
import { PhoneFrame } from "../components/PhoneFrame";
import { SceneBackdrop } from "../components/SceneBackdrop";
import { COLORS, FONTS, SAFE, VIDEO } from "../theme";

export const Scene3Semantic: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();

  // Zero-ghost transition dip: clear out by dur-5, enter after local frame 5
  const enterOp = interpolate(frame, [5, 14], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const exitOp = interpolate(
    frame,
    [VIDEO.scenes.semantic - 11, VIDEO.scenes.semantic - 5],
    [1, 0],
    { extrapolateLeft: "clamp", extrapolateRight: "clamp" },
  );
  const exitY = interpolate(
    frame,
    [VIDEO.scenes.semantic - 10, VIDEO.scenes.semantic],
    [0, -18],
    { extrapolateLeft: "clamp", extrapolateRight: "clamp" },
  );

  const phoneSpring = spring({
    frame: Math.max(0, frame - 2),
    fps,
    config: { damping: 20, stiffness: 120, mass: 0.95 },
  });
  const phoneFloat = Math.sin(frame / 52) * 5;
  const phoneTilt = interpolate(frame, [0, VIDEO.scenes.semantic], [2.4, 0.8], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });

  const headerOp = interpolate(frame, [2, 18], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const headerY = interpolate(frame, [2, 22], [20, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  // Beat A (0..162f): Keyword 0 hits vs Cross-lingual Semantic #1
  // Beat B (162..345f): RaTeX cosine formula & Weave link insertion
  const beatAOp = interpolate(frame, [14, 30, 152, 164], [0, 1, 1, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const beatAY = interpolate(frame, [14, 32], [20, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  const beatBOp = interpolate(frame, [162, 178], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const beatBY = interpolate(frame, [162, 180], [22, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  const subAOp = interpolate(frame, [2, 18, 152, 164], [0, 1, 1, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const subBOp = interpolate(frame, [162, 178], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });

  const activeStep = frame >= 162 ? 1 : 0;

  return (
    <SceneBackdrop
      primaryGlow={COLORS.yellow}
      secondaryGlow={COLORS.blueBrand}
      glowX={28}
      glowY={52}
      secondaryX={80}
      secondaryY={26}
      intensity={1.0}
    >
      <div
        style={{
          position: "absolute",
          inset: 0,
          padding: `${SAFE.y}px ${SAFE.x}px`,
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          gap: 60,
          fontFamily: FONTS.sans,
          boxSizing: "border-box",
          opacity: enterOp * exitOp,
          translate: `0px ${exitY}px`,
        }}
      >
        {/* Left hero phone column */}
        <div
          style={{
            width: 500,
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
              translate: `0px ${interpolate(phoneSpring, [0, 1], [44, 0]) + phoneFloat}px`,
              scale: interpolate(phoneSpring, [0, 1], [0.95, 1]),
            }}
          >
            <PhoneFrame
              width={408}
              videoSrc="assets/videos/02-semantic-weave.mp4"
              accentGlow="rgba(254, 201, 17, 0.28)"
              tiltDeg={phoneTilt}
            />
          </div>
        </div>

        {/* Right editorial contrast + Weave panel */}
        <div
          style={{
            flex: 1,
            minWidth: 0,
            display: "flex",
            flexDirection: "column",
            gap: 28,
            height: "100%",
            justifyContent: "center",
          }}
        >
          {/* Header with synced dynamic subtitle */}
          <div
            style={{
              opacity: headerOp,
              translate: `0px ${headerY}px`,
              display: "flex",
              flexDirection: "column",
              gap: 18,
            }}
          >
            <EyebrowPill
              dotColor={COLORS.yellow}
              text="02 · 跨语言语义检索与 Weave 织链"
            />
            <h2
              style={{
                margin: 0,
                fontSize: 64,
                fontWeight: 700,
                lineHeight: 1.15,
                letterSpacing: "-0.025em",
                color: COLORS.fg,
              }}
            >
              字面搜不到？
              <br />
              离线也能按意思直达答案
            </h2>

            {/* Synced Beat A / Beat B subtitle */}
            <div style={{ position: "relative", height: 40 }}>
              <p
                style={{
                  position: "absolute",
                  inset: 0,
                  margin: 0,
                  fontSize: 25,
                  color: COLORS.fgMuted,
                  lineHeight: 1.48,
                  opacity: subAOp,
                  whiteSpace: "nowrap",
                }}
              >
                英文搜索 “drink to make at home”，端侧模型直接把《冷萃咖啡.md》排在首位。
              </p>
              <p
                style={{
                  position: "absolute",
                  inset: 0,
                  margin: 0,
                  fontSize: 25,
                  color: COLORS.fgMuted,
                  lineHeight: 1.48,
                  opacity: subBOp,
                  whiteSpace: "nowrap",
                }}
              >
                融合语义与关键词信号，一键预览目标段落并插入 [[双链]]。
              </p>
            </div>
          </div>

          {/* Dynamic central stage: crisp portrait previews, zero dev filenames */}
          <div style={{ position: "relative", height: 432 }}>
            {/* Beat A: Keyword 0 vs Semantic #1 */}
            <div
              style={{
                position: "absolute",
                inset: 0,
                display: "flex",
                gap: 24,
                opacity: beatAOp,
                translate: `0px ${beatAY}px`,
              }}
            >
              {/* Keyword 0 hits card */}
              <GlassCard
                accentColor="rgba(250, 68, 56, 0.40)"
                style={{
                  flex: 1,
                  minWidth: 0,
                  overflow: "hidden",
                  display: "flex",
                  flexDirection: "row",
                  alignItems: "stretch",
                  gap: 20,
                  padding: 18,
                }}
              >
                <div
                  style={{
                    position: "relative",
                    width: 192,
                    flexShrink: 0,
                    borderRadius: 16,
                    overflow: "hidden",
                    border: `1px solid ${COLORS.border}`,
                    backgroundColor: "#eef1f7",
                  }}
                >
                  <Img
                    src={staticFile("assets/screenshots/keyword-search.png")}
                    style={{
                      position: "absolute",
                      inset: 0,
                      width: "100%",
                      height: "100%",
                      objectFit: "cover",
                      objectPosition: "top center",
                    }}
                  />
                </div>
                <div
                  style={{
                    flex: 1,
                    minWidth: 0,
                    display: "flex",
                    flexDirection: "column",
                    justifyContent: "space-between",
                    padding: "12px 4px",
                  }}
                >
                  <div style={{ display: "flex", flexDirection: "column", gap: 14 }}>
                    <span
                      style={{
                        width: "fit-content",
                        padding: "6px 14px",
                        borderRadius: 999,
                        backgroundColor: "rgba(250, 68, 56, 0.18)",
                        color: COLORS.redSoft,
                        fontSize: 19,
                        fontWeight: 700,
                      }}
                    >
                      传统关键词 · 0 命中
                    </span>
                    <div style={{ fontSize: 30, fontWeight: 700, color: COLORS.fg, lineHeight: 1.22 }}>
                      No matching notes
                    </div>
                    <div style={{ fontSize: 20, color: COLORS.fgMuted, lineHeight: 1.52 }}>
                      英文词与中文正文无字面重合，关键词匹配返回空结果。
                    </div>
                  </div>
                  <div style={{ fontSize: 17, color: COLORS.fgSubtle, fontWeight: 700 }}>
                    精确子串检索
                  </div>
                </div>
              </GlassCard>

              {/* Semantic #1 card */}
              <GlassCard
                accentColor="rgba(25, 185, 78, 0.48)"
                style={{
                  flex: 1,
                  minWidth: 0,
                  overflow: "hidden",
                  display: "flex",
                  flexDirection: "row",
                  alignItems: "stretch",
                  gap: 20,
                  padding: 18,
                }}
              >
                <div
                  style={{
                    position: "relative",
                    width: 192,
                    flexShrink: 0,
                    borderRadius: 16,
                    overflow: "hidden",
                    border: `1px solid ${COLORS.border}`,
                    backgroundColor: "#eef1f7",
                  }}
                >
                  <Img
                    src={staticFile("assets/screenshots/semantic-search.png")}
                    style={{
                      position: "absolute",
                      inset: 0,
                      width: "100%",
                      height: "100%",
                      objectFit: "cover",
                      objectPosition: "top center",
                    }}
                  />
                </div>
                <div
                  style={{
                    flex: 1,
                    minWidth: 0,
                    display: "flex",
                    flexDirection: "column",
                    justifyContent: "space-between",
                    padding: "12px 4px",
                  }}
                >
                  <div style={{ display: "flex", flexDirection: "column", gap: 14 }}>
                    <span
                      style={{
                        width: "fit-content",
                        padding: "6px 14px",
                        borderRadius: 999,
                        backgroundColor: "rgba(25, 185, 78, 0.2)",
                        color: COLORS.greenBright,
                        fontSize: 19,
                        fontWeight: 700,
                      }}
                    >
                      端侧语义 · Rank #1
                    </span>
                    <div style={{ fontSize: 30, fontWeight: 700, color: COLORS.greenBright, lineHeight: 1.22 }}>
                      冷萃咖啡.md
                    </div>
                    <div style={{ fontSize: 20, color: COLORS.fgMuted, lineHeight: 1.52 }}>
                      EmbeddingGemma 2 纯 CPU 向量跨语言直达目标笔记。
                    </div>
                  </div>
                  <div style={{ fontSize: 17, color: COLORS.greenBright, fontWeight: 700 }}>
                    端侧离线向量推理
                  </div>
                </div>
              </GlassCard>
            </div>

            {/* Beat B: True RaTeX Cosine Fraction & Portrait Weave Card */}
            <div
              style={{
                position: "absolute",
                inset: 0,
                display: "flex",
                gap: 24,
                opacity: beatBOp,
                translate: `0px ${beatBY}px`,
              }}
            >
              <GlassCard
                accentColor="rgba(254, 201, 17, 0.40)"
                style={{
                  flex: 1.0,
                  minWidth: 0,
                  display: "flex",
                  flexDirection: "column",
                  justifyContent: "space-between",
                  padding: "28px 30px",
                }}
              >
                <div style={{ display: "flex", flexDirection: "column", gap: 18 }}>
                  <div style={{ fontSize: 21, fontWeight: 700, color: COLORS.yellowBright }}>
                    RaTeX 数学排版 + 余弦相似度
                  </div>
                  <div
                    style={{
                      display: "flex",
                      alignItems: "center",
                      justifyContent: "center",
                      gap: 20,
                      padding: "28px 20px",
                      borderRadius: 18,
                      backgroundColor: "rgba(255,255,255,0.04)",
                      border: `1px solid ${COLORS.border}`,
                      fontFamily: FONTS.mono,
                      color: COLORS.fg,
                    }}
                  >
                    <span style={{ fontSize: 38, fontWeight: 700 }}>cos(θ) =</span>
                    <div
                      style={{
                        display: "flex",
                        flexDirection: "column",
                        alignItems: "center",
                        gap: 8,
                      }}
                    >
                      <span style={{ fontSize: 36, fontWeight: 700, padding: "0 14px" }}>
                        q · p
                      </span>
                      <div
                        style={{
                          width: "100%",
                          height: 3,
                          borderRadius: 99,
                          backgroundColor: COLORS.yellowBright,
                        }}
                      />
                      <span style={{ fontSize: 32, color: "rgba(244,246,250,0.9)" }}>
                        ‖q‖ · ‖p‖
                      </span>
                    </div>
                  </div>
                </div>
                <div style={{ display: "flex", flexDirection: "column", gap: 10 }}>
                  <div style={{ fontSize: 25, fontWeight: 700, color: COLORS.fg }}>
                    768 维单位向量 · 纯 CPU 推理
                  </div>
                  <div style={{ fontSize: 20, color: COLORS.fgMuted, lineHeight: 1.48 }}>
                    EmbeddingGemma 2（约 157 MiB / 165 MB），独立 PassageVectorStore 增量重算。
                  </div>
                </div>
              </GlassCard>

              <GlassCard
                accentColor="rgba(66, 133, 244, 0.44)"
                style={{
                  flex: 1.0,
                  minWidth: 0,
                  overflow: "hidden",
                  display: "flex",
                  flexDirection: "row",
                  alignItems: "stretch",
                  gap: 20,
                  padding: 18,
                }}
              >
                <div
                  style={{
                    position: "relative",
                    width: 196,
                    flexShrink: 0,
                    borderRadius: 16,
                    overflow: "hidden",
                    border: `1px solid ${COLORS.border}`,
                    backgroundColor: "#eef1f7",
                  }}
                >
                  <Img
                    src={staticFile("assets/screenshots/weave.png")}
                    style={{
                      position: "absolute",
                      inset: 0,
                      width: "100%",
                      height: "100%",
                      objectFit: "cover",
                      objectPosition: "top center",
                    }}
                  />
                </div>
                <div
                  style={{
                    flex: 1,
                    minWidth: 0,
                    display: "flex",
                    flexDirection: "column",
                    justifyContent: "space-between",
                    padding: "12px 4px",
                  }}
                >
                  <div style={{ display: "flex", flexDirection: "column", gap: 14 }}>
                    <span
                      style={{
                        width: "fit-content",
                        padding: "6px 14px",
                        borderRadius: 999,
                        backgroundColor: "rgba(66, 133, 244, 0.2)",
                        color: COLORS.blueBright,
                        fontSize: 19,
                        fontWeight: 700,
                      }}
                    >
                      Weave 智能织链
                    </span>
                    <div style={{ fontSize: 28, fontWeight: 700, color: COLORS.fg, lineHeight: 1.25 }}>
                      先预览目标段落，
                      <br />
                      再插入 [[双链]]
                    </div>
                    <div style={{ fontSize: 20, color: COLORS.fgMuted, lineHeight: 1.52 }}>
                      融合语义与关键词信号，发现尚未建立链接的相关笔记。
                    </div>
                  </div>
                  <div style={{ fontSize: 17, color: COLORS.blueBright, fontWeight: 700 }}>
                    混合信号推荐 · 零云端上传
                  </div>
                </div>
              </GlassCard>
            </div>
          </div>

          {/* Bottom step indicator + spec strip (unified 157 MiB / 165 MB) */}
          <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
            <div style={{ display: "flex", gap: 14 }}>
              {["LiteRT-LM 0.19.1", "纯 CPU · 768 维", "157 MiB (165 MB) · 离线"].map((tag) => (
                <span
                  key={tag}
                  style={{
                    padding: "9px 18px",
                    borderRadius: 999,
                    backgroundColor: COLORS.bgChip,
                    border: `1px solid ${COLORS.border}`,
                    fontSize: 19,
                    color: COLORS.fgMuted,
                  }}
                >
                  {tag}
                </span>
              ))}
            </div>
            <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
              {[0, 1].map((dot) => (
                <div
                  key={dot}
                  style={{
                    width: activeStep === dot ? 34 : 10,
                    height: 10,
                    borderRadius: 99,
                    backgroundColor:
                      activeStep === dot ? COLORS.yellow : "rgba(255,255,255,0.22)",
                  }}
                />
              ))}
            </div>
          </div>
        </div>
      </div>
    </SceneBackdrop>
  );
};
