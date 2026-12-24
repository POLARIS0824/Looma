import React from "react";
import { Easing, interpolate, useCurrentFrame } from "remotion";

interface LoomaMarkProps {
  size?: number;
  animateDraw?: boolean;
  startFrame?: number;
  showPlate?: boolean;
  initialProgress?: number;
}

export const LoomaMark: React.FC<LoomaMarkProps> = ({
  size = 112,
  animateDraw = true,
  startFrame = 0,
  showPlate = true,
  initialProgress = 0,
}) => {
  const frame = useCurrentFrame();
  const local = frame - startFrame;

  const progress = (delay: number, len = 18) =>
    animateDraw
      ? interpolate(local, [delay, delay + len], [initialProgress, 1], {
          extrapolateLeft: "clamp",
          extrapolateRight: "clamp",
          easing: Easing.bezier(0.16, 1, 0.3, 1),
        })
      : 1;

  const pRed = progress(0, 14);
  const pGreen = progress(3, 14);
  const pBlue = progress(6, 14);
  const pYellow = progress(9, 14);
  const pOverlaps = animateDraw
    ? interpolate(local, [12, 24], [initialProgress * 0.45, 1], {
        extrapolateLeft: "clamp",
        extrapolateRight: "clamp",
      })
    : 1;
  const plateOpacity = animateDraw
    ? interpolate(local, [0, 12], [Math.max(0.75, initialProgress), 1], {
        extrapolateLeft: "clamp",
        extrapolateRight: "clamp",
      })
    : 1;

  const dashOffset = (p: number, len: number) => len * (1 - p);

  return (
    <svg
      viewBox="18 18 72 72"
      width={size}
      height={size}
      style={{
        display: "block",
        filter: "drop-shadow(0 18px 40px rgba(0,0,0,0.45))",
      }}
    >
      {showPlate ? (
        <rect
          x="18"
          y="18"
          width="72"
          height="72"
          rx="20"
          fill="#FFFFFF"
          stroke="#DADCE0"
          strokeWidth="0.6"
          opacity={plateOpacity}
        />
      ) : null}
      <g fill="none" strokeLinecap="round">
        <path
          d="M 36.78,48.54 L 71.22,48.54"
          strokeWidth="9.24"
          stroke="#FA4438"
          strokeDasharray={36}
          strokeDashoffset={dashOffset(pRed, 36)}
          opacity={pRed > 0.01 ? 1 : 0}
        />
        <path
          d="M 36.78,62.22 L 71.22,62.22"
          strokeWidth="9.24"
          stroke="#19B94E"
          strokeDasharray={36}
          strokeDashoffset={dashOffset(pGreen, 36)}
          opacity={pGreen > 0.01 ? 1 : 0}
        />
        <path
          d="M 51.66,37.38 L 41.7,70.62"
          strokeWidth="9.48"
          stroke="#258BFD"
          strokeDasharray={36}
          strokeDashoffset={dashOffset(pBlue, 36)}
          opacity={pBlue > 0.01 ? 1 : 0}
        />
        <path
          d="M 65.22,37.38 L 55.26,70.62"
          strokeWidth="9.48"
          stroke="#FEC911"
          strokeDasharray={36}
          strokeDashoffset={dashOffset(pYellow, 36)}
          opacity={pYellow > 0.01 ? 1 : 0}
        />
      </g>
      <g opacity={pOverlaps}>
        <path
          d="M 44.75,43.92 L 41.98,53.16 L 51.88,53.16 L 54.65,43.92 Z"
          fill="#3B60D9"
        />
        <path
          d="M 58.31,43.92 L 55.54,53.16 L 65.44,53.16 L 68.21,43.92 Z"
          fill="#FE9D0D"
        />
        <path
          d="M 40.65,57.6 L 37.88,66.84 L 47.78,66.84 L 50.55,57.6 Z"
          fill="#1493AE"
        />
        <path
          d="M 54.21,57.6 L 51.44,66.84 L 61.34,66.84 L 64.11,57.6 Z"
          fill="#96C31D"
        />
      </g>
    </svg>
  );
};
