import React from "react";
import { AbsoluteFill, interpolate, useCurrentFrame } from "remotion";
import { COLORS } from "../theme";

interface SceneBackdropProps {
  primaryGlow: string;
  secondaryGlow: string;
  glowX?: number;
  glowY?: number;
  secondaryX?: number;
  secondaryY?: number;
  showGrid?: boolean;
  intensity?: number;
  children: React.ReactNode;
}

export const SceneBackdrop: React.FC<SceneBackdropProps> = ({
  primaryGlow,
  secondaryGlow,
  glowX = 72,
  glowY = 48,
  secondaryX = 18,
  secondaryY = 24,
  showGrid = true,
  intensity = 1,
  children,
}) => {
  const frame = useCurrentFrame();
  const driftX = Math.sin(frame / 75) * 2.2;
  const driftY = Math.cos(frame / 90) * 1.8;
  const breathe = interpolate(Math.sin(frame / 60), [-1, 1], [0.88, 1.08]);

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.bg,
        overflow: "hidden",
      }}
    >
      {/* Atmospheric primary glow */}
      <div
        style={{
          position: "absolute",
          inset: -120,
          background: `radial-gradient(680px 560px at ${glowX + driftX}% ${glowY + driftY}%, ${primaryGlow}, transparent 70%)`,
          opacity: 0.24 * breathe * intensity,
          pointerEvents: "none",
        }}
      />

      {/* Atmospheric secondary glow */}
      <div
        style={{
          position: "absolute",
          inset: -120,
          background: `radial-gradient(620px 520px at ${secondaryX - driftX * 0.8}% ${secondaryY - driftY * 0.8}%, ${secondaryGlow}, transparent 72%)`,
          opacity: 0.16 * intensity,
          pointerEvents: "none",
        }}
      />

      {/* Precision editorial dot lattice */}
      {showGrid ? (
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundImage:
              "radial-gradient(rgba(255,255,255,0.085) 1.25px, transparent 1.25px)",
            backgroundSize: "40px 40px",
            maskImage:
              "radial-gradient(ellipse 84% 78% at 50% 50%, rgba(0,0,0,0.85) 20%, rgba(0,0,0,0.08) 100%)",
            WebkitMaskImage:
              "radial-gradient(ellipse 84% 78% at 50% 50%, rgba(0,0,0,0.85) 20%, rgba(0,0,0,0.08) 100%)",
            opacity: 0.72,
            pointerEvents: "none",
          }}
        />
      ) : null}

      {/* Subtle architectural hairline accents */}
      <div
        style={{
          position: "absolute",
          top: 0,
          left: 0,
          right: 0,
          height: 1,
          background:
            "linear-gradient(90deg, transparent 5%, rgba(255,255,255,0.12) 30%, rgba(255,255,255,0.12) 70%, transparent 95%)",
          pointerEvents: "none",
        }}
      />

      {/* Subtle edge vignette */}
      <div
        style={{
          position: "absolute",
          inset: 0,
          background:
            "radial-gradient(ellipse 92% 88% at 50% 50%, transparent 55%, rgba(4,5,7,0.68) 100%)",
          pointerEvents: "none",
        }}
      />

      {children}
    </AbsoluteFill>
  );
};
