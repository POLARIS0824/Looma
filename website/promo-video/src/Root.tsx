import { Composition } from "remotion";
import { LoomaPromo } from "./LoomaPromo";
import { TOTAL_FRAMES, VIDEO } from "./theme";

export const RemotionRoot: React.FC = () => {
  return (
    <>
      <Composition
        id="LoomaPromo"
        component={LoomaPromo}
        durationInFrames={TOTAL_FRAMES}
        fps={VIDEO.fps}
        width={VIDEO.width}
        height={VIDEO.height}
      />
    </>
  );
};
