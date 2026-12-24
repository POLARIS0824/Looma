import React from "react";
import { Audio } from "@remotion/media";
import { TransitionSeries, linearTiming } from "@remotion/transitions";
import { fade } from "@remotion/transitions/fade";
import { AbsoluteFill, interpolate, staticFile, useCurrentFrame } from "remotion";
import { FontGate } from "./fonts";
import { Scene1Intro } from "./scenes/Scene1Intro";
import { Scene2Vault } from "./scenes/Scene2Vault";
import { Scene3Semantic } from "./scenes/Scene3Semantic";
import { Scene4Agent } from "./scenes/Scene4Agent";
import { Scene5SyncMetrics } from "./scenes/Scene5SyncMetrics";
import { Scene6Outro } from "./scenes/Scene6Outro";
import { COLORS, TOTAL_FRAMES, VIDEO } from "./theme";

const GlobalProgressRail: React.FC = () => {
  const frame = useCurrentFrame();
  const start = VIDEO.scenes.intro - VIDEO.transitionFrames; // 130
  const end = TOTAL_FRAMES - VIDEO.scenes.outro; // 1360

  const op = interpolate(frame, [start, start + 14, end - 12, end + 4], [0, 1, 1, 0], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });
  const pct = interpolate(frame, [start, end], [0, 100], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
  });

  // Smoothly blend accent color along the chapter arc
  const barBg =
    frame < 410
      ? `linear-gradient(90deg, ${COLORS.blueBrand}, ${COLORS.blueBright})`
      : frame < 745
        ? `linear-gradient(90deg, ${COLORS.blueBrand}, ${COLORS.yellow})`
        : frame < 1105
          ? `linear-gradient(90deg, ${COLORS.yellow}, ${COLORS.purpleBright})`
          : `linear-gradient(90deg, ${COLORS.purpleBright}, ${COLORS.greenBright})`;

  return (
    <div
      style={{
        position: "absolute",
        left: 0,
        right: 0,
        bottom: 0,
        height: 4,
        backgroundColor: "rgba(255,255,255,0.06)",
        opacity: op,
        pointerEvents: "none",
      }}
    >
      <div
        style={{
          height: "100%",
          width: `${pct}%`,
          background: barBg,
        }}
      />
    </div>
  );
};

export const LoomaPromo: React.FC = () => {
  const tr = linearTiming({ durationInFrames: VIDEO.transitionFrames });

  return (
    <FontGate>
      <AbsoluteFill style={{ backgroundColor: COLORS.bg }}>
        <Audio src={staticFile("assets/audio/ambient-bed.mp3")} volume={1} />

        <TransitionSeries>
          <TransitionSeries.Sequence
            name="01 Opening Hook"
            durationInFrames={VIDEO.scenes.intro}
          >
            <Scene1Intro />
          </TransitionSeries.Sequence>

          <TransitionSeries.Transition presentation={fade()} timing={tr} />

          <TransitionSeries.Sequence
            name="02 Vault & Safe Writes"
            durationInFrames={VIDEO.scenes.vault}
          >
            <Scene2Vault />
          </TransitionSeries.Sequence>

          <TransitionSeries.Transition presentation={fade()} timing={tr} />

          <TransitionSeries.Sequence
            name="03 Semantic Search & Weave"
            durationInFrames={VIDEO.scenes.semantic}
          >
            <Scene3Semantic />
          </TransitionSeries.Sequence>

          <TransitionSeries.Transition presentation={fade()} timing={tr} />

          <TransitionSeries.Sequence
            name="04 Google ADK 2.2.0 Agent"
            durationInFrames={VIDEO.scenes.agent}
          >
            <Scene4Agent />
          </TransitionSeries.Sequence>

          <TransitionSeries.Transition presentation={fade()} timing={tr} />

          <TransitionSeries.Sequence
            name="05 R2/S3 Sync & Engineering KPIs"
            durationInFrames={VIDEO.scenes.sync}
          >
            <Scene5SyncMetrics />
          </TransitionSeries.Sequence>

          <TransitionSeries.Transition presentation={fade()} timing={tr} />

          <TransitionSeries.Sequence
            name="06 Outro CTA"
            durationInFrames={VIDEO.scenes.outro}
          >
            <Scene6Outro />
          </TransitionSeries.Sequence>
        </TransitionSeries>

        <GlobalProgressRail />
      </AbsoluteFill>
    </FontGate>
  );
};
