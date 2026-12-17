import { $$, clamp, LifecycleRegistry } from '../core/runtime';

/**
 * Segments a string nicely whether it contains whitespace-separated English words
 * or CJK characters/phrases so reveal animations work across EN and ZH.
 */
function tokenizeRevealUnits(text: string): string[] {
  const parts: string[] = [];
  const rawTokens = text.trim().split(/(\s+)/);
  for (const part of rawTokens) {
    if (!part) continue;
    if (/^\s+$/.test(part)) {
      parts.push(' ');
      continue;
    }
    if (/[\u4e00-\u9fff]/.test(part) && part.length > 4) {
      // Group CJK runs into short natural 2-3 char phrases so reveals feel rhythmic without per-glyph bloat.
      let buf = '';
      for (const ch of part) {
        buf += ch;
        if (buf.length >= 2 || /[，。、：；！？]/.test(ch)) {
          parts.push(buf);
          buf = '';
        }
      }
      if (buf) parts.push(buf);
    } else {
      parts.push(part);
    }
  }
  return parts;
}

export function splitHero(): void {
  let ci = 0;
  $$('.hero__line').forEach((line) => {
    const text = line.textContent?.trim() ?? '';
    line.textContent = '';
    line.setAttribute('aria-hidden', 'true');
    const tokens = tokenizeRevealUnits(text);
    tokens.forEach((tok) => {
      if (tok === ' ') {
        line.appendChild(document.createTextNode(' '));
        return;
      }
      const ws = document.createElement('span');
      ws.className = 'w';
      for (const ch of tok) {
        const span = document.createElement('span');
        span.className = 'ch';
        span.textContent = ch;
        span.style.setProperty('--ci', String(ci++));
        ws.appendChild(span);
      }
      line.appendChild(ws);
    });
  });
}

export function splitWords(el: Element): void {
  const nodes = [...el.childNodes];
  el.textContent = '';
  let wi = 0;
  nodes.forEach((node) => {
    if (node.nodeType === 1 && (node as Element).tagName === 'BR') {
      el.appendChild(node);
      return;
    }
    if (node.nodeType !== 3) {
      el.appendChild(node);
      return;
    }
    const tokens = tokenizeRevealUnits(node.textContent ?? '');
    tokens.forEach((part) => {
      if (part === ' ') {
        el.appendChild(document.createTextNode(' '));
        return;
      }
      const outer = document.createElement('span');
      outer.className = 'sw';
      outer.style.setProperty('--wi', String(wi++));
      const inner = document.createElement('span');
      inner.textContent = part;
      outer.appendChild(inner);
      el.appendChild(outer);
    });
  });
}

export function initReveals(reg: LifecycleRegistry): void {
  const targets = $$('.split, .reveal, .e-title');
  if (typeof IntersectionObserver === 'undefined') {
    targets.forEach((el) => el.classList.add('in'));
    return;
  }
  const io = new IntersectionObserver(
    (entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add('in');
          io.unobserve(entry.target);
        }
      });
    },
    { threshold: 0.14, rootMargin: '0px 0px -5% 0px' },
  );
  targets.forEach((el) => reg.observe(io, el));
}

export function initScrollWords(el: Element | null, keys: string[], reg: LifecycleRegistry): void {
  if (!el) return;
  const text = el.textContent?.trim() ?? '';
  const hasCjk = /[\u4e00-\u9fff]/.test(text);
  el.textContent = '';

  const spans: HTMLElement[] = [];
  if (hasCjk && keys.length) {
    // Preserve exact key phrases intact in CJK while splitting remaining runs evenly.
    let cursor = 0;
    for (const key of keys) {
      const idx = text.indexOf(key, cursor);
      if (idx === -1) continue;
      if (idx > cursor) {
        const before = text.slice(cursor, idx);
        for (const unit of tokenizeRevealUnits(before)) {
          if (unit === ' ') {
            el.appendChild(document.createTextNode(' '));
            continue;
          }
          const span = document.createElement('span');
          span.className = 'mw';
          span.textContent = unit;
          el.appendChild(span);
          spans.push(span);
        }
      }
      const keySpan = document.createElement('span');
      keySpan.className = 'mw key';
      keySpan.textContent = key;
      el.appendChild(keySpan);
      spans.push(keySpan);
      cursor = idx + key.length;
    }
    if (cursor < text.length) {
      for (const unit of tokenizeRevealUnits(text.slice(cursor))) {
        if (unit === ' ') {
          el.appendChild(document.createTextNode(' '));
          continue;
        }
        const span = document.createElement('span');
        span.className = 'mw';
        span.textContent = unit;
        el.appendChild(span);
        spans.push(span);
      }
    }
  } else {
    let k = 0;
    const units = tokenizeRevealUnits(text);
    units.forEach((unit) => {
      if (unit === ' ') {
        el.appendChild(document.createTextNode(' '));
        return;
      }
      const isKey = k < keys.length && keys[k] === unit;
      if (isKey) k++;
      const span = document.createElement('span');
      span.className = isKey ? 'mw key' : 'mw';
      span.textContent = unit;
      el.appendChild(span);
      spans.push(span);
    });
  }

  let lastLit = -1;
  const update = () => {
    const r = el.getBoundingClientRect();
    const progress = clamp((window.innerHeight * 0.84 - r.top) / (r.height + window.innerHeight * 0.25), 0, 1);
    const n = Math.max(2, Math.round(progress * spans.length));
    if (n === lastLit) return;
    lastLit = n;
    spans.forEach((sp, idx) => sp.classList.toggle('on', idx < n));
  };
  update();
  reg.whileVisible(el, update, '160px');
}
