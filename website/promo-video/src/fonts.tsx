import React, { useEffect, useState } from "react";
import { loadFont } from "@remotion/fonts";
import { staticFile, useDelayRender } from "remotion";

let fontsLoadedPromise: Promise<void> | null = null;

const ensureFontsLoaded = (): Promise<void> => {
  if (!fontsLoadedPromise) {
    fontsLoadedPromise = Promise.all([
      loadFont({
        family: "LoomaNotoSC",
        url: staticFile("assets/fonts/NotoSansSC-Regular.ttf"),
        weight: "400",
        style: "normal",
        display: "block",
      }),
      loadFont({
        family: "LoomaNotoSC",
        url: staticFile("assets/fonts/NotoSansSC-Bold.ttf"),
        weight: "700",
        style: "normal",
        display: "block",
      }),
    ]).then(() => undefined);
  }
  return fontsLoadedPromise;
};

export const FontGate: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const { delayRender, continueRender, cancelRender } = useDelayRender();
  const [handle] = useState(() => delayRender("Loading LoomaNotoSC local fonts"));

  useEffect(() => {
    ensureFontsLoaded()
      .then(() => continueRender(handle))
      .catch((err) => cancelRender(err));
  }, [handle, continueRender, cancelRender]);

  return <>{children}</>;
};
