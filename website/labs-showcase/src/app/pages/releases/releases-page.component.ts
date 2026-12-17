import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { BiText, I18nService } from '../../core/i18n.service';
import { GITHUB_URL, RELEASES_URL } from '../../core/looma-data';
import { FooterComponent } from '../../shared/footer.component';
import { HeaderComponent } from '../../shared/header.component';
import { LiquidButtonComponent } from '../../shared/liquid-button.component';
import { ShapesBgComponent } from '../../shared/shapes-bg.component';

interface ReleaseEntry {
  version: string;
  date: string;
  tag: BiText;
  summary: BiText;
  highlights: BiText[];
}

const RELEASES: ReleaseEntry[] = [
  {
    version: 'v0.4.0',
    date: '2026-12-09',
    tag: { en: 'Current Release', zh: '当前主线版本' },
    summary: {
      en: 'Streamlined feature-first architecture with Baseline Profiles, automated module & typography checks, and CPU-only LiteRT-LM semantic search.',
      zh: '重构为模块化分层架构并引入启动基线配置、自动化边界与字体令牌检查，聚焦纯端侧 CPU 语义检索。',
    },
    highlights: [
      { en: 'Feature-first core/* and feature/* package layout with verifyFeatureBoundaries', zh: '采用 core/* 与 feature/* 分层架构并通过 Gradle 自动检查模块边界' },
      { en: 'Added :baselineprofile startup and rendering profiles + fixed lazy-layout recompositions', zh: '新增 :baselineprofile 模块优化冷启动与列表滑动性能' },
      { en: 'Raised minSdk to Android 9.0 (API 28) and simplified semantic search to CPU-only LiteRT-LM', zh: '最低支持 Android 9.0 (API 28)，移除 Firebase 依赖' },
      { en: 'Omitted legacy Ask agent and two-way S3/R2 sync to keep the app lean; S3 image bed remains active', zh: '精简移除旧版 Ask Agent 与双向云同步，保留 S3 图床并保持轻快专注' },
    ],
  },
  {
    version: 'v0.3.0',
    date: '2026-11-30',
    tag: { en: 'Legacy', zh: '历史版本' },
    summary: {
      en: 'Trimmed release APK to arm64-v8a (cutting binary from 72 MB to 30 MB) and improved search & tool handling.',
      zh: 'Release APK 仅保留 arm64-v8a 原生库（体积从 72 MB 降至 30 MB），优化检索与工具健壮性。',
    },
    highlights: [
      { en: 'arm64-v8a native packaging optimization', zh: 'arm64-v8a 单架构包体瘦身优化' },
      { en: 'Improved keyword_search and tool error recovery', zh: '增强关键词搜索与容错体验' },
    ],
  },
  {
    version: 'v0.2.0',
    date: '2026-11-30',
    tag: { en: 'Legacy', zh: '历史版本' },
    summary: {
      en: 'Introduced on-device EmbeddingGemma semantic search, Weave connections, sora-editor, S3 image bed, predictive back, and shared element transitions.',
      zh: '首次引入 EmbeddingGemma 端侧语义检索、Weave 相关笔记推荐、sora-editor 源码编辑与 S3 图床。',
    },
    highlights: [
      { en: 'Background semantic indexing with WorkManager', zh: 'WorkManager 后台语义分段索引' },
      { en: 'Weave connections with [[link]] preview insertion', zh: 'Weave 推荐与插入预览' },
      { en: 'Predictive back, edge-to-edge, and About screen', zh: '预测性返回、边到边布局与关于页面' },
    ],
  },
  {
    version: 'v0.1.0',
    date: '2026-11-14',
    tag: { en: 'Initial', zh: '首个版本' },
    summary: {
      en: 'First local-first Android Markdown vault with Obsidian syntax, backlinks, rename relinking, RaTeX math, trash, conflict copies, and EN/ZH UI.',
      zh: '首个本地优先 Android Markdown 笔记版本，支持双链、反链、重命名同步改链、LaTeX 公式、回收站与中英文界面。',
    },
    highlights: [
      { en: 'Plain UTF-8 .md files with Obsidian compatibility', zh: '纯 UTF-8 .md 文件与 Obsidian 语法兼容' },
      { en: 'Material 3 Expressive with Dynamic Color & preset palettes', zh: 'Material 3 Expressive 动态取色与预设主题' },
    ],
  },
];

@Component({
  selector: 'app-releases-page',
  standalone: true,
  imports: [HeaderComponent, ShapesBgComponent, LiquidButtonComponent, FooterComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="gl-page-shell gl-cat-create">
      <app-header />
      <app-shapes-bg category="create" />

      <main class="gl-subpage-main">
        <header class="rel-hero">
          <span class="gl-pill-badge">v0.4.0 · GPL-3.0 · ANDROID 9.0+</span>
          <h1 class="gl-difference-ink">
            {{ i18n.t({
              en: 'Built in Kotlin & Jetpack Compose. Open source under GPL-3.0.',
              zh: '基于 Kotlin 与 Jetpack Compose 构建，以 GPL-3.0 协议开源。'
            }) }}
          </h1>
          <div class="rel-cta-row">
            <app-liquid-button
              [label]="i18n.t({ en: 'Download APK on GitHub', zh: '前往 GitHub 下载 APK' })"
              [href]="releasesUrl"
              variant="dark"
              icon="download"
            />
            <app-liquid-button
              [label]="i18n.t({ en: 'Browse Source Repo', zh: '浏览源码仓库' })"
              [href]="githubUrl"
              variant="soft"
              icon="code"
            />
          </div>
        </header>

        <!-- Build from Source -->
        <section class="build-panel">
          <div class="build-panel__head">
            <div>
              <span class="gl-pill-badge">JDK 25 · ANDROID SDK PLATFORM 37</span>
              <h2>{{ i18n.t({ en: 'Build & Verify From Source', zh: '从源码构建与验证' }) }}</h2>
            </div>
            <button type="button" class="copy-btn" (click)="copyBuildCmd()">
              <span class="material-symbols-outlined">{{ copied() ? 'check' : 'content_copy' }}</span>
              <span>{{ copied() ? i18n.t({ en: 'Copied!', zh: '已复制' }) : i18n.t({ en: 'Copy commands', zh: '复制命令' }) }}</span>
            </button>
          </div>
          <pre class="build-code"><code>{{ buildCommands }}</code></pre>
          <p class="build-note">
            {{ i18n.t({
              en: 'APK output: android/app/build/outputs/apk/debug/app-debug.apk. ./gradlew check runs Lint, verifyTypography, and verifyFeatureBoundaries.',
              zh: 'Debug APK 输出位于 android/app/build/outputs/apk/debug/app-debug.apk；./gradlew check 会自动执行 Lint、字体令牌与模块边界检查。'
            }) }}
          </p>
        </section>

        <!-- Tech Stack Grid -->
        <section class="stack-section">
          <h2>{{ i18n.t({ en: 'Core Stack', zh: '核心技术栈' }) }}</h2>
          <div class="stack-chips">
            @for (item of techStack; track item) {
              <span class="stack-chip">{{ item }}</span>
            }
          </div>
        </section>

        <!-- Release Timeline -->
        <section class="timeline-section">
          <h2>{{ i18n.t({ en: 'Changelog Timeline', zh: '版本演进记录' }) }}</h2>
          <div class="timeline-list">
            @for (rel of releases; track rel.version) {
              <article class="release-card" [class.is-latest]="rel.version === 'v0.4.0'">
                <div class="release-card__head">
                  <div class="release-ver">
                    <h3>{{ rel.version }}</h3>
                    <span class="release-date">{{ rel.date }}</span>
                  </div>
                  <span class="gl-pill-badge">{{ i18n.t(rel.tag) }}</span>
                </div>
                <p class="release-summary">{{ i18n.t(rel.summary) }}</p>
                <ul class="release-highlights">
                  @for (h of rel.highlights; track $index) {
                    <li>{{ i18n.t(h) }}</li>
                  }
                </ul>
              </article>
            }
          </div>
        </section>
      </main>

      <app-footer />
    </div>
  `,
  styles: [`
    .rel-hero {
      max-width: 92rem;
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: 2.2rem;
      margin-bottom: 5.6rem;
    }
    .rel-hero h1 {
      font-family: var(--gl-font-sans);
      font-size: clamp(3.4rem, 5.8vw, 6.8rem);
      font-weight: 500;
      line-height: 1.08;
      letter-spacing: -0.025em;
      color: var(--gl-color-ink);
    }
    .rel-cta-row { display: flex; flex-wrap: wrap; gap: 1.4rem; }

    .build-panel {
      padding: 3rem;
      border-radius: 2.8rem;
      background: #1A1A1E;
      color: #F5F2EC;
      margin-bottom: 5.2rem;
    }
    .build-panel .gl-pill-badge {
      background: rgba(255, 189, 249, 0.16);
      color: #FFE3FC;
      border-color: rgba(255, 189, 249, 0.36);
    }
    .build-panel__head {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      align-items: center;
      gap: 1.6rem;
      margin-bottom: 2rem;
    }
    .build-panel h2 { font-family: var(--gl-font-sans); font-size: 2.8rem; margin-top: 1rem; color: #F5F2EC; }
    .copy-btn {
      display: inline-flex;
      align-items: center;
      gap: 0.7rem;
      padding: 0.9rem 1.8rem;
      border-radius: 999rem;
      border: 1.5px solid rgba(255, 255, 255, 0.34);
      background: rgba(255, 255, 255, 0.06);
      color: #F5F2EC;
      font-size: 1.35rem;
      cursor: pointer;
    }
    .copy-btn:hover { background: rgba(255, 255, 255, 0.16); }
    .build-code {
      padding: 2rem;
      border-radius: 1.8rem;
      background: #0d0d10;
      font-family: var(--gl-font-mono);
      font-size: 1.35rem;
      line-height: 1.65;
      overflow-x: auto;
      color: #6BFFAA;
    }
    .build-note { margin-top: 1.6rem; font-size: 1.4rem; color: #CFCBC3; }

    .stack-section, .timeline-section { margin-bottom: 5.2rem; }
    .stack-section h2, .timeline-section h2 {
      font-family: var(--gl-font-sans);
      font-size: clamp(2.6rem, 3.6vw, 3.8rem);
      font-weight: 500;
      margin-bottom: 2.2rem;
      color: var(--gl-color-ink);
    }
    .stack-chips { display: flex; flex-wrap: wrap; gap: 1rem; }
    .stack-chip {
      padding: 1rem 1.8rem;
      border-radius: 999rem;
      background: #FFFFFF;
      color: #1A1A1A;
      border: 1px solid var(--gl-color-border);
      font-family: var(--gl-font-mono);
      font-size: 1.35rem;
    }

    .timeline-list { display: grid; grid-template-columns: 1fr; gap: 2rem; }
    .release-card {
      padding: 2.8rem;
      border-radius: 2.6rem;
      background: #FFFFFF;
      color: #1A1A1A;
      border: 1px solid var(--gl-color-border);
    }
    .release-card.is-latest {
      border: 2px solid #1A1A1A;
    }
    .release-card__head {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 1.2rem;
      margin-bottom: 1.2rem;
    }
    .release-ver { display: flex; align-items: baseline; gap: 1.4rem; }
    .release-ver h3 { font-family: var(--gl-font-sans); font-size: 2.8rem; font-weight: 500; color: #1A1A1A; }
    .release-date { font-family: var(--gl-font-mono); font-size: 1.3rem; color: var(--gl-color-ink-subtle); }
    .release-summary { font-size: 1.6rem; margin-bottom: 1.4rem; color: #2D262D; }
    .release-highlights {
      display: flex;
      flex-direction: column;
      gap: 0.8rem;
      padding-left: 1.8rem;
      list-style: disc;
      font-size: 1.45rem;
      color: #4A3D49;
    }
  `],
})
export class ReleasesPageComponent {
  readonly i18n = inject(I18nService);
  readonly githubUrl = GITHUB_URL;
  readonly releasesUrl = RELEASES_URL;
  readonly releases = RELEASES;
  readonly copied = signal(false);

  readonly techStack = [
    'Kotlin 2.4',
    'Jetpack Compose 1.13',
    'Material 3 Expressive 1.5.0',
    'Navigation 3',
    'Room',
    'DataStore',
    'WorkManager',
    'Ktor + AWS SigV4',
    'sora-editor',
    'multiplatform-markdown-renderer',
    'RaTeX',
    'Coil 3',
    'litertlm-android (CPU)',
    'Baseline Profiles',
  ];

  readonly buildCommands = `git clone https://github.com/POLARIS0824/HUST-Software-Engineering-Project.git looma
cd looma/android
./gradlew assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew check`;

  async copyBuildCmd(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.buildCommands);
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 1800);
    } catch {
      // Ignore clipboard failures in restricted environments
    }
  }
}
