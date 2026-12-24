import React from "react";
import { Easing, Img, interpolate, spring, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import { EyebrowPill, GlassCard } from "../components/GlassBadge";
import { PhoneFrame } from "../components/PhoneFrame";
import { SceneBackdrop } from "../components/SceneBackdrop";
import { COLORS, FONTS, SAFE, VIDEO } from "../theme";

const TRACE_STEPS = [
  {
    step: "01",
    tool: "load_skill",
    title: "加载自定义技能 defense-brief",
    desc: ".looma/skills/defense-brief/SKILL.md",
    atFrame: 20,
    color: COLORS.purpleBright,
  },
  {
    step: "02",
    tool: "search_notes",
    title: "检索口令校验码",
    desc: "精准命中 LOOMA-DEFENSE-050",
    atFrame: 88,
    color: COLORS.blueBright,
  },
  {
    step: "03",
    tool: "read_note × 15",
    title: "交叉阅读多篇核心笔记",
    desc: "架构总览 · 安全写入 · R2 同步 · 复盘",
    atFrame: 148,
    color: COLORS.yellowBright,
  },
  {
    step: "04",
    tool: "stream output",
    title: "生成可引用答辩简报",
    desc: "3 条要点 + 相对路径引用，无写入权限",
    atFrame: 204,
    color: COLORS.greenBright,
  },
];

export const Scene4Agent: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();

  // Zero-ghost transition dip: clear out by dur-5, enter after local frame 5
  const enterOp = interpolate(frame, [5, 14], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const exitOp = interpolate(
    frame,
    [VIDEO.scenes.agent - 11, VIDEO.scenes.agent - 5],
    [1, 0],
    { extrapolateLeft: "clamp", extrapolateRight: "clamp" },
  );
  const exitY = interpolate(
    frame,
    [VIDEO.scenes.agent - 10, VIDEO.scenes.agent],
    [0, -18],
    { extrapolateLeft: "clamp", extrapolateRight: "clamp" },
  );

  const phoneSpring = spring({
    frame: Math.max(0, frame - 2),
    fps,
    config: { damping: 20, stiffness: 120, mass: 0.95 },
  });
  const phoneFloat = Math.sin(frame / 54) * 5;
  const phoneTilt = interpolate(frame, [0, VIDEO.scenes.agent], [-2.0, -0.5], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });

  const headerY = interpolate(frame, [3, 22], [20, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  const cardTopOp = interpolate(frame, [34, 52], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const cardBotOp = interpolate(frame, [50, 68], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });

  return (
    <SceneBackdrop
      primaryGlow={COLORS.purple}
      secondaryGlow={COLORS.green}
      glowX={24}
      glowY={44}
      secondaryX={84}
      secondaryY={72}
      intensity={1.08}
    >
      <div
        style={{
          position: "absolute",
          inset: 0,
          padding: `${SAFE.y}px ${SAFE.x}px`,
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          gap: 54,
          fontFamily: FONTS.sans,
          boxSizing: "border-box",
          overflow: "hidden",
          opacity: enterOp * exitOp,
          translate: `0px ${exitY}px`,
        }}
      >
        {/* Left hero device playing ADK agent recording */}
        <div
          style={{
            width: 468,
            flexShrink: 0,
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            height: "100%",
          }}
        >
          <div
            style={{
              translate: `0px ${interpolate(phoneSpring, [0, 1], [40, 0]) + phoneFloat}px`,
              scale: interpolate(phoneSpring, [0, 1], [0.95, 1]),
            }}
          >
            <PhoneFrame
              width={404}
              videoSrc="assets/videos/03-adk-agent.mp4"
              accentGlow="rgba(126, 87, 194, 0.36)"
              tiltDeg={phoneTilt}
            />
          </div>
        </div>

        {/* Right dashboard */}
        <div
          style={{
            flex: 1,
            minWidth: 0,
            display: "flex",
            flexDirection: "column",
            gap: 26,
            height: "100%",
            justifyContent: "center",
          }}
        >
          <div
            style={{
              translate: `0px ${headerY}px`,
              display: "flex",
              flexDirection: "column",
              gap: 18,
            }}
          >
            <EyebrowPill
              dotColor={COLORS.purpleBright}
              text="03 · Google ADK 2.2.0 端云智能助手"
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
              19 次只读工具调用，
              <br />
              端侧 Gemma 4 与云端自由切换
            </h2>
          </div>

          <div
            style={{
              display: "flex",
              gap: 22,
              height: 492,
              minHeight: 0,
              overflow: "hidden",
            }}
          >
            {/* Trace timeline */}
            <GlassCard
              style={{
                flex: 1.16,
                minWidth: 0,
                height: "100%",
                display: "flex",
                flexDirection: "column",
                justifyContent: "space-between",
                padding: "22px 24px",
                overflow: "hidden",
              }}
            >
              <div
                style={{
                  display: "flex",
                  alignItems: "center",
                  justifyContent: "space-between",
                  paddingBottom: 14,
                  borderBottom: `1px solid ${COLORS.border}`,
                  flexShrink: 0,
                }}
              >
                <span style={{ fontSize: 21, fontWeight: 700, color: COLORS.fg }}>
                  真机调用链回放
                </span>
                <span
                  style={{
                    fontFamily: FONTS.mono,
                    fontSize: 16,
                    fontWeight: 700,
                    padding: "4px 12px",
                    borderRadius: 999,
                    backgroundColor: "rgba(126, 87, 194, 0.22)",
                    color: COLORS.purpleBright,
                  }}
                >
                  LOOMA-DEFENSE-050
                </span>
              </div>

              <div
                style={{
                  display: "flex",
                  flexDirection: "column",
                  gap: 14,
                  flex: 1,
                  justifyContent: "center",
                  minHeight: 0,
                }}
              >
                {TRACE_STEPS.map((item) => {
                  const op = interpolate(frame, [item.atFrame, item.atFrame + 16], [0.56, 1], {
                    extrapolateLeft: "clamp",
                    extrapolateRight: "clamp",
                  });
                  const active = frame >= item.atFrame;
                  const slideX = interpolate(frame, [item.atFrame, item.atFrame + 18], [10, 0], {
                    extrapolateLeft: "clamp",
                    extrapolateRight: "clamp",
                    easing: Easing.bezier(0.16, 1, 0.3, 1),
                  });
                  return (
                    <div
                      key={item.step}
                      style={{
                        display: "flex",
                        alignItems: "flex-start",
                        gap: 14,
                        padding: "13px 15px",
                        borderRadius: 16,
                        backgroundColor: active
                          ? "rgba(255,255,255,0.065)"
                          : "rgba(255,255,255,0.025)",
                        border: `1px solid ${
                          active ? "rgba(255,255,255,0.18)" : "rgba(255,255,255,0.07)"
                        }`,
                        opacity: op,
                        translate: `${slideX}px 0px`,
                      }}
                    >
                      <span
                        style={{
                          width: 34,
                          height: 34,
                          borderRadius: 10,
                          backgroundColor: active ? item.color : "rgba(255,255,255,0.22)",
                          color: "#0a0b0d",
                          display: "flex",
                          alignItems: "center",
                          justifyContent: "center",
                          fontSize: 16,
                          fontWeight: 700,
                          flexShrink: 0,
                          marginTop: 2,
                        }}
                      >
                        {item.step}
                      </span>
                      <div style={{ display: "flex", flexDirection: "column", gap: 4, minWidth: 0 }}>
                        <div style={{ display: "flex", alignItems: "center", gap: 10, flexWrap: "nowrap" }}>
                          <span
                            style={{
                              fontFamily: FONTS.mono,
                              fontSize: 17,
                              fontWeight: 700,
                              color: item.color,
                              whiteSpace: "nowrap",
                            }}
                          >
                            {item.tool}
                          </span>
                          <span
                            style={{
                              fontSize: 19,
                              fontWeight: 700,
                              color: COLORS.fg,
                              whiteSpace: "nowrap",
                            }}
                          >
                            {item.title}
                          </span>
                        </div>
                        <span style={{ fontSize: 17, color: COLORS.fgMuted }}>{item.desc}</span>
                      </div>
                    </div>
                  );
                })}
              </div>
            </GlassCard>

            {/* Right companion verified screenshots — top center, zero filenames */}
            <div
              style={{
                flex: 0.96,
                minWidth: 0,
                height: "100%",
                display: "flex",
                flexDirection: "column",
                gap: 18,
                overflow: "hidden",
              }}
            >
              {/* Skills card */}
              <GlassCard
                style={{
                  flex: 1,
                  minHeight: 0,
                  overflow: "hidden",
                  padding: 16,
                  display: "flex",
                  flexDirection: "row",
                  alignItems: "stretch",
                  gap: 16,
                  opacity: cardTopOp,
                  translate: `0px ${interpolate(cardTopOp, [0, 1], [16, 0])}px`,
                }}
              >
                <div
                  style={{
                    position: "relative",
                    width: 148,
                    flexShrink: 0,
                    borderRadius: 14,
                    overflow: "hidden",
                    border: `1px solid ${COLORS.border}`,
                    backgroundColor: "#eef1f7",
                  }}
                >
                  <Img
                    src={staticFile("assets/screenshots/skills.png")}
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
                    padding: "8px 2px",
                  }}
                >
                  <div style={{ display: "flex", flexDirection: "column", gap: 9 }}>
                    <span
                      style={{
                        width: "fit-content",
                        fontSize: 16,
                        fontWeight: 700,
                        color: COLORS.purpleBright,
                        padding: "4px 10px",
                        borderRadius: 999,
                        backgroundColor: "rgba(126, 87, 194, 0.2)",
                      }}
                    >
                      内置 3 + 库内 2
                    </span>
                    <div style={{ fontSize: 22, fontWeight: 700, color: COLORS.fg, lineHeight: 1.25 }}>
                      SkillToolset 技能管理
                    </div>
                    <div style={{ fontSize: 17, color: COLORS.fgMuted, lineHeight: 1.48 }}>
                      按需开关内置与自定义 SKILL.md 流程。
                    </div>
                  </div>
                  <div style={{ fontSize: 15, color: COLORS.purpleBright, fontWeight: 700 }}>
                    内置 + .looma/skills/
                  </div>
                </div>
              </GlassCard>

              {/* Local models card */}
              <GlassCard
                style={{
                  flex: 1,
                  minHeight: 0,
                  overflow: "hidden",
                  padding: 16,
                  display: "flex",
                  flexDirection: "row",
                  alignItems: "stretch",
                  gap: 16,
                  opacity: cardBotOp,
                  translate: `0px ${interpolate(cardBotOp, [0, 1], [16, 0])}px`,
                }}
              >
                <div
                  style={{
                    position: "relative",
                    width: 148,
                    flexShrink: 0,
                    borderRadius: 14,
                    overflow: "hidden",
                    border: `1px solid ${COLORS.border}`,
                    backgroundColor: "#eef1f7",
                  }}
                >
                  <Img
                    src={staticFile("assets/screenshots/local-models.png")}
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
                    padding: "8px 2px",
                  }}
                >
                  <div style={{ display: "flex", flexDirection: "column", gap: 9 }}>
                    <span
                      style={{
                        width: "fit-content",
                        fontSize: 16,
                        fontWeight: 700,
                        color: COLORS.greenBright,
                        padding: "4px 10px",
                        borderRadius: 999,
                        backgroundColor: "rgba(25, 185, 78, 0.2)",
                      }}
                    >
                      E2B · E4B · SAF
                    </span>
                    <div style={{ fontSize: 22, fontWeight: 700, color: COLORS.fg, lineHeight: 1.25 }}>
                      Gemma 4 本地与云端
                    </div>
                    <div style={{ fontSize: 17, color: COLORS.fgMuted, lineHeight: 1.48 }}>
                      支持导入 .litertlm 或接入 OpenAI / Anthropic / Gemini。
                    </div>
                  </div>
                  <div style={{ fontSize: 15, color: COLORS.greenBright, fontWeight: 700 }}>
                    LiteRT-LM 端侧推理
                  </div>
                </div>
              </GlassCard>
            </div>
          </div>

          {/* Security & memory chips */}
          <div style={{ display: "flex", gap: 12, flexWrap: "nowrap" }}>
            {[
              { text: "纯只读工具边界 · 默认不改写原文件", dot: COLORS.green },
              { text: "Keystore AES-256-GCM 密钥隔离", dot: COLORS.blueBrand },
              { text: "Room 分库 + AppSearch 记忆", dot: COLORS.purpleBright },
            ].map((chip) => (
              <div
                key={chip.text}
                style={{
                  display: "inline-flex",
                  alignItems: "center",
                  gap: 9,
                  padding: "9px 16px",
                  borderRadius: 999,
                  backgroundColor: COLORS.bgChip,
                  border: `1px solid ${COLORS.border}`,
                  fontSize: 17,
                  color: "rgba(244,246,250,0.90)",
                  whiteSpace: "nowrap",
                }}
              >
                <span
                  style={{
                    width: 8,
                    height: 8,
                    borderRadius: "50%",
                    backgroundColor: chip.dot,
                    flexShrink: 0,
                  }}
                />
                {chip.text}
              </div>
            ))}
          </div>
        </div>
      </div>
    </SceneBackdrop>
  );
};
