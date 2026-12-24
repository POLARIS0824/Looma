import React from "react";
import { Video } from "@remotion/media";
import { Img, staticFile } from "remotion";

interface PhoneFrameProps {
  width?: number;
  videoSrc?: string;
  imageSrc?: string;
  trimBeforeFrames?: number;
  playbackRate?: number;
  accentGlow?: string;
  tiltDeg?: number;
  style?: React.CSSProperties;
}

/**
 * Exact Android flagship aspect ratio matching 1440x3168 (810x1782) screenshots & recordings.
 */
export const PhoneFrame: React.FC<PhoneFrameProps> = ({
  width = 396,
  videoSrc,
  imageSrc,
  trimBeforeFrames = 0,
  playbackRate = 1,
  accentGlow = "rgba(66, 133, 244, 0.28)",
  tiltDeg = 0,
  style,
}) => {
  const bezel = Math.round(width * 0.026);
  const screenWidth = width - bezel * 2;
  const screenHeight = Math.round(screenWidth * (1782 / 810));
  const outerRadius = Math.round(width * 0.13);
  const innerRadius = outerRadius - bezel;
  const cameraSize = Math.max(8, Math.round(width * 0.032));

  return (
    <div
      style={{
        position: "relative",
        width,
        height: screenHeight + bezel * 2,
        borderRadius: outerRadius,
        padding: bezel,
        boxSizing: "border-box",
        background:
          "linear-gradient(145deg, #323642 0%, #1b1e26 42%, #111319 100%)",
        boxShadow: `0 42px 90px -22px rgba(0, 0, 0, 0.78), 0 0 80px -18px ${accentGlow}, inset 0 1px 1px rgba(255, 255, 255, 0.24), inset 0 -1px 2px rgba(0, 0, 0, 0.5)`,
        rotate: `${tiltDeg}deg`,
        flexShrink: 0,
        ...style,
      }}
    >
      {/* Side hardware buttons */}
      <div
        style={{
          position: "absolute",
          right: -3,
          top: Math.round(screenHeight * 0.26),
          width: 3,
          height: Math.round(screenHeight * 0.075),
          borderRadius: "0 3px 3px 0",
          background: "#2d313d",
        }}
      />
      <div
        style={{
          position: "absolute",
          right: -3,
          top: Math.round(screenHeight * 0.37),
          width: 3,
          height: Math.round(screenHeight * 0.12),
          borderRadius: "0 3px 3px 0",
          background: "#2d313d",
        }}
      />

      {/* Screen surface */}
      <div
        style={{
          position: "relative",
          width: screenWidth,
          height: screenHeight,
          borderRadius: innerRadius,
          overflow: "hidden",
          backgroundColor: "#0f1116",
          boxShadow: "inset 0 0 0 1px rgba(0,0,0,0.6)",
        }}
      >
        {videoSrc ? (
          <Video
            src={staticFile(videoSrc)}
            muted
            trimBefore={trimBeforeFrames}
            playbackRate={playbackRate}
            objectFit="cover"
            style={{
              width: "100%",
              height: "100%",
            }}
          />
        ) : imageSrc ? (
          <Img
            src={staticFile(imageSrc)}
            style={{
              width: "100%",
              height: "100%",
              objectFit: "cover",
            }}
          />
        ) : null}

        {/* Subtle punch-hole camera dot */}
        <div
          style={{
            position: "absolute",
            top: Math.round(width * 0.025),
            left: "50%",
            width: cameraSize,
            height: cameraSize,
            marginLeft: -cameraSize / 2,
            borderRadius: "50%",
            background: "radial-gradient(circle at 35% 35%, #2a3140 0%, #050608 70%)",
            boxShadow: "0 0 0 1px rgba(255,255,255,0.08)",
            pointerEvents: "none",
          }}
        />
      </div>
    </div>
  );
};
