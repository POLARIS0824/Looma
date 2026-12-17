import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { BiText, I18nService } from '../../core/i18n.service';
import { FooterComponent } from '../../shared/footer.component';
import { HeaderComponent } from '../../shared/header.component';
import { LiquidButtonComponent } from '../../shared/liquid-button.component';
import { ShapesBgComponent } from '../../shared/shapes-bg.component';

interface ArchNode {
  id: string;
  layer: 'nav' | 'feature' | 'core' | 'storage';
  title: string;
  subtitle: BiText;
  rules: BiText[];
}

interface FaqItem {
  id: string;
  q: BiText;
  a: BiText;
}

const ARCH_NODES: ArchNode[] = [
  {
    id: 'navigation',
    layer: 'nav',
    title: 'navigation/',
    subtitle: { en: 'LoomaRoute · LoomaNavGraph · LoomaNavigationRail', zh: 'Navigation 3 路由定义与自适应导航栏' },
    rules: [
      { en: '@Serializable routes: VaultSetup, Home, Trash, Settings, About, ImageBedSettings, SemanticSearchSettings, Note', zh: '@Serializable 路由：VaultSetup、Home、Trash、Settings、About 等' },
      { en: 'Three top-level destinations: Notes, Trash, and Settings', zh: '三个顶层导航目的地：Notes、Trash 与 Settings' },
    ],
  },
  {
    id: 'feature',
    layer: 'feature',
    title: 'feature/*',
    subtitle: { en: 'home · note · search · imagebed · settings · vault', zh: '功能模块层（各自暴露单一 StateFlow 与 api/ 接口）' },
    rules: [
      { en: 'Cross-feature imports allowed ONLY through feature/*/api/ (enforced by verifyFeatureBoundaries)', zh: '功能模块之间仅能通过 api/ 包互相调用（由 verifyFeatureBoundaries 强制检查）' },
      { en: 'Unidirectional data flow: ViewModels emit StateFlow, events flow up', zh: '严格的单向数据流 MVVM：事件向上、StateFlow 向下' },
    ],
  },
  {
    id: 'core',
    layer: 'core',
    title: 'core/*',
    subtitle: { en: 'note · index · vault · markdown · localmodel · s3 · security · ui', zh: '共享核心层（不含任何 feature/* 依赖）' },
    rules: [
      { en: 'core/markdown/ cannot import android.* or androidx.* so parser tests run fast on JVM', zh: 'core/markdown/ 严禁依赖 android.* / androidx.*，确保在 JVM 上极速单测' },
      { en: 'verifyTypography forbids hardcoded fontSize/fontWeight outside core/ui/theme and core/ui/markdown', zh: 'verifyTypography 静态校验禁止在主题与渲染器外硬编码字体样式' },
    ],
  },
  {
    id: 'storage',
    layer: 'storage',
    title: 'Files + Indexes',
    subtitle: { en: '*.md Source of Truth · Room · PassageVectorStore SQLite', zh: '*.md 磁盘文件唯一真源 · Room 缓存 · 独立向量库' },
    rules: [
      { en: 'Room (looma_index.db & looma_search.db) holds only rebuildable metadata, history, and Weave feedback', zh: 'Room 仅缓存文件元数据、搜索历史与 Weave 反馈，索引随时可从文件重建' },
      { en: '768-dim EmbeddingGemma 2 vectors live in PassageVectorStore SQLite—isolated from Room migrations', zh: '768 维语义向量独立存于 PassageVectorStore SQLite，模型升级无需 Room 迁移' },
    ],
  },
];

const FAQ_ITEMS: FaqItem[] = [
  {
    id: 'all-files',
    q: { en: 'Why does Looma need all-files access?', zh: '为什么 Looma 需要“所有文件访问”权限？' },
    a: {
      en: 'Looma reads and writes .md files in place with java.io.File so Obsidian, Syncthing, and Git see the exact same folder. Looma only touches the folder you connect.',
      zh: 'Looma 使用 java.io.File 原地读写 .md 文件，从而让 Obsidian、Syncthing 和 Git 看到同一份文件。应用只会操作你选中的文件夹。',
    },
  },
  {
    id: 'privacy',
    q: { en: 'Does Looma send my notes anywhere?', zh: 'Looma 会把我的笔记上传到云端吗？' },
    a: {
      en: 'No. There is no account system and no analytics. Network calls happen only when you opt in to download EmbeddingGemma 2 (~165 MB from Hugging Face, verified with SHA-256) or upload an image to your S3 image bed.',
      zh: '不会。Looma 没有账号系统也没有统计埋点。仅当你主动下载 EmbeddingGemma 2 模型（约 165 MB，SHA-256 校验）或启用自配置 S3 图床时才会发起网络请求。',
    },
  },
  {
    id: 'conflict',
    q: { en: 'Why did a "conflicted copy" file appear?', zh: '为什么目录里会出现 conflicted copy 冲突副本？' },
    a: {
      en: 'Before writing, NoteFileStore checks the SHA-256 hash read when opening the note. If another app or sync tool modified the file concurrently, Looma preserves both versions instead of silently overwriting.',
      zh: '保存前 NoteFileStore 会比对读取时的 SHA-256 哈希。如果其他同步工具或应用在此期间修改了文件，Looma 会另存冲突副本，两份内容都保留。',
    },
  },
  {
    id: 'trash',
    q: { en: 'Where do deleted notes go?', zh: '删除的笔记去哪了？' },
    a: {
      en: 'Deleted notes move to .looma/trash/ inside your vault folder. You can restore or permanently delete them from the Trash screen.',
      zh: '删除的笔记会移入笔记库内的 .looma/trash/ 目录，可在“回收站”页面单篇还原或彻底清空。',
    },
  },
];

@Component({
  selector: 'app-architecture-page',
  standalone: true,
  imports: [HeaderComponent, ShapesBgComponent, LiquidButtonComponent, FooterComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="gl-page-shell gl-cat-learn">
      <app-header />
      <app-shapes-bg category="learn" />

      <main class="gl-subpage-main">
        <header class="arch-hero">
          <span class="gl-pill-badge">
            {{ i18n.t({ en: 'ARCHITECTURE & SAFE WRITES', zh: '系统架构与安全写入' }) }}
          </span>
          <h1 class="gl-difference-ink">
            {{ i18n.t({
              en: 'Files are the source of truth.',
              zh: '磁盘上的文件才是唯一事实来源。'
            }) }}
          </h1>
          <p class="arch-lead">
            {{ i18n.t({
              en: 'Room, DataStore, and PassageVectorStore are purely derived indexes. Most of Looma’s storage layer exists to make external Obsidian, Syncthing, and Git edits completely safe.',
              zh: 'Room、DataStore 与向量库只是可随时重建的派生索引。Looma 存储层的核心职责，就是确保外部编辑与并发写入绝对安全。'
            }) }}
          </p>
        </header>

        <!-- Interactive Architecture Boundary Explorer -->
        <section class="arch-section">
          <h2>{{ i18n.t({ en: 'Enforced Module Boundaries', zh: '自动检查的模块化分层' }) }}</h2>
          <div class="arch-grid">
            <div class="arch-stack">
              @for (node of nodes; track node.id) {
                <button
                  type="button"
                  class="arch-node"
                  [class.is-active]="selectedNodeId() === node.id"
                  (click)="selectedNodeId.set(node.id)"
                >
                  <span class="arch-node__title">{{ node.title }}</span>
                  <span class="arch-node__sub">{{ i18n.t(node.subtitle) }}</span>
                </button>
              }
            </div>

            <div class="arch-detail-card">
              <span class="gl-pill-badge">{{ selectedNode().layer.toUpperCase() }} LAYER</span>
              <h3>{{ selectedNode().title }}</h3>
              <p class="arch-detail-sub">{{ i18n.t(selectedNode().subtitle) }}</p>
              <ul class="arch-rules">
                @for (rule of selectedNode().rules; track $index) {
                  <li>
                    <span class="material-symbols-outlined">verified</span>
                    <span>{{ i18n.t(rule) }}</span>
                  </li>
                }
              </ul>
              <div class="arch-actions">
                <app-liquid-button
                  [label]="i18n.t({ en: 'See v0.4.0 Gradle Checks', zh: '查看构建与静态检查' })"
                  routerTo="/releases"
                  variant="dark"
                  icon="arrow_forward"
                />
              </div>
            </div>
          </div>
        </section>

        <!-- 3 Safe Write Mechanisms -->
        <section class="arch-section">
          <h2>{{ i18n.t({ en: 'Three Guarantees Against Data Loss', zh: '三重安全写入机制' }) }}</h2>
          <div class="safety-grid">
            <article class="safety-card">
              <span class="safety-num">01</span>
              <h3>VaultWriteCoordinator</h3>
              <p>
                {{ i18n.t({
                  en: 'Assigns a dedicated Mutex per canonical vault path. Writes execute in Dispatchers.IO + NonCancellable so leaving a screen never aborts a file save.',
                  zh: '为每个规范化笔记库路径分配独立 Mutex 锁，写入在 Dispatchers.IO + NonCancellable 中执行，离开页面也不会写到一半中断。'
                }) }}
              </p>
            </article>
            <article class="safety-card">
              <span class="safety-num">02</span>
              <h3>NoteRevision SHA-256</h3>
              <p>
                {{ i18n.t({
                  en: 'Verifies the on-disk SHA-256 byte hash before saving. If Obsidian or Syncthing changed the file concurrently, Looma saves a conflict copy and keeps both.',
                  zh: '落盘前校验读取时的 SHA-256 文件哈希。如果外部同步工具同时修改了该文件，Looma 会创建冲突副本并保留双方内容。'
                }) }}
              </p>
            </article>
            <article class="safety-card">
              <span class="safety-num">03</span>
              <h3>VaultRelocation Journal</h3>
              <p>
                {{ i18n.t({
                  en: 'Renaming or moving notes rewrites links across files. A plan is persisted in .looma/operations/ first so crash recovery finishes pending relinks cleanly.',
                  zh: '重命名或移动笔记需批量改写引用链接。操作前先将计划写入 .looma/operations/ 日志，崩溃重启后自动续传。'
                }) }}
              </p>
            </article>
          </div>
        </section>

        <!-- FAQ Accordion -->
        <section class="arch-section">
          <h2>{{ i18n.t({ en: 'Frequently Asked Questions', zh: '常见问题解答' }) }}</h2>
          <div class="faq-list">
            @for (item of faqs; track item.id) {
              <div class="faq-item" [class.is-open]="openFaqId() === item.id">
                <button
                  type="button"
                  class="faq-trigger"
                  [attr.aria-expanded]="openFaqId() === item.id"
                  (click)="toggleFaq(item.id)"
                >
                  <span>{{ i18n.t(item.q) }}</span>
                  <span class="material-symbols-outlined">{{ openFaqId() === item.id ? 'remove' : 'add' }}</span>
                </button>
                @if (openFaqId() === item.id) {
                  <p class="faq-answer">{{ i18n.t(item.a) }}</p>
                }
              </div>
            }
          </div>
        </section>
      </main>

      <app-footer />
    </div>
  `,
  styles: [`
    .arch-hero {
      max-width: 90rem;
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: 2rem;
      margin-bottom: 6rem;
    }
    .arch-hero h1 {
      font-family: var(--gl-font-sans);
      font-size: clamp(3.4rem, 5.8vw, 6.8rem);
      font-weight: 500;
      line-height: 1.08;
      letter-spacing: -0.025em;
      color: var(--gl-color-ink);
    }
    .arch-lead { font-size: 1.9rem; line-height: 1.48; color: var(--gl-color-ink-muted); max-width: 74rem; }
    .arch-section { margin-bottom: 6.4rem; }
    .arch-section h2 {
      font-family: var(--gl-font-sans);
      font-size: clamp(2.6rem, 3.6vw, 4rem);
      font-weight: 500;
      margin-bottom: 2.6rem;
      color: var(--gl-color-ink);
    }
    .arch-grid {
      display: grid;
      grid-template-columns: 1fr;
      gap: 2.4rem;
    }
    @media (width > 56rem) {
      .arch-grid { grid-template-columns: 1fr 1.25fr; align-items: stretch; }
    }
    .arch-stack { display: flex; flex-direction: column; gap: 1.2rem; }
    .arch-node {
      text-align: left;
      padding: 2rem 2.4rem;
      border-radius: 2.2rem;
      border: 1.5px solid var(--gl-color-border);
      background: rgba(255, 255, 255, 0.92);
      color: #121D33;
      cursor: pointer;
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
      transition: transform 0.2s ease, background-color 0.2s ease, border-color 0.2s ease;
    }
    .arch-node:hover { transform: translateX(4px); }
    .arch-node.is-active {
      background: #121D33;
      color: #FFFFFF;
      border-color: #121D33;
    }
    .arch-node__title { font-family: var(--gl-font-mono); font-size: 1.8rem; font-weight: 500; }
    .arch-node__sub { font-size: 1.35rem; color: #3A4761; }
    .arch-node.is-active .arch-node__sub { color: #CCDCFF; }

    .arch-detail-card {
      padding: 3rem;
      border-radius: 2.8rem;
      background: #FFFFFF;
      color: #121D33;
      border: 1px solid var(--gl-color-border);
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: 1.6rem;
      box-shadow: 0 2rem 5rem rgba(18, 29, 51, 0.08);
    }
    .arch-detail-card h3 { font-family: var(--gl-font-mono); font-size: 3rem; color: #121D33; }
    .arch-detail-sub { font-size: 1.6rem; color: #3A4761; }
    .arch-rules { display: flex; flex-direction: column; gap: 1.2rem; }
    .arch-rules li { display: flex; align-items: flex-start; gap: 1rem; font-size: 1.5rem; color: #121D33; }
    .arch-rules .material-symbols-outlined { color: #1B4EA1; font-size: 2rem; margin-top: 0.2rem; }
    .arch-actions { margin-top: auto; padding-top: 1rem; }

    .safety-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(26rem, 1fr));
      gap: 2rem;
    }
    .safety-card {
      padding: 2.8rem;
      border-radius: 2.4rem;
      background: #FFFFFF;
      color: #121D33;
      border: 1px solid var(--gl-color-border);
      display: flex;
      flex-direction: column;
      gap: 1.2rem;
    }
    .safety-num { font-family: var(--gl-font-mono); font-size: 1.3rem; color: #1B4EA1; font-weight: 700; }
    .safety-card h3 { font-family: var(--gl-font-sans); font-size: 2.2rem; font-weight: 500; color: #121D33; }
    .safety-card p { font-size: 1.5rem; color: #3A4761; line-height: 1.55; }

    .faq-list { display: flex; flex-direction: column; gap: 1.2rem; max-width: 96rem; }
    .faq-item {
      border-radius: 2rem;
      background: #FFFFFF;
      color: #121D33;
      border: 1px solid var(--gl-color-border);
      overflow: hidden;
    }
    .faq-trigger {
      width: 100%;
      padding: 2rem 2.4rem;
      border: none;
      background: transparent;
      color: #121D33;
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 1.6rem;
      text-align: left;
      font-family: var(--gl-font-sans);
      font-size: 1.85rem;
      font-weight: 500;
      cursor: pointer;
    }
    .faq-answer {
      padding: 0 2.4rem 2.2rem;
      font-size: 1.55rem;
      line-height: 1.58;
      color: #3A4761;
    }
  `],
})
export class ArchitecturePageComponent {
  readonly i18n = inject(I18nService);
  readonly nodes = ARCH_NODES;
  readonly faqs = FAQ_ITEMS;

  readonly selectedNodeId = signal(ARCH_NODES[0].id);
  readonly openFaqId = signal<string | null>(FAQ_ITEMS[0].id);

  readonly selectedNode = computed(
    () => this.nodes.find((n) => n.id === this.selectedNodeId()) ?? this.nodes[0]
  );

  toggleFaq(id: string): void {
    this.openFaqId.update((cur) => (cur === id ? null : id));
  }
}
