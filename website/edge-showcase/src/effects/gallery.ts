import { $, $$, LifecycleRegistry } from '../core/runtime';
import { Lang, VideoReel } from '../data/content';
import { listenWithReg, watchReducedMotion } from './motion';

export function initGalleryVideo(reels: VideoReel[], lang: Lang, reg: LifecycleRegistry): void {
  const card = $<HTMLElement>('#gVideo');
  const video = $<HTMLVideoElement>('#gVideo video');
  const playBtn = $<HTMLButtonElement>('#gVideoBtn');
  const chHost = $<HTMLElement>('#gVideoChapters');
  const badgeEl = $<HTMLElement>('#gVideoBadge');
  const titleEl = $<HTMLElement>('#gVideoTitle');
  const speedBtn = $<HTMLButtonElement>('#gVideoSpeed');
  const reelBtns = $$<HTMLButtonElement>('.g-reel-btn');

  if (!card || !video || !playBtn || !reels.length) return;

  let activeReel = reels[0];
  let manualPause = false;
  let pendingSeek: number | null = null;
  let playbackRate = 1;
  let chBtns: HTMLButtonElement[] = [];

  const safePlay = () => {
    try {
      const result = video.play?.();
      if (result && typeof result.catch === 'function') {
        result.catch(() => undefined);
      }
    } catch {
      // Ignore unimplemented media play in headless DOM tests.
    }
  };

  const safePause = () => {
    if (!video.paused) {
      try {
        video.pause?.();
      } catch {
        // Ignore unimplemented media pause in headless DOM tests.
      }
    }
  };

  let RM = watchReducedMotion(reg, (next) => {
    RM = next;
    if (RM) safePause();
  });

  const syncPlayBtn = () => {
    const paused = video.paused;
    playBtn.classList.toggle('is-paused', paused);
    playBtn.setAttribute(
      'aria-label',
      paused ? (lang === 'zh' ? '播放演示视频' : 'Play video') : lang === 'zh' ? '暂停演示视频' : 'Pause video',
    );
  };

  const renderChapters = (reel: VideoReel) => {
    if (!chHost) return;
    chHost.innerHTML = reel.chapters
      .map(
        (ch, i) =>
          `<button class="g-chapter-btn ${i === 0 ? 'is-active' : ''}" type="button" data-time="${ch.time}">${ch.label[lang]}</button>`,
      )
      .join('');
    chBtns = $$<HTMLButtonElement>('.g-chapter-btn', chHost);
    chBtns.forEach((btn) => {
      listenWithReg(reg, btn, 'click', () => {
        const targetTime = Number(btn.dataset.time ?? '0');
        if (!Number.isFinite(targetTime)) return;
        if (video.readyState >= 1) {
          video.currentTime = targetTime;
          pendingSeek = null;
        } else {
          pendingSeek = targetTime;
        }
        manualPause = false;
        safePlay();
        chBtns.forEach((b) => b.classList.toggle('is-active', b === btn));
      });
    });
  };

  const selectReel = (reelId: string, autoplay = true) => {
    const found = reels.find((r) => r.id === reelId) ?? reels[0];
    activeReel = found;
    reelBtns.forEach((b) => {
      const on = b.dataset.reel === found.id;
      b.classList.toggle('is-active', on);
      b.setAttribute('aria-selected', String(on));
    });
    if (badgeEl) badgeEl.textContent = found.badge[lang];
    if (titleEl) titleEl.textContent = found.title[lang];

    renderChapters(found);

    const srcEl = video.querySelector('source');
    const currentSrc = srcEl?.getAttribute('src');
    if (currentSrc !== found.src) {
      pendingSeek = null;
      video.poster = found.poster;
      if (srcEl) srcEl.setAttribute('src', found.src);
      try {
        video.load?.();
      } catch {
        // Ignore unimplemented load() in jsdom.
      }
      video.playbackRate = playbackRate;
    }

    const inactiveSlide = card.closest('.stage-slide:not(.is-active)');
    if (autoplay && !inactiveSlide && !RM) {
      manualPause = false;
      safePlay();
    }
    syncPlayBtn();
  };

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      ([entry]) => {
        const inactiveSlide = card.closest('.stage-slide:not(.is-active)');
        if (entry?.isIntersecting && !inactiveSlide) {
          if (!manualPause && !RM) {
            safePlay();
          }
        } else {
          safePause();
        }
      },
      { rootMargin: '160px 0px' },
    );
    reg.observe(io, card);
  }

  reg.listen(video, 'play', syncPlayBtn);
  reg.listen(video, 'pause', syncPlayBtn);

  reg.listen(video, 'loadedmetadata', () => {
    video.playbackRate = playbackRate;
    if (pendingSeek !== null) {
      video.currentTime = pendingSeek;
      pendingSeek = null;
    }
  });

  reg.listen(playBtn, 'click', () => {
    if (video.paused) {
      manualPause = false;
      safePlay();
    } else {
      manualPause = true;
      safePause();
    }
  });

  reelBtns.forEach((btn) => {
    reg.listen(btn, 'click', () => {
      if (btn.dataset.reel) selectReel(btn.dataset.reel, true);
    });
  });

  if (speedBtn) {
    const rates = [1, 1.5, 2];
    reg.listen(speedBtn, 'click', () => {
      const next = rates[(rates.indexOf(playbackRate) + 1) % rates.length];
      playbackRate = next;
      video.playbackRate = playbackRate;
      speedBtn.textContent = `${playbackRate}×`;
    });
  }

  reg.listen(video, 'timeupdate', () => {
    if (pendingSeek !== null) return;
    const t = video.currentTime;
    let activeIdx = 0;
    for (let i = 0; i < activeReel.chapters.length; i++) {
      if (t >= activeReel.chapters[i].time) activeIdx = i;
    }
    chBtns.forEach((b, i) => b.classList.toggle('is-active', i === activeIdx));
  });

  selectReel(reels[0].id, false);

  reg.onCleanup(() => {
    pendingSeek = null;
    safePause();
  });
}
