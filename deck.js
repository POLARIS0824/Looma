// Looma offline defense deck: M3E shapes, present mode, manual video + lightbox, loop demos, notes (N), timer (T).
(() => {
  const N = 480;
  const SHAPES = {
    cookie4: { n: 4, a: 0.16, p: 2 },
    cookie6: { n: 6, a: 0.12, p: 2 },
    cookie9: { n: 9, a: 0.1, p: 2 },
    cookie12: { n: 12, a: 0.075, p: 2 },
    sunny: { n: 8, a: 0.1, p: 1.3 },
    verysunny: { n: 8, a: 0.2, p: 1 },
    clover4: { n: 4, a: 0.36, p: 3.2 },
    clover8: { n: 8, a: 0.2, p: 3.2 },
    flower: { n: 8, a: 0.26, p: 2.6 },
    burst: { n: 12, a: 0.24, p: 0.8 },
    softburst: { n: 10, a: 0.18, p: 1.2 },
    puffy: { n: 10, a: 0.08, p: 4 },
    circle: { n: 1, a: 0, p: 2 },
  };

  const radiiCache = Object.create(null);
  function radii(name) {
    const key = SHAPES[name] ? name : "cookie9";
    if (radiiCache[key]) return radiiCache[key];
    const s = SHAPES[key];
    const out = new Float64Array(N);
    let max = 0;
    for (let k = 0; k < N; k++) {
      const t = (k / N) * Math.PI * 2;
      const v = 1 - s.a * Math.pow(Math.abs(Math.sin((s.n * t) / 2)), s.p);
      out[k] = v;
      if (v > max) max = v;
    }
    for (let k = 0; k < N; k++) out[k] /= max;
    radiiCache[key] = out;
    return out;
  }

  function pathFrom(r, rot) {
    const R = 50;
    const offset = ((rot || 0) * Math.PI) / 180 - Math.PI / 2;
    const step = (Math.PI * 2) / N;
    const parts = new Array(N);
    for (let k = 0; k < N; k++) {
      const t = k * step + offset;
      const x = 50 + R * r[k] * Math.cos(t);
      const y = 50 + R * r[k] * Math.sin(t);
      parts[k] = (k ? "L" : "M") + x.toFixed(2) + " " + y.toFixed(2);
    }
    return parts.join("") + "Z";
  }

  function buildShapes(root) {
    (root || document).querySelectorAll("svg[data-shape]").forEach((svg) => {
      const name = svg.dataset.shape;
      const rot = parseFloat(svg.dataset.rot || "0");
      svg.setAttribute("viewBox", "0 0 100 100");
      const fill = svg.dataset.fill || "var(--yellow)";
      let p = svg.querySelector("path.s");
      if (!p) {
        p = document.createElementNS("http://www.w3.org/2000/svg", "path");
        p.setAttribute("class", "s");
        svg.insertBefore(p, svg.firstChild);
      }
      p.setAttribute("d", pathFrom(radii(name), rot));
      p.setAttribute("fill", fill);
      if (svg.dataset.stroke) {
        p.setAttribute("stroke", svg.dataset.stroke);
        p.setAttribute("stroke-width", svg.dataset.sw || "1.2");
        p.setAttribute("vector-effect", "non-scaling-stroke");
      }
    });
  }

  function listenMediaChange(mq, fn) {
    if (!mq) return;
    if (typeof mq.addEventListener === "function") mq.addEventListener("change", fn);
    else if (typeof mq.addListener === "function") mq.addListener(fn);
  }

  function createMorphController() {
    const morphs = [];
    document.querySelectorAll("svg[data-morph]").forEach((svg) => {
      const slide = svg.closest(".slide");
      const pathEl = svg.querySelector("path.s");
      if (!slide || !pathEl) return;
      const sets = svg.dataset.morph.split(">").map(radii);
      morphs.push({ slide, pathEl, sets, rot: parseFloat(svg.dataset.rot || "0") });
    });

    const scratch = new Float64Array(N);
    const mqReduce = typeof window.matchMedia === "function" ? window.matchMedia("(prefers-reduced-motion: reduce)") : null;
    let reduced = Boolean(mqReduce && mqReduce.matches);
    let rafId = 0;
    let activeList = [];

    const spring = (x) => {
      const z = 0.55, w = 9;
      const wd = w * Math.sqrt(1 - z * z);
      return 1 - Math.exp(-z * w * x) * (Math.cos(wd * x) + ((z * w) / wd) * Math.sin(wd * x));
    };
    const hold = 2.2, move = 1.1, cyc = hold + move;

    function stop() {
      if (rafId) {
        cancelAnimationFrame(rafId);
        rafId = 0;
      }
    }

    function frame(ts) {
      if (!activeList.length || reduced || document.hidden || document.body.classList.contains("is-paused")) {
        rafId = 0;
        return;
      }
      const t = ts / 1000;
      for (let mIdx = 0; mIdx < activeList.length; mIdx++) {
        const m = activeList[mIdx];
        const n = m.sets.length;
        const idx = Math.floor(t / cyc) % n;
        const local = t % cyc;
        const k = local < hold ? 0 : spring(((local - hold) / move) * 1.6);
        const a = m.sets[idx];
        const b = m.sets[(idx + 1) % n];
        for (let i = 0; i < N; i++) scratch[i] = a[i] + (b[i] - a[i]) * k;
        const rot = m.rot + (idx + Math.min(k, 1.15)) * 30;
        m.pathEl.setAttribute("d", pathFrom(scratch, rot));
      }
      rafId = requestAnimationFrame(frame);
    }

    function sync(activeSlide) {
      activeList = activeSlide ? morphs.filter((m) => m.slide === activeSlide) : [];
      if (activeList.length && !reduced && !document.hidden && !document.body.classList.contains("is-paused")) {
        if (!rafId) rafId = requestAnimationFrame(frame);
      } else {
        stop();
      }
    }

    listenMediaChange(mqReduce, (e) => {
      reduced = e.matches;
      sync(document.querySelector(".slide.active"));
    });

    return { sync, stop };
  }

  function numberPages() {
    const slides = document.querySelectorAll(".slide");
    for (let i = 0; i < slides.length; i++) {
      const s = slides[i];
      const pg = s.querySelector(".foot .pg");
      if (pg) pg.textContent = String(i + 1).padStart(2, "0");
      const animEls = s.querySelectorAll(".rise, .pop");
      for (let j = 0; j < animEls.length; j++) {
        if (!animEls[j].style.getPropertyValue("--i")) animEls[j].style.setProperty("--i", j);
      }
    }
  }

  function canPlayH264() {
    const v = document.createElement("video");
    return Boolean(v.canPlayType && v.canPlayType('video/mp4; codecs="avc1.42E01E"'));
  }

  function safeReplaceHash(num) {
    const h = "#" + num;
    if (location.hash === h) return;
    try {
      history.replaceState(null, "", h);
    } catch (_) {
      // Some strict file:// WebViews deny replaceState
    }
  }

  function seekWhenReady(video, time, autoPlay) {
    const apply = () => {
      try {
        video.currentTime = time;
      } catch (_) {}
      if (autoPlay) {
        const p = video.play();
        if (p && typeof p.catch === "function") p.catch(() => {});
      }
    };
    if (video.readyState >= 1) apply();
    else video.addEventListener("loadedmetadata", apply, { once: true });
  }

  function toggleFullscreen() {
    const doc = document;
    const isFs = doc.fullscreenElement || doc.webkitFullscreenElement;
    if (isFs) {
      const exit = doc.exitFullscreen || doc.webkitExitFullscreen;
      if (exit) {
        const p = exit.call(doc);
        if (p && typeof p.catch === "function") p.catch(() => {});
      }
      return;
    }
    const el = doc.documentElement;
    const req = el.requestFullscreen || el.webkitRequestFullscreen;
    if (req) {
      const p = req.call(el);
      if (p && typeof p.catch === "function") p.catch(() => {});
    }
  }

  function present() {
    document.body.classList.add("present");
    const deck = document.querySelector(".deck");
    const slides = Array.prototype.slice.call(document.querySelectorAll(".slide"));
    const morphCtrl = createMorphController();
    const h264Ok = canPlayH264();

    const hud = document.createElement("div");
    hud.className = "hud";
    document.body.appendChild(hud);

    // Fallback for browsers without H.264 decoding: swap inline loop MP4 to GIF seamlessly.
    if (!h264Ok) {
      document.querySelectorAll("video.demo-loop[data-gif]").forEach((v) => {
        const img = document.createElement("img");
        img.src = v.getAttribute("data-gif");
        img.alt = v.getAttribute("aria-label") || "";
        img.decoding = "async";
        if (v.parentNode) v.parentNode.replaceChild(img, v);
      });
    }

    // Independent top-level lightbox avoids distorted scaling inside transformed .slide
    const lightbox = document.createElement("div");
    lightbox.className = "video-lightbox";
    lightbox.innerHTML = '<button class="vl-close" type="button">关闭 (Esc)</button><video controls playsinline></video>';
    document.body.appendChild(lightbox);
    const lbVideo = lightbox.querySelector("video");
    const lbClose = lightbox.querySelector(".vl-close");
    let lbOrigin = null;

    const syncPauseClass = () => {
      const paused = document.hidden || lightbox.classList.contains("show");
      document.body.classList.toggle("is-paused", paused);
      morphCtrl.sync(paused ? null : slides[cur]);
      if (paused) pauseLoopVideos(slides[cur]);
      else playLoopVideos(slides[cur]);
    };

    const closeLightbox = () => {
      if (!lightbox.classList.contains("show")) return;
      lightbox.classList.remove("show");
      const time = lbVideo.currentTime || 0;
      const shouldResume = !lbVideo.paused && !lbVideo.ended;
      lbVideo.pause();
      if (lbOrigin) {
        seekWhenReady(lbOrigin, time, shouldResume);
        lbOrigin = null;
      }
      syncPauseClass();
    };

    const openLightbox = (originVideo) => {
      lbOrigin = originVideo;
      const time = originVideo.currentTime || 0;
      const src = originVideo.currentSrc || originVideo.getAttribute("src");
      originVideo.pause();
      if (src && lbVideo.getAttribute("data-loaded-src") !== src) {
        lbVideo.setAttribute("data-loaded-src", src);
        lbVideo.src = src;
      }
      lightbox.classList.add("show");
      syncPauseClass();
      seekWhenReady(lbVideo, time, true);
    };

    lbClose.addEventListener("click", closeLightbox);
    lightbox.addEventListener("click", (e) => {
      if (e.target === lightbox) closeLightbox();
    });

    // Wire promo video play-state UI & lightbox trigger
    for (let i = 0; i < slides.length; i++) {
      slides[i].querySelectorAll(".video-frame").forEach((frame) => {
        const v = frame.querySelector("video");
        if (!v) return;
        const syncPlayClass = () => frame.classList.toggle("is-playing", !v.paused && !v.ended);
        v.addEventListener("play", syncPlayClass);
        v.addEventListener("pause", syncPlayClass);
        v.addEventListener("ended", () => {
          frame.classList.remove("is-playing");
          frame.dataset.played = "1";
        });
        const playBtn = frame.querySelector(".video-play-btn");
        if (playBtn) {
          playBtn.addEventListener("click", (e) => {
            e.stopPropagation();
            const p = v.play();
            if (p && typeof p.catch === "function") p.catch(() => {});
          });
        }
        const fsBtn = frame.querySelector(".video-fs-btn");
        if (fsBtn) {
          fsBtn.addEventListener("click", (e) => {
            e.stopPropagation();
            openLightbox(v);
          });
        }
        v.addEventListener("dblclick", (e) => {
          e.preventDefault();
          openLightbox(v);
        });
      });
    }

    function pauseLoopVideos(slide) {
      if (!slide) return;
      slide.querySelectorAll("video.demo-loop").forEach((v) => {
        if (!v.paused) v.pause();
      });
    }

    function playLoopVideos(slide) {
      if (!slide || document.hidden || lightbox.classList.contains("show")) return;
      slide.querySelectorAll("video.demo-loop").forEach((v) => {
        if (v.getAttribute("preload") === "none") v.setAttribute("preload", "auto");
        const p = v.play();
        if (p && typeof p.catch === "function") p.catch(() => {});
      });
    }

    function warmNearbyPromoVideo(index) {
      // Warm metadata on Slide 5 (index 4) when approaching Slide 4/5 so startup skips MP4 I/O
      for (let d = 0; d <= 1; d++) {
        const s = slides[index + d];
        if (!s) continue;
        s.querySelectorAll("video[data-click-play]").forEach((v) => {
          if (v.getAttribute("preload") === "none") {
            v.setAttribute("preload", "metadata");
            v.load();
          }
        });
      }
    }

    function resetSlideVideos(slide) {
      if (!slide) return;
      slide.querySelectorAll("video[data-click-play]").forEach((v) => {
        if (!v.paused) v.pause();
        if (v.currentTime > 0) {
          try {
            v.currentTime = 0;
          } catch (_) {}
        }
        const frame = v.closest(".video-frame");
        if (frame) {
          frame.classList.remove("is-playing");
          delete frame.dataset.played;
        }
      });
      pauseLoopVideos(slide);
      slide.querySelectorAll(".qr-card.is-flipped").forEach((card) => {
        setQrFlipped(card, false);
      });
    }

    function setQrFlipped(card, flipped) {
      if (!card) return;
      card.classList.toggle("is-flipped", flipped);
      card.setAttribute("aria-pressed", flipped ? "true" : "false");
      const slide = card.closest(".slide");
      const hint = slide ? slide.querySelector(".qr-hint") : null;
      if (hint) {
        if (flipped) {
          const bt = hint.getAttribute("data-back-text");
          hint.textContent = bt !== null ? bt : "";
        } else {
          const ft = hint.getAttribute("data-front-text");
          hint.textContent = ft !== null ? ft : "";
        }
      }
    }

    let cur = Math.max(0, Math.min(slides.length - 1, (parseInt(location.hash.slice(1), 10) || 1) - 1));
    let prevCur = -1;
    let resizeRaf = 0;

    const fit = () => {
      const s = Math.min(window.innerWidth / 1920, window.innerHeight / 1080);
      if (deck) deck.style.setProperty("--stage-scale", String(s));
    };
    const onResize = () => {
      if (resizeRaf) return;
      resizeRaf = requestAnimationFrame(() => {
        resizeRaf = 0;
        fit();
      });
    };

    // Presenter aids: N = speaker notes, T = elapsed timer, swipe to navigate
    const overlay = document.createElement("div");
    overlay.className = "notes-overlay";
    const overlayTitle = document.createElement("div");
    overlayTitle.className = "nt";
    const overlayBody = document.createElement("div");
    overlay.appendChild(overlayTitle);
    overlay.appendChild(overlayBody);
    document.body.appendChild(overlay);

    const timer = document.createElement("div");
    timer.className = "timer";
    document.body.appendChild(timer);
    let t0 = null;
    let timerId = 0;
    const renderTimer = () => {
      if (t0 === null) return;
      const sec = Math.floor((Date.now() - t0) / 1000);
      timer.textContent = String(Math.floor(sec / 60)).padStart(2, "0") + ":" + String(sec % 60).padStart(2, "0");
    };
    const startTimerTick = () => {
      if (timerId) return;
      renderTimer();
      timerId = setInterval(renderTimer, 500);
    };
    const stopTimerTick = () => {
      if (timerId) {
        clearInterval(timerId);
        timerId = 0;
      }
    };

    const syncOverlay = () => {
      const note = slides[cur].querySelector("aside.notes");
      overlayTitle.textContent = "讲稿 · " + (cur + 1) + " / " + slides.length;
      overlayBody.textContent = note ? note.textContent : "";
    };

    const show = (i) => {
      closeLightbox();
      const next = Math.max(0, Math.min(slides.length - 1, i));
      if (prevCur >= 0 && prevCur !== next) {
        slides[prevCur].classList.remove("active");
        resetSlideVideos(slides[prevCur]);
      }
      cur = next;
      prevCur = cur;
      slides[cur].classList.add("active");
      warmNearbyPromoVideo(cur);
      playLoopVideos(slides[cur]);
      morphCtrl.sync(slides[cur]);
      safeReplaceHash(cur + 1);
      hud.textContent = cur + 1 + " / " + slides.length;
      if (overlay.classList.contains("show")) syncOverlay();
    };

    // Advance action: play unstarted click-play video, or flip unflipped QR card, before changing slide.
    const nextAction = () => {
      if (lightbox.classList.contains("show")) return;
      const slide = slides[cur];
      const v = slide.querySelector("video[data-click-play]");
      const frame = v ? v.closest(".video-frame") : null;
      if (v && v.paused && !v.ended && v.currentTime < 0.1 && !(frame && frame.dataset.played)) {
        const p = v.play();
        if (p && typeof p.catch === "function") p.catch(() => {});
        return;
      }
      const qr = slide.querySelector(".qr-card");
      if (qr && !qr.classList.contains("is-flipped")) {
        setQrFlipped(qr, true);
        return;
      }
      show(cur + 1);
    };

    const prevAction = () => {
      if (lightbox.classList.contains("show")) return;
      const slide = slides[cur];
      const qr = slide.querySelector(".qr-card");
      if (qr && qr.classList.contains("is-flipped")) {
        setQrFlipped(qr, false);
        return;
      }
      show(cur - 1);
    };

    window.addEventListener("resize", onResize, { passive: true });
    window.addEventListener("hashchange", () => {
      const target = Math.max(0, Math.min(slides.length - 1, (parseInt(location.hash.slice(1), 10) || 1) - 1));
      if (target !== cur) show(target);
    });
    document.addEventListener("visibilitychange", () => {
      syncPauseClass();
      if (document.hidden) stopTimerTick();
      else if (timer.classList.contains("show")) startTimerTick();
    });

    window.addEventListener("keydown", (e) => {
      const key = e.key;
      if (key === "Escape" && lightbox.classList.contains("show")) {
        e.preventDefault();
        closeLightbox();
        return;
      }
      if (lightbox.classList.contains("show")) return;
      if (key === "ArrowRight" || key === "ArrowDown" || key === "PageDown" || key === " " || key === "Enter") {
        e.preventDefault();
        nextAction();
      } else if (key === "ArrowLeft" || key === "ArrowUp" || key === "PageUp" || key === "Backspace") {
        e.preventDefault();
        prevAction();
      } else if (key === "Home") {
        show(0);
      } else if (key === "End") {
        show(slides.length - 1);
      } else if (key === "f" || key === "F") {
        toggleFullscreen();
      } else if (key === "n" || key === "N") {
        const willShow = !overlay.classList.contains("show");
        if (willShow) syncOverlay();
        overlay.classList.toggle("show", willShow);
      } else if (key === "t" || key === "T") {
        if (t0 === null) t0 = Date.now();
        const willShow = !timer.classList.contains("show");
        timer.classList.toggle("show", willShow);
        if (willShow) startTimerTick();
        else stopTimerTick();
      }
    });

    window.addEventListener("click", (e) => {
      if (lightbox.classList.contains("show")) return;
      if (e.target.closest("video, button, a, .notes-overlay")) return;
      const qr = e.target.closest(".qr-card");
      if (qr) {
        setQrFlipped(qr, !qr.classList.contains("is-flipped"));
        return;
      }
      if (e.clientX < window.innerWidth * 0.25) prevAction();
      else nextAction();
    });

    let touchX = null;
    window.addEventListener("touchstart", (e) => { touchX = e.touches[0].clientX; }, { passive: true });
    window.addEventListener("touchend", (e) => {
      if (touchX === null || lightbox.classList.contains("show")) return;
      const dx = e.changedTouches[0].clientX - touchX;
      if (Math.abs(dx) > 60) {
        if (dx < 0) nextAction();
        else prevAction();
      }
      touchX = null;
    }, { passive: true });

    fit();
    requestAnimationFrame(() => requestAnimationFrame(() => show(cur)));
  }

  buildShapes();
  numberPages();
  const isRender = /[?&]mode=render(?:&|$)/.test(location.search);
  if (isRender) document.body.classList.add("render");
  else present();
  window.__deckReady = document.fonts && document.fonts.ready ? document.fonts.ready.then(() => true) : Promise.resolve(true);
})();
