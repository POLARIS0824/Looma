import React from "react";
import { COLORS, FONTS } from "../theme";

interface EyebrowPillProps {
  dotColor?: string;
  text: string;
  style?: React.CSSProperties;
}

export const EyebrowPill: React.FC<EyebrowPillProps> = ({
  dotColor = COLORS.green,
  text,
  style,
}) => (
  <div
    style={{
      display: "inline-flex",
      alignItems: "center",
      gap: 12,
      padding: "10px 20px",
      borderRadius: 999,
      backgroundColor: "rgba(255, 255, 255, 0.055)",
      border: `1px solid ${COLORS.border}`,
      fontFamily: FONTS.sans,
      fontSize: 21,
      fontWeight: 700,
      letterSpacing: "0.04em",
      color: "rgba(244, 246, 250, 0.90)",
      width: "fit-content",
      ...style,
    }}
  >
    <span
      style={{
        width: 10,
        height: 10,
        borderRadius: "50%",
        backgroundColor: dotColor,
        boxShadow: `0 0 12px ${dotColor}`,
        flexShrink: 0,
      }}
    />
    <span>{text}</span>
  </div>
);

interface GlassCardProps {
  children: React.ReactNode;
  accentColor?: string;
  style?: React.CSSProperties;
}

export const GlassCard: React.FC<GlassCardProps> = ({
  children,
  accentColor,
  style,
}) => (
  <div
    style={{
      borderRadius: 24,
      backgroundColor: COLORS.bgCard,
      border: `1px solid ${accentColor ? accentColor : COLORS.border}`,
      boxShadow:
        "0 24px 50px -24px rgba(0,0,0,0.65), inset 0 1px 0 rgba(255,255,255,0.08)",
      backdropFilter: "blur(16px)",
      padding: "22px 26px",
      boxSizing: "border-box",
      ...style,
    }}
  >
    {children}
  </div>
);

interface ProgressRailProps {
  progress: number; // 0..1
  accentColor: string;
}

export const ProgressRail: React.FC<ProgressRailProps> = ({
  progress,
  accentColor,
}) => (
  <div
    style={{
      position: "absolute",
      left: 0,
      right: 0,
      bottom: 0,
      height: 4,
      backgroundColor: "rgba(255,255,255,0.06)",
    }}
  >
    <div
      style={{
        height: "100%",
        width: `${Math.max(0, Math.min(1, progress)) * 100}%`,
        background: `linear-gradient(90deg, ${COLORS.blueBrand}, ${accentColor})`,
      }}
    />
  </div>
);
