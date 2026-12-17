import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { I18nService } from '../../core/i18n.service';
import { PRESET_QUERIES, SAMPLE_VAULT_NOTES, SampleNote } from '../../core/looma-data';
import { FooterComponent } from '../../shared/footer.component';
import { HeaderComponent } from '../../shared/header.component';
import { LiquidButtonComponent } from '../../shared/liquid-button.component';
import { ShapesBgComponent } from '../../shared/shapes-bg.component';

interface SearchResultItem {
  note: SampleNote;
  score: number;
  reason: string;
  matchedSnippet: string;
}

@Component({
  selector: 'app-playground-page',
  standalone: true,
  imports: [FormsModule, HeaderComponent, ShapesBgComponent, LiquidButtonComponent, FooterComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div [class]="'gl-page-shell gl-cat-' + (semanticEnabled() ? 'develop' : 'explore')">
      <app-header [darkBg]="semanticEnabled()" />
      <app-shapes-bg [category]="semanticEnabled() ? 'develop' : 'explore'" />

      <main class="gl-subpage-main pg-main">
        <header class="pg-hero">
          <span class="gl-pill-badge">
            {{ i18n.t({ en: 'INTERACTIVE PLAYGROUND', zh: 'LOOMA 交互实验室' }) }}
          </span>
          <h1 class="gl-difference-ink">
            {{ i18n.t({
              en: 'Test on-device search, Markdown reading, and Weave linking right here.',
              zh: '在浏览器中体验端侧语义检索、双模式阅读与 Weave 织链。'
            }) }}
          </h1>
          <p class="pg-lead">
            {{ i18n.t({
              en: 'Powered by the real sample vault notes from docs/sample-vault/. Toggle Semantic Search to see how EmbeddingGemma 2 finds meaning when keywords miss.',
              zh: '以下演示数据直接来自仓库 docs/sample-vault/ 示例笔记。切换语义开关，直观对比关键词检索与 EmbeddingGemma 2 端侧语义召回。'
            }) }}
          </p>
        </header>

        <!-- LAB 1: KEYWORD VS SEMANTIC SEARCH -->
        <section class="lab-panel" aria-label="Keyword vs Semantic Search Simulator">
          <div class="lab-panel__head">
            <div>
              <span class="lab-kicker">LAB 01 · LITERT-LM &amp; EMBEDDINGGEMMA 2</span>
              <h2>{{ i18n.t({ en: 'Keyword vs. Semantic Search', zh: '关键词检索 vs 端侧语义检索' }) }}</h2>
            </div>

            <button
              type="button"
              class="semantic-switch"
              [class.is-on]="semanticEnabled()"
              [attr.aria-pressed]="semanticEnabled()"
              (click)="semanticEnabled.set(!semanticEnabled())"
            >
              <span class="semantic-switch__dot"></span>
              <span>
                {{ semanticEnabled()
                  ? i18n.t({ en: 'Semantic search: ON (768-dim CPU)', zh: '语义检索：开启（768 维 CPU）' })
                  : i18n.t({ en: 'Semantic search: OFF (Keyword only)', zh: '语义检索：关闭（仅关键词）' })
                }}
              </span>
            </button>
          </div>

          <div class="search-bar-box">
            <span class="material-symbols-outlined">search</span>
            <input
              type="text"
              [ngModel]="query()"
              (ngModelChange)="query.set($event)"
              [placeholder]="i18n.t({ en: 'Try: drink to make at home', zh: '输入查询，例如：drink to make at home' })"
              aria-label="Search sample vault"
            />
            @if (query()) {
              <button type="button" class="clear-btn" (click)="query.set('')" aria-label="Clear query">
                <span class="material-symbols-outlined">close</span>
              </button>
            }
          </div>

          <div class="preset-chips">
            @for (preset of presets; track preset.id) {
              <button
                type="button"
                class="preset-chip"
                [class.is-active]="query() === preset.query"
                (click)="query.set(preset.query)"
              >
                {{ i18n.t(preset.label) }}
              </button>
            }
          </div>

          @if (activePreset(); as preset) {
            <div class="preset-insight">
              <span class="material-symbols-outlined">lightbulb</span>
              <p>{{ i18n.t(preset.explanation) }}</p>
            </div>
          }

          <div class="search-layout">
            <div class="search-results">
              @if (searchResults().length === 0) {
                <div class="empty-results">
                  <span class="material-symbols-outlined">search_off</span>
                  <strong>{{ i18n.t({ en: 'No matching notes', zh: '没有找到匹配的笔记' }) }}</strong>
                  <p>
                    {{ i18n.t({
                      en: 'None of the .md files contain those exact words. Toggle Semantic search ON to match by concept.',
                      zh: '没有任何 .md 文件包含完全相同的字面词。点击右上角开启语义检索，看看 EmbeddingGemma 2 如何凭意思召回。'
                    }) }}
                  </p>
                </div>
              } @else {
                <div class="results-grid">
                  @for (item of searchResults(); track item.note.id; let idx = $index) {
                    <article class="result-card" [class.is-top]="idx === 0 && semanticEnabled()">
                      <div class="result-card__top">
                        <div>
                          <h3>{{ item.note.title }}</h3>
                          <span class="result-path">{{ item.note.path }}</span>
                        </div>
                        <span class="score-pill">
                          {{ semanticEnabled()
                            ? (item.score * 100).toFixed(0) + '% sim'
                            : i18n.t({ en: 'Keyword hit', zh: '关键词命中' })
                          }}
                        </span>
                      </div>
                      <p class="result-excerpt">{{ item.matchedSnippet }}</p>
                      <div class="result-meta">
                        <span class="result-reason">{{ item.reason }}</span>
                        <div class="result-tags">
                          @for (tag of item.note.tags; track tag) {
                            <span>{{ tag }}</span>
                          }
                        </div>
                      </div>
                    </article>
                  }
                </div>
              }
            </div>

            <aside class="search-phone-compare">
              <div class="phone-compare-card">
                <img
                  [src]="semanticEnabled() ? 'assets/screenshots/semantic-search.png' : 'assets/screenshots/keyword-search.png'"
                  [alt]="semanticEnabled() ? 'Looma Semantic Search Screenshot' : 'Looma Keyword Search Screenshot'"
                />
                <div class="phone-compare-caption">
                  <strong>{{ semanticEnabled() ? 'semantic-search.png' : 'keyword-search.png' }}</strong>
                  <span>
                    {{ semanticEnabled()
                      ? i18n.t({ en: 'Actual Android result: Cold brew ranked #1', zh: 'Android 实机截图：Cold brew 排在首位' })
                      : i18n.t({ en: 'Actual Android result: Keyword misses intent', zh: 'Android 实机截图：关键词检索无结果' })
                    }}
                  </span>
                </div>
              </div>
            </aside>
          </div>
        </section>

        <!-- LAB 2: DUAL-MODE EDITOR & WEAVE -->
        <section class="lab-panel" aria-label="Dual Mode Markdown and Weave Inspector">
          <div class="lab-panel__head">
            <div>
              <span class="lab-kicker">LAB 02 · SORA-EDITOR &amp; WEAVE CONNECTIONS</span>
              <h2>{{ i18n.t({ en: 'Live Markdown, Interactive Tasks & Weave Preview', zh: '双模式编辑器、任务勾选与 Weave 织链' }) }}</h2>
            </div>

            <button
              type="button"
              class="theme-toggle-btn"
              (click)="darkPreview.set(!darkPreview())"
            >
              <span class="material-symbols-outlined">{{ darkPreview() ? 'light_mode' : 'dark_mode' }}</span>
              <span>{{ darkPreview() ? i18n.t({ en: 'Light Preview', zh: '切回浅色视图' }) : i18n.t({ en: 'Dark Preview', zh: '切换深色视图' }) }}</span>
            </button>
          </div>

          <div class="note-tabs">
            @for (note of notes; track note.id) {
              <button
                type="button"
                class="note-tab"
                [class.is-active]="selectedNoteId() === note.id"
                (click)="selectNote(note.id)"
              >
                {{ note.path }}
              </button>
            }
          </div>

          <div class="editor-grid" [class.is-dark-preview]="darkPreview()">
            <div class="editor-pane">
              <div class="pane-label">
                <span>SOURCE (.MD UTF-8)</span>
                <span>{{ i18n.t({ en: 'Editable raw Markdown', zh: '可编辑纯文本源码' }) }}</span>
              </div>
              <textarea
                [ngModel]="editableMarkdown()"
                (ngModelChange)="editableMarkdown.set($event)"
                rows="13"
                aria-label="Raw Markdown source"
              ></textarea>
            </div>

            <div class="reader-pane">
              <div class="pane-label">
                <span>READING MODE (M3 EXPRESSIVE)</span>
                <span>{{ i18n.t({ en: 'Tap checkboxes or [[links]]', zh: '支持点击任务复选框或双链' }) }}</span>
              </div>

              <h3 class="reader-title">{{ activeNote().title }}</h3>
              <div class="reader-blocks">
                @for (line of parsedLines(); track $index) {
                  @if (line.type === 'heading') {
                    <h4 class="reader-h">{{ line.text }}</h4>
                  } @else if (line.type === 'task') {
                    <label class="reader-task">
                      <input type="checkbox" [checked]="line.checked" (change)="toggleTask($index)" />
                      <span [class.is-done]="line.checked">{{ line.text }}</span>
                    </label>
                  } @else if (line.type === 'quote') {
                    <blockquote class="reader-quote">{{ line.text }}</blockquote>
                  } @else if (line.type === 'code') {
                    <pre class="reader-code"><code>{{ line.text }}</code></pre>
                  } @else if (line.type === 'math') {
                    <div class="reader-math">{{ line.text }}</div>
                  } @else if (line.type === 'tag-row') {
                    <div class="reader-tags">
                      @for (t of line.tags; track t) {
                        <span>{{ t }}</span>
                      }
                    </div>
                  } @else if (line.text) {
                    <p class="reader-p">
                      @for (seg of line.segments; track $index) {
                        @if (seg.linkTarget) {
                          <button type="button" class="wiki-link-btn" (click)="jumpToWikiLink(seg.linkTarget)">
                            [[{{ seg.text }}]]
                          </button>
                        } @else {
                          <span>{{ seg.text }}</span>
                        }
                      }
                    </p>
                  }
                }
              </div>

              <!-- Weave Suggestion Strip -->
              <div class="weave-box">
                <div class="weave-box__head">
                  <span class="material-symbols-outlined">auto_awesome</span>
                  <strong>{{ i18n.t({ en: 'Weave Connections', zh: 'Weave 相关推荐' }) }}</strong>
                </div>
                <div class="weave-suggestions">
                  @for (sug of weaveSuggestions(); track sug.note.id) {
                    <div class="weave-item">
                      <div>
                        <strong>{{ sug.note.title }}</strong>
                        <small>{{ sug.similarity }}% · {{ sug.note.path }}</small>
                      </div>
                      <button type="button" class="weave-insert-btn" (click)="insertWeaveLink(sug.note.title)">
                        + [[{{ sug.note.title }}]]
                      </button>
                    </div>
                  }
                </div>
              </div>
            </div>
          </div>
        </section>

        <!-- LAB 3: LIGHT & DARK ANDROID UI GALLERY -->
        <section class="lab-panel" aria-label="Android Light and Dark Mode Showcase">
          <div class="lab-panel__head">
            <div>
              <span class="lab-kicker">LAB 03 · MATERIAL 3 EXPRESSIVE UI</span>
              <h2>{{ i18n.t({ en: 'Real Device Screens in Light & Dark', zh: 'Android 实机双主题界面展示' }) }}</h2>
            </div>
            <app-liquid-button
              [label]="i18n.t({ en: 'Read Architecture', zh: '查看系统架构' })"
              routerTo="/architecture"
              variant="soft"
              icon="arrow_forward"
            />
          </div>

          <div class="screens-strip">
            @for (shot of deviceShots; track shot.src) {
              <figure class="device-shot-card">
                <img [src]="shot.src" [alt]="i18n.t(shot.label)" loading="lazy" />
                <figcaption>{{ i18n.t(shot.label) }}</figcaption>
              </figure>
            }
          </div>
        </section>
      </main>

      <app-footer />
    </div>
  `,
  styles: [`
    .pg-hero {
      max-width: 92rem;
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: 2rem;
      margin-bottom: 5.6rem;
    }
    .pg-hero h1 {
      font-family: var(--gl-font-sans);
      font-size: clamp(3.4rem, 5.8vw, 6.8rem);
      font-weight: 500;
      line-height: 1.08;
      letter-spacing: -0.025em;
      color: var(--gl-color-ink);
    }
    .pg-lead {
      font-size: 1.9rem;
      line-height: 1.48;
      color: var(--gl-color-ink-muted);
      max-width: 74rem;
    }
    .lab-panel {
      border-radius: 3rem;
      padding: 2.8rem;
      margin-bottom: 4rem;
      background: var(--gl-panel-bg);
      color: var(--gl-color-ink);
      border: 1px solid var(--gl-color-border);
      box-shadow: 0 2rem 5rem rgba(0, 0, 0, 0.06);
      transition: background-color 0.45s ease, color 0.35s ease, border-color 0.35s ease;
    }
    @media (width > 64rem) {
      .lab-panel { padding: 4rem; }
    }
    .lab-panel__head {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      align-items: center;
      gap: 1.6rem;
      margin-bottom: 2.4rem;
    }
    .lab-kicker {
      display: block;
      font-family: var(--gl-font-mono);
      font-size: 1.15rem;
      letter-spacing: 0.08em;
      color: var(--gl-color-ink-subtle);
      margin-bottom: 0.6rem;
    }
    .lab-panel h2 {
      font-family: var(--gl-font-sans);
      font-size: clamp(2.4rem, 3.2vw, 3.4rem);
      font-weight: 500;
      line-height: 1.15;
      color: var(--gl-color-ink);
    }
    .semantic-switch, .theme-toggle-btn {
      display: inline-flex;
      align-items: center;
      gap: 0.9rem;
      padding: 1rem 1.8rem;
      border-radius: 999rem;
      border: 1.5px solid var(--gl-control-border);
      background: var(--gl-panel-inset);
      color: var(--gl-color-ink);
      font-size: 1.4rem;
      font-weight: 500;
      cursor: pointer;
    }
    .semantic-switch.is-on {
      background: #48F08B;
      color: #0F1A14;
      border-color: #48F08B;
    }
    .semantic-switch__dot {
      width: 1rem;
      height: 1rem;
      border-radius: 50%;
      background: currentColor;
    }

    .search-bar-box {
      display: flex;
      align-items: center;
      gap: 1.2rem;
      padding: 1.2rem 2rem;
      border-radius: 999rem;
      background: var(--gl-panel-inset);
      color: var(--gl-color-ink);
      border: 1.5px solid var(--gl-control-border);
    }
    .search-bar-box input {
      flex: 1;
      border: none;
      background: transparent;
      color: var(--gl-color-ink);
      font-size: 1.7rem;
      outline: none;
    }
    .search-bar-box input::placeholder {
      color: var(--gl-color-ink-subtle);
    }
    .clear-btn {
      background: none;
      border: none;
      color: var(--gl-color-ink-muted);
      cursor: pointer;
      display: grid;
      place-items: center;
    }
    .preset-chips {
      display: flex;
      flex-wrap: wrap;
      gap: 0.8rem;
      margin-top: 1.6rem;
    }
    .preset-chip {
      padding: 0.75rem 1.5rem;
      border-radius: 999rem;
      border: 1.5px solid var(--gl-control-border);
      background: transparent;
      color: var(--gl-color-ink);
      font-size: 1.3rem;
      font-weight: 500;
      cursor: pointer;
    }
    .preset-chip.is-active {
      background: var(--gl-cat-accent);
      color: var(--gl-cat-on-accent);
      border-color: var(--gl-cat-accent);
    }
    .preset-insight {
      margin-top: 1.8rem;
      padding: 1.4rem 1.8rem;
      border-radius: 1.6rem;
      background: var(--gl-panel-inset);
      border: 1px solid var(--gl-color-border);
      color: var(--gl-color-ink);
      display: flex;
      align-items: flex-start;
      gap: 1rem;
      font-size: 1.45rem;
    }
    .preset-insight .material-symbols-outlined {
      color: var(--gl-cat-fill);
      flex-shrink: 0;
    }

    .search-layout {
      margin-top: 2.4rem;
      display: grid;
      grid-template-columns: 1fr;
      gap: 2.4rem;
    }
    @media (width > 64rem) {
      .search-layout { grid-template-columns: 1.5fr 0.72fr; align-items: start; }
    }
    .results-grid {
      display: grid;
      grid-template-columns: 1fr;
      gap: 1.4rem;
    }
    @media (width > 48rem) {
      .results-grid { grid-template-columns: 1fr 1fr; }
    }
    .result-card {
      padding: 1.8rem;
      border-radius: 2rem;
      border: 1px solid var(--gl-color-border);
      background: var(--gl-panel-inset);
      color: var(--gl-color-ink);
      display: flex;
      flex-direction: column;
      gap: 1rem;
    }
    .result-card.is-top {
      border-color: #48F08B;
      box-shadow: 0 0 0 1px #48F08B inset;
    }
    .result-card__top {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 1rem;
    }
    .result-card__top h3 { font-size: 1.8rem; font-weight: 500; color: var(--gl-color-ink); }
    .result-path { font-family: var(--gl-font-mono); font-size: 1.15rem; color: var(--gl-color-ink-subtle); }
    .score-pill {
      padding: 0.45rem 0.95rem;
      border-radius: 999rem;
      background: var(--gl-cat-accent-soft);
      color: var(--gl-cat-on-accent-soft);
      font-family: var(--gl-font-mono);
      font-size: 1.15rem;
      font-weight: 500;
      white-space: nowrap;
    }
    .result-card.is-top .score-pill {
      background: #48F08B;
      color: #0F1A14;
    }
    .result-excerpt { font-size: 1.4rem; color: var(--gl-color-ink); line-height: 1.48; }
    .result-meta {
      margin-top: auto;
      display: flex;
      flex-direction: column;
      gap: 0.6rem;
    }
    .result-reason { font-size: 1.25rem; color: var(--gl-color-ink-muted); }
    .result-tags { display: flex; flex-wrap: wrap; gap: 0.6rem; font-family: var(--gl-font-mono); font-size: 1.15rem; color: var(--gl-color-ink-subtle); }

    .empty-results {
      padding: 4rem 2rem;
      border-radius: 2rem;
      border: 1.5px dashed var(--gl-control-border);
      background: var(--gl-panel-inset);
      color: var(--gl-color-ink);
      text-align: center;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 1rem;
    }
    .empty-results p { color: var(--gl-color-ink-muted); max-width: 48rem; }
    .empty-results .material-symbols-outlined { font-size: 4rem; color: var(--gl-color-ink-subtle); }
    .phone-compare-card {
      border-radius: 2.2rem;
      overflow: hidden;
      border: 1px solid var(--gl-color-border);
      background: #141418;
      color: #F5F2EC;
    }
    .phone-compare-card img { width: 100%; display: block; aspect-ratio: 9 / 17.5; object-fit: cover; object-position: top; }
    .phone-compare-caption { padding: 1.4rem; display: flex; flex-direction: column; gap: 0.4rem; font-size: 1.3rem; color: #CFCBC3; }
    .phone-compare-caption strong { font-family: var(--gl-font-mono); font-size: 1.2rem; color: #6BFFAA; }

    .note-tabs {
      display: flex;
      flex-wrap: wrap;
      gap: 0.8rem;
      margin-bottom: 2rem;
    }
    .note-tab {
      padding: 0.8rem 1.4rem;
      border-radius: 999rem;
      border: 1.5px solid var(--gl-control-border);
      background: transparent;
      color: var(--gl-color-ink);
      font-family: var(--gl-font-mono);
      font-size: 1.2rem;
      cursor: pointer;
    }
    .note-tab.is-active {
      background: var(--gl-cat-accent);
      color: var(--gl-cat-on-accent);
      border-color: var(--gl-cat-accent);
    }

    .editor-grid {
      display: grid;
      grid-template-columns: 1fr;
      gap: 2rem;
    }
    @media (width > 58rem) {
      .editor-grid { grid-template-columns: 1fr 1fr; }
    }
    .editor-pane, .reader-pane {
      border-radius: 2.2rem;
      padding: 2rem;
      border: 1px solid rgba(26, 26, 26, 0.14);
      background: #FFFFFF;
      color: #1A1A1A;
      display: flex;
      flex-direction: column;
      gap: 1.4rem;
    }
    .editor-grid.is-dark-preview .editor-pane,
    .editor-grid.is-dark-preview .reader-pane {
      background: #16161B;
      color: #F2F0EC;
      border-color: rgba(255, 255, 255, 0.16);
    }
    .pane-label {
      display: flex;
      justify-content: space-between;
      font-family: var(--gl-font-mono);
      font-size: 1.1rem;
      color: #52504C;
    }
    .editor-grid.is-dark-preview .pane-label {
      color: #B3AFA7;
    }
    .editor-pane textarea {
      width: 100%;
      min-height: 28rem;
      border: none;
      background: transparent;
      color: inherit;
      font-family: var(--gl-font-mono);
      font-size: 1.35rem;
      line-height: 1.6;
      resize: vertical;
      outline: none;
    }
    .reader-title { font-family: var(--gl-font-sans); font-size: 2.6rem; font-weight: 500; }
    .reader-blocks { display: flex; flex-direction: column; gap: 0.9rem; font-size: 1.5rem; }
    .reader-h { font-size: 1.85rem; font-weight: 500; margin-top: 0.6rem; }
    .reader-task { display: flex; align-items: center; gap: 0.9rem; cursor: pointer; }
    .reader-task .is-done { text-decoration: line-through; color: #6F6C66; }
    .editor-grid.is-dark-preview .reader-task .is-done { color: #9E9B95; }
    .reader-quote { padding-left: 1.4rem; border-left: 3px solid #1358C7; color: #3D3B38; font-style: italic; }
    .editor-grid.is-dark-preview .reader-quote { border-left-color: #8AB4F8; color: #D4D0C8; }
    .reader-code, .reader-math {
      padding: 1.2rem;
      border-radius: 1.2rem;
      background: #F4F1EB;
      color: #1A1A1A;
      font-family: var(--gl-font-mono);
      font-size: 1.25rem;
      overflow-x: auto;
    }
    .editor-grid.is-dark-preview .reader-code,
    .editor-grid.is-dark-preview .reader-math {
      background: #23232A;
      color: #F2F0EC;
    }
    .reader-tags { display: flex; gap: 0.8rem; font-family: var(--gl-font-mono); font-size: 1.25rem; color: #1358C7; }
    .editor-grid.is-dark-preview .reader-tags { color: #8AB4F8; }
    .wiki-link-btn {
      background: #E8F0FE;
      border: none;
      border-radius: 0.6rem;
      padding: 0.15rem 0.55rem;
      color: #1358C7;
      font: inherit;
      font-weight: 500;
      cursor: pointer;
    }
    .editor-grid.is-dark-preview .wiki-link-btn {
      background: rgba(138, 180, 248, 0.18);
      color: #8AB4F8;
    }

    .weave-box {
      margin-top: auto;
      padding: 1.4rem;
      border-radius: 1.6rem;
      background: #F4F1EB;
      color: #1A1A1A;
    }
    .editor-grid.is-dark-preview .weave-box {
      background: #222229;
      color: #F2F0EC;
    }
    .weave-box__head { display: flex; align-items: center; gap: 0.7rem; margin-bottom: 1rem; font-size: 1.4rem; }
    .weave-suggestions { display: flex; flex-direction: column; gap: 0.8rem; }
    .weave-item {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 1rem;
      font-size: 1.35rem;
    }
    .weave-item small { display: block; color: #52504C; font-family: var(--gl-font-mono); font-size: 1.1rem; }
    .editor-grid.is-dark-preview .weave-item small { color: #B3AFA7; }
    .weave-insert-btn {
      padding: 0.55rem 1.1rem;
      border-radius: 999rem;
      border: 1.5px solid currentColor;
      background: transparent;
      color: inherit;
      font-family: var(--gl-font-mono);
      font-size: 1.15rem;
      cursor: pointer;
    }

    .screens-strip {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(20rem, 1fr));
      gap: 2rem;
    }
    .device-shot-card {
      border-radius: 2.2rem;
      overflow: hidden;
      border: 1px solid var(--gl-color-border);
      background: #141418;
      color: #F5F2EC;
    }
    .device-shot-card img { width: 100%; display: block; aspect-ratio: 9 / 19; object-fit: cover; object-position: top; }
    .device-shot-card figcaption { padding: 1.2rem 1.4rem; font-size: 1.35rem; color: #F5F2EC; }
  `],
})
export class PlaygroundPageComponent {
  readonly i18n = inject(I18nService);
  readonly notes = SAMPLE_VAULT_NOTES;
  readonly presets = PRESET_QUERIES;

  readonly semanticEnabled = signal(true);
  readonly query = signal('drink to make at home');
  readonly darkPreview = signal(false);
  readonly selectedNoteId = signal(SAMPLE_VAULT_NOTES[3].id);
  readonly editableMarkdown = signal(SAMPLE_VAULT_NOTES[3].markdown);

  readonly deviceShots = [
    { src: 'assets/screenshots/home.png', label: { en: 'Vault Home (Light)', zh: '首页（浅色）' } },
    { src: 'assets/screenshots/dark-home.png', label: { en: 'Vault Home (Dark)', zh: '首页（深色）' } },
    { src: 'assets/screenshots/note-read.png', label: { en: 'RaTeX & Backlinks (Light)', zh: '公式与反链（浅色）' } },
    { src: 'assets/screenshots/dark-read.png', label: { en: 'RaTeX & Backlinks (Dark)', zh: '公式与反链（深色）' } },
    { src: 'assets/screenshots/note-edit.png', label: { en: 'Sora Source Editor', zh: 'Sora 源码编辑器' } },
    { src: 'assets/screenshots/weave.png', label: { en: 'Weave Sheet', zh: 'Weave 智能织链' } },
  ];

  readonly activeNote = computed(
    () => this.notes.find((n) => n.id === this.selectedNoteId()) ?? this.notes[0]
  );

  readonly activePreset = computed(() => {
    const q = this.query().trim().toLowerCase();
    return this.presets.find((p) => p.query.toLowerCase() === q) ?? null;
  });

  readonly searchResults = computed<SearchResultItem[]>(() => {
    const raw = this.query().trim();
    if (!raw) {
      return this.notes.map((note) => ({
        note,
        score: 1,
        reason: this.i18n.t({ en: 'All vault notes', zh: '全部示例笔记' }),
        matchedSnippet: this.i18n.t(note.excerpt),
      }));
    }

    const q = raw.toLowerCase();
    const isSemantic = this.semanticEnabled();
    const preset = this.activePreset();

    if (isSemantic && preset) {
      return preset.semanticOrder.map((entry) => {
        const note = this.notes.find((n) => n.id === entry.noteId)!;
        return {
          note,
          score: entry.score,
          reason: this.i18n.t(entry.reason),
          matchedSnippet: this.i18n.t(note.excerpt),
        };
      });
    }

    const tokens = q.split(/\s+/).filter((t) => t.length >= 2);
    const items: SearchResultItem[] = [];

    for (const note of this.notes) {
      const hay = `${note.title}\n${note.markdown}\n${note.tags.join(' ')}`.toLowerCase();
      const exactHit = hay.includes(q) || (tokens.length > 0 && tokens.every((t) => hay.includes(t)));
      if (!isSemantic) {
        if (exactHit) {
          items.push({
            note,
            score: 1,
            reason: this.i18n.t({ en: 'Exact substring / tag match', zh: '标题/正文/标签精确匹配' }),
            matchedSnippet: this.i18n.t(note.excerpt),
          });
        }
      } else {
        // Semantic heuristic over sample concepts + text
        let overlap = 0;
        for (const concept of note.semanticConcepts) {
          if (q.includes(concept) || tokens.some((t) => concept.includes(t) || t.includes(concept))) {
            overlap += 1;
          }
        }
        const score = exactHit ? 0.92 : Math.min(0.86, overlap * 0.28);
        if (score > 0.2) {
          items.push({
            note,
            score,
            reason: exactHit
              ? this.i18n.t({ en: 'Keyword + semantic boost', zh: '关键词 + 语义双信号匹配' })
              : this.i18n.t({ en: 'On-device semantic similarity', zh: '端侧语义概念相似' }),
            matchedSnippet: this.i18n.t(note.excerpt),
          });
        }
      }
    }

    return items.sort((a, b) => b.score - a.score);
  });

  readonly parsedLines = computed(() => {
    const rawLines = this.editableMarkdown().split('\n');
    const out: {
      type: 'heading' | 'task' | 'quote' | 'code' | 'math' | 'tag-row' | 'para';
      text: string;
      checked?: boolean;
      tags?: string[];
      segments?: { text: string; linkTarget?: string }[];
    }[] = [];

    let inCode = false;
    let inMath = false;
    let buf: string[] = [];

    for (const line of rawLines) {
      if (line.trim().startsWith('```')) {
        if (!inCode) {
          inCode = true;
          buf = [];
        } else {
          out.push({ type: 'code', text: buf.join('\n') });
          inCode = false;
        }
        continue;
      }
      if (inCode) {
        buf.push(line);
        continue;
      }
      if (line.trim() === '$$') {
        if (!inMath) {
          inMath = true;
          buf = [];
        } else {
          out.push({ type: 'math', text: buf.join('\n') });
          inMath = false;
        }
        continue;
      }
      if (inMath) {
        buf.push(line);
        continue;
      }

      if (line.startsWith('## ')) {
        out.push({ type: 'heading', text: line.slice(3) });
      } else if (/^- \[( |x)\] /.test(line)) {
        out.push({ type: 'task', checked: line[3] === 'x', text: line.slice(6) });
      } else if (line.startsWith('> ')) {
        out.push({ type: 'quote', text: line.slice(2) });
      } else if (/^(#[A-Za-z0-9_\-\u4e00-\u9fa5]+\s*)+$/.test(line.trim())) {
        out.push({ type: 'tag-row', text: line, tags: line.trim().split(/\s+/) });
      } else {
        const segments: { text: string; linkTarget?: string }[] = [];
        const regex = /\[\[([^\]|]+)(?:\|([^\]]+))?\]\]/g;
        let last = 0;
        let match: RegExpExecArray | null;
        while ((match = regex.exec(line)) !== null) {
          if (match.index > last) {
            segments.push({ text: line.slice(last, match.index) });
          }
          segments.push({ text: match[2] ?? match[1], linkTarget: match[1] });
          last = regex.lastIndex;
        }
        if (last < line.length) {
          segments.push({ text: line.slice(last) });
        }
        out.push({ type: 'para', text: line, segments });
      }
    }
    return out;
  });

  readonly weaveSuggestions = computed(() => {
    const cur = this.activeNote();
    return this.notes
      .filter((n) => n.id !== cur.id)
      .slice(0, 3)
      .map((n, idx) => ({
        note: n,
        similarity: 78 - idx * 9,
      }));
  });

  selectNote(id: string): void {
    const found = this.notes.find((n) => n.id === id);
    if (!found) return;
    this.selectedNoteId.set(id);
    this.editableMarkdown.set(found.markdown);
  }

  toggleTask(parsedIndex: number): void {
    const lines = this.editableMarkdown().split('\n');
    let taskCounter = 0;
    const targetTaskOrdinal = this.parsedLines()
      .slice(0, parsedIndex + 1)
      .filter((l) => l.type === 'task').length - 1;

    for (let i = 0; i < lines.length; i++) {
      if (/^- \[( |x)\] /.test(lines[i])) {
        if (taskCounter === targetTaskOrdinal) {
          const checked = lines[i][3] === 'x';
          lines[i] = `- [${checked ? ' ' : 'x'}] ` + lines[i].slice(6);
          break;
        }
        taskCounter++;
      }
    }
    this.editableMarkdown.set(lines.join('\n'));
  }

  jumpToWikiLink(targetTitle: string): void {
    const hit = this.notes.find((n) => n.title.toLowerCase() === targetTitle.toLowerCase());
    if (hit) {
      this.selectNote(hit.id);
    }
  }

  insertWeaveLink(targetTitle: string): void {
    const token = `[[${targetTitle}]]`;
    if (this.editableMarkdown().includes(token)) return;
    this.editableMarkdown.update((md) => `${md.trimEnd()}\n\nRelated: ${token}`);
  }
}
