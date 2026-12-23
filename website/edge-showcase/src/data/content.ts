export type Lang = 'en' | 'zh';

export interface BiText {
  en: string;
  zh: string;
}

export interface PillarSpec {
  id: 'private' | 'offline' | 'instant' | 'sync';
  num: string;
  title: BiText;
  body: BiText;
}

export interface IndexItem {
  id: string;
  num: string;
  name: BiText;
  desc: BiText;
  meta: BiText;
  target: string;
  image: string;
  accent: string;
}

export interface VideoChapter {
  time: number;
  label: BiText;
}

export interface VideoReel {
  id: string;
  tab: BiText;
  badge: BiText;
  title: BiText;
  desc: BiText;
  src: string;
  poster: string;
  duration: string;
  chapters: VideoChapter[];
}

export interface FeatureStep {
  step: number;
  num: string;
  title: BiText;
  body: BiText;
}

export interface MarqueeShot {
  src: string;
  caption: BiText;
}

export interface CraftToken {
  raw?: string;
  polished?: string;
  kind: 'keep' | 'drop' | 'swap' | 'vocab' | 'add';
}

export interface HorizontalPanel {
  num: string;
  title: BiText;
  statBefore?: BiText;
  statCount?: number;
  statAfter?: BiText;
  kind: 'phone' | 'wide';
  images: string[];
}

export interface AgentTraceStep {
  num: string;
  tool: string;
  title: BiText;
  detail: BiText;
}

export interface SyncScenario {
  id: string;
  tab: BiText;
  local: { title: BiText; desc: BiText; meta: string };
  baseline: { title: BiText; desc: BiText; meta: string };
  remote: { title: BiText; desc: BiText; meta: string };
  action: { title: BiText; desc: BiText; meta: string };
  footnote: BiText;
}

export interface WeaveCard {
  badge: BiText;
  title: BiText;
  body: BiText;
  bullets: BiText[];
  mbg: string;
  images: [string, string];
}

export interface SemanticProbe {
  id: string;
  query: string;
  explanation: BiText;
  keywordHits: number;
  keywordSample?: { path: string; reason: BiText };
  semanticHits: Array<{
    path: string;
    score: string;
    reason: BiText;
  }>;
}

export interface ArchLayerSpec {
  id: 'nav' | 'feature' | 'core' | 'storage';
  label: string;
  count: BiText;
  packages: string[];
  allowedTargets: Array<'nav' | 'feature' | 'core' | 'storage'>;
  summary: BiText;
  rules: Array<{ kind: 'allow' | 'block' | 'info'; text: BiText }>;
}

export interface MatrixRow {
  target: string;
  accent: string;
  icon: 'gallery' | 'edit' | 'cpu' | 'sync';
  name: BiText;
  sub: BiText;
  cells: Array<{
    label: BiText;
    kind: 'link' | 'dashed' | 'text';
    text: BiText;
    href?: string;
  }>;
}

export interface FaqGroup {
  id: string;
  accent: string;
  icon: 'gallery' | 'bot' | 'cpu' | 'sync';
  title: BiText;
  sub: BiText;
  items: Array<{
    q: BiText;
    a: BiText;
  }>;
}

export const GITHUB_URL = 'https://github.com/POLARIS0824/HUST-Software-Engineering-Project';
export const RELEASES_URL = `${GITHUB_URL}/releases`;
export const DOCS_URL = `${GITHUB_URL}/blob/main/docs`;

export const CHROME_COPY = {
  loaderText: { en: 'Preparing Looma v0.5.0 defense showcase', zh: '正在载入 Looma v0.5.0 答辩演示' },
  brand: { en: 'Looma', zh: 'Looma' },
  versionTag: 'v0.5.0',
  nav: [
    { id: 'why', href: '#why', label: { en: 'Why', zh: '理念' } },
    { id: 'gallery', href: '#gallery', label: { en: 'Demos', zh: '实机演示' }, hasIcon: true },
    { id: 'craft', href: '#craft', label: { en: 'Craft', zh: '读写流' } },
    { id: 'agent', href: '#agent', label: { en: 'Agent', zh: 'ADK 助手' } },
    { id: 'weave', href: '#weave', label: { en: 'Sync', zh: '同步织链' } },
    { id: 'gemma', href: '#gemma', label: { en: 'Search', zh: '端侧向量' } },
    { id: 'evolution', href: '#evolution', label: { en: 'Arch', zh: '架构演进' } },
  ],
  cta: { en: 'Get APK', zh: '获取与答辩' },
};

export const HERO_COPY = {
  badge: {
    en: 'Android 9.0+ · Plain .md · ADK 2.2.0 · v0.5.0',
    zh: 'Android 9.0+ · 纯文本 .md · ADK 2.2.0 · v0.5.0',
  },
  lines: {
    en: ['Local-first notes,', 'built to think with you.'],
    zh: ['本地 Markdown 笔记，', '端侧语义与 ADK 助手。'],
  },
  sub: {
    en: 'Project defense showcase for Looma v0.5.0: plain UTF-8 Markdown compatible with Obsidian, on-device EmbeddingGemma 2 semantic search, a read-only Google ADK 2.2.0 Agent (Gemma 4 E2B/E4B + cloud APIs), and two-way Cloudflare R2/S3 sync.',
    zh: 'Looma v0.5.0 项目答辩展示：与 Obsidian 互通的纯文本 UTF-8 Markdown 笔记库，融合端侧 EmbeddingGemma 2 语义检索、Google ADK 2.2.0 只读端云助手（Gemma 4 + 云端服务商）与 Cloudflare R2/S3 双向同步。',
  },
  readouts: {
    aLabel: { en: 'inference', zh: '推理引擎' },
    aVal: { en: 'LiteRT-LM CPU/GPU', zh: 'LiteRT-LM 端侧' },
    bLabel: { en: 'default cloud out', zh: '默认上传云端' },
    bVal: { en: 'bytes', zh: '字节' },
    cLabel: { en: 'vector dims', zh: '语义向量' },
    dLabel: { en: 'unit tests', zh: '活跃单测' },
    dVal: { en: '398 passed', zh: '398 全部通过' },
  },
  chips: [
    { href: '#gallery', accent: '#4285f4', label: { en: '3 Live Recordings', zh: '3 段实机录屏' } },
    { href: '#agent', accent: '#7e57c2', label: { en: 'ADK Agent & Skills', zh: 'ADK 助手与技能' } },
    { href: '#weave', accent: '#19b94e', label: { en: 'R2/S3 Two-Way Sync', zh: 'R2/S3 双向同步' } },
    { href: '#evolution', accent: '#fbbc04', label: { en: 'Arch & Evolution', zh: '架构边界与演进' } },
  ],
  scroll: { en: 'Scroll', zh: '向下滚动' },
};

export const WHY_COPY = {
  kicker: { en: 'Problem Statement & Principles', zh: '立项动机与四大核心原则' },
  manifesto: {
    en: {
      text: 'Your long-term thinking belongs in a folder you actually own. Zero account wall, zero lock-in, and zero silent overwrites. Edit plain Markdown alongside desktop Obsidian, search by meaning offline, ask a read-only ADK agent, and sync straight to your own R2 or S3 bucket.',
      keys: ['actually', 'own.', 'offline,', 'ADK', 'agent,'],
    },
    zh: {
      text: '长期知识应当保存在真正属于自己的文件夹里。没有账号门槛、没有专有数据库绑架，也不允许静默覆写。与桌面端 Obsidian 共用纯 Markdown，离线按意思检索，向只读 ADK 助手提问，并直连你自己的 R2 或 S3 双向同步。',
      keys: ['真正属于自己', '纯 Markdown', '只读 ADK 助手', 'R2 或 S3 双向同步。'],
    },
  },
  pillars: [
    {
      id: 'private',
      num: '01',
      title: { en: 'Plain .md ownership', zh: '磁盘 .md 为唯一真源' },
      body: {
        en: 'Notes stay UTF-8 .md files via java.io.File. Room indexes, vectors, and sessions remain isolated and rebuildable.',
        zh: '正文通过 java.io.File 原地读写为 UTF-8 Markdown。Room 索引、向量库与会话存储各自隔离且可重建。',
      },
    },
    {
      id: 'offline',
      num: '02',
      title: { en: 'Offline AI stack', zh: '端侧模型完全离线' },
      body: {
        en: 'EmbeddingGemma 2 (157 MiB) and Gemma 4 E2B / E4B run locally via LiteRT-LM 0.19.1 with zero accounts or telemetry.',
        zh: '零账号、零遥测。EmbeddingGemma 2 与 Gemma 4 E2B/E4B 均经 LiteRT-LM 0.19.1 本地运行，断网照常工作。',
      },
    },
    {
      id: 'instant',
      num: '03',
      title: { en: 'Search & ADK Agent', zh: '语义检索 + 只读助手' },
      body: {
        en: '768-dim cosine similarity feeds Weave link discovery and read-only Google ADK 2.2.0 multi-step tool calls with citations.',
        zh: '768 维余弦向量驱动跨语言搜索与 Weave 织链，并作为只读工具供给 Google ADK 2.2.0 多跳引用问答。',
      },
    },
    {
      id: 'sync',
      num: '04',
      title: { en: 'Account-free sync', zh: '无需账号的 R2/S3 同步' },
      body: {
        en: 'Two-way sync matches Obsidian Remotely Save (unencrypted) with Keystore AES-256-GCM credentials and conflict copies.',
        zh: '兼容 Obsidian Remotely Save 未加密布局，凭据由 Android Keystore AES-256-GCM 加密，冲突保留双方版本。',
      },
    },
  ] as PillarSpec[],
  offlineBubbleUser: { en: 'drink to make at home', zh: 'drink to make at home' },
  offlineBubbleAi: { en: '冷萃咖啡.md · top semantic match', zh: '命中 冷萃咖啡.md · 跨语言语义首位' },
  offlineLabel: { en: 'Airplane mode', zh: '飞行模式' },
  offlineNoSig: { en: 'No signal', zh: '无网络' },
  orbitLabels: {
    en: ['Markdown', '[[Wiki]]', 'RaTeX', 'SKILL.md', 'R2 / S3'],
    zh: ['.md 原文', '[[双链]]', 'RaTeX', 'SKILL.md', 'R2 / S3'],
  },
};

export const INDEX_COPY = {
  title: { en: 'Defense\nwalkthrough.', zh: '答辩导航\n全景目录。' },
  sub: {
    en: 'One cohesive Kotlin 2.4 + Compose Material 3 Expressive Android app uniting local storage safety, on-device AI, ADK orchestration, and S3 sync.',
    zh: '基于 Kotlin 2.4 与 Material 3 Expressive 构建，把安全磁盘读写、端侧模型推理、ADK 智能体编排与双向同步收束于同一个应用。',
  },
  items: [
    {
      id: 'vault',
      num: '01',
      name: { en: 'Demos & Recordings', zh: '实机录屏与界面全景' },
      desc: { en: '3 real device recordings + all 17 updated v0.5.0 screenshots', zh: '3 段真机实录切换器 + 全量 17 张 v0.5.0 最新截图' },
      meta: { en: '540×1188 · 30fps', zh: '3 段视频 · 17 张截图' },
      target: '#gallery',
      image: 'assets/screenshots/home.png',
      accent: '#4285f4',
    },
    {
      id: 'craft',
      num: '02',
      name: { en: 'Markdown & Reading', zh: '源码与公式双向流转' },
      desc: { en: 'sora-editor, 2s debounced save, RaTeX math, interactive tasks', zh: 'sora-editor、2 秒防抖保存、RaTeX 公式与交互复选框' },
      meta: { en: 'core/markdown · JVM', zh: '纯 Kotlin 解析层' },
      target: '#craft',
      image: 'assets/screenshots/note-read.png',
      accent: '#566cde',
    },
    {
      id: 'agent',
      num: '03',
      name: { en: 'ADK 2.2.0 Agent', zh: 'ADK 助手与自定义技能' },
      desc: { en: '19-tool-call defense-brief replay, Gemma 4 E2B/E4B, cloud APIs', zh: '19 次工具调用轨迹回放、端侧 Gemma 4 与云端 3 协议' },
      meta: { en: 'Room + AppSearch', zh: '会话压缩 · 跨会话记忆' },
      target: '#agent',
      image: 'assets/screenshots/agent.png',
      accent: '#7e57c2',
    },
    {
      id: 'sync',
      num: '04',
      name: { en: 'Sync & Safe Writes', zh: 'R2/S3 双向同步与织链' },
      desc: { en: 'SyncPlanner simulator, weak ETag guard, VaultWriteCoordinator', zh: 'SyncPlanner 三向模拟、弱 ETag 防护与三层安全写入' },
      meta: { en: 'WorkManager · SigV4', zh: 'Remotely Save 兼容' },
      target: '#weave',
      image: 'assets/screenshots/sync-preview.png',
      accent: '#19b94e',
    },
    {
      id: 'gemma',
      num: '05',
      name: { en: 'EmbeddingGemma 2', zh: '端侧向量与跨语言检索' },
      desc: { en: 'Pure CPU 768-dim PassageVectorStore + Weave link discovery', zh: '纯 CPU 768 维向量库 + 跨语言关键词/语义对照实验' },
      meta: { en: 'LiteRT-LM · 157 MiB', zh: 'SHA-256 校验 · 离线' },
      target: '#gemma',
      image: 'assets/screenshots/semantic-search.png',
      accent: '#fbbc04',
    },
    {
      id: 'evolution',
      num: '06',
      name: { en: 'Arch & Evolution', zh: '架构边界、演进与排障' },
      desc: { en: '251 Kotlin files, 398 tests, v0.3→v0.5 table & real bug fixes', zh: '251 源码、398 单测、三版本演进表与真机闭环修复案例' },
      meta: { en: 'verifyFeatureBoundaries', zh: 'CI 自动化门禁' },
      target: '#evolution',
      image: 'assets/screenshots/note-tasks.png',
      accent: '#f28b82',
    },
  ] as IndexItem[],
};

export const VIDEO_REELS: VideoReel[] = [
  {
    id: 'vault-arch',
    tab: { en: '01 Vault & Safe Writes', zh: '01 架构与安全写入' },
    badge: { en: 'Recording 01 · 24.3s · Real Device', zh: '实录 01 · 24.3 秒 · 真机采集' },
    title: { en: 'Architecture notes, outline & Safe Writes', zh: '架构总览、大纲导航与安全写入' },
    desc: {
      en: 'Browse the Chinese defense sample vault, inspect the rendered module-boundary table, jump via Navigate note outline, and review Safe Writes and Backlinks.',
      zh: '浏览中文答辩演示库，查看渲染后的模块分层表格，通过标题大纲快速跳转，并查阅安全写入三防线与反向链接面板。',
    },
    src: 'assets/videos/01-vault-arch.mp4',
    poster: 'assets/videos/01-poster.jpg',
    duration: '00:24',
    chapters: [
      { time: 0, label: { en: '00:00 Home', zh: '00:00 笔记库首页' } },
      { time: 5, label: { en: '00:05 Layer Table', zh: '00:05 架构分层表格' } },
      { time: 12, label: { en: '00:12 Outline', zh: '00:12 标题大纲导航' } },
      { time: 16, label: { en: '00:16 Safe Writes', zh: '00:16 安全写入三防线' } },
      { time: 20, label: { en: '00:20 Backlinks', zh: '00:20 回收站与反链' } },
    ],
  },
  {
    id: 'semantic-weave',
    tab: { en: '02 Semantic & Weave', zh: '02 跨语言检索与织链' },
    badge: { en: 'Recording 02 · 27.4s · Real Device', zh: '实录 02 · 27.4 秒 · 真机采集' },
    title: { en: 'Zero literal hits to ranked cross-lingual Weave', zh: '从零字面命中到跨语言 Weave 织链' },
    desc: {
      en: 'Query "drink to make at home" against Chinese notes: keyword returns 0 hits, toggling EmbeddingGemma 2 ranks 冷萃咖啡.md #1, then RaTeX formulas and Weave link insertion.',
      zh: '用英文搜索 “drink to make at home”：关键词模式返回 0 条，开启端侧 EmbeddingGemma 2 后《冷萃咖啡》跃居首位，随后展示 RaTeX 公式阅读与 Weave 双链预览插入。',
    },
    src: 'assets/videos/02-semantic-weave.mp4',
    poster: 'assets/videos/02-poster.jpg',
    duration: '00:27',
    chapters: [
      { time: 0, label: { en: '00:00 Keyword 0', zh: '00:00 字面搜零命中' } },
      { time: 6, label: { en: '00:06 Semantic ON', zh: '00:06 开启语义检索' } },
      { time: 12, label: { en: '00:12 RaTeX Math', zh: '00:12 RaTeX 公式' } },
      { time: 17, label: { en: '00:17 Weave Sheet', zh: '00:17 Weave 推荐' } },
      { time: 19, label: { en: '00:19 Insert Link', zh: '00:19 预览插双链' } },
    ],
  },
  {
    id: 'adk-agent',
    tab: { en: '03 ADK Agent & Skills', zh: '03 ADK 助手与技能' },
    badge: { en: 'Recording 03 · 33.2s · Real Device', zh: '实录 03 · 33.2 秒 · 真机采集' },
    title: { en: 'defense-brief skill, 19 tool calls & hybrid models', zh: '自定义答辩技能、19 次工具调用与端云模型' },
    desc: {
      en: 'Open the Google ADK 2.2.0 agent, inspect built-in and .looma/skills/ toggles, browse Room chat history, expand all 19 read-only tool calls finding LOOMA-DEFENSE-050, and switch models.',
      zh: '进入 Google ADK 2.2.0 助手，查看内置与 .looma/skills/ 自定义技能开关、Room 分库历史，展开全部 19 次只读工具调用（命中 LOOMA-DEFENSE-050），并展示端云模型切换面板。',
    },
    src: 'assets/videos/03-adk-agent.mp4',
    poster: 'assets/videos/03-poster.jpg',
    duration: '00:33',
    chapters: [
      { time: 0, label: { en: '00:00 Open Agent', zh: '00:00 打开助手' } },
      { time: 6, label: { en: '00:06 Skills', zh: '00:06 技能管理' } },
      { time: 10, label: { en: '00:10 History', zh: '00:10 分库历史' } },
      { time: 17, label: { en: '00:17 19 Calls', zh: '00:17 19 次工具调用' } },
      { time: 22, label: { en: '00:22 Citations', zh: '00:22 要点与引用' } },
      { time: 29, label: { en: '00:29 Models', zh: '00:29 端云切换' } },
    ],
  },
];

export const GALLERY_COPY = {
  tag: { en: 'Looma Gallery · v0.5.0', zh: 'Looma 实机演示馆 · v0.5.0' },
  title: {
    en: 'Private, offline, and deeply connected notes on Android',
    zh: '真正属于你的私密、离线与有生命的笔记库',
  },
  sub: {
    en: 'All media below comes straight from our v0.5.0 demo device running the 14-note Chinese defense vault and 2 custom skills. Switch between the 3 live recordings or drag the 17-screen carousel.',
    zh: '下方视频与截图均采集自运行 v0.5.0 演示库（14 篇中文笔记 + 2 个自定义技能）的真机。支持 3 段实录自由切换、倍速演示，以及 17 张全量新截图拖动巡览。',
  },
  ctaPrimary: { en: 'Get v0.5.0 APK', zh: '获取 v0.5.0 APK' },
  ctaSecondary: { en: 'View GitHub Repo', zh: '浏览 GitHub 源码' },
  ctaTertiary: { en: 'Architecture Map', zh: '查看架构蓝图' },
  dragHint: { en: 'Drag, toss, and stack the woven tiles', zh: '拖拽、抛掷并堆叠这些编织色块' },
  videoNote: {
    en: 'Note: Raw recording 04 (sync & dark mode) accidentally captured the phone launcher, so it is omitted here; R2 sync preview and dark-mode views are shown with verified v0.5.0 screenshots below.',
    zh: '说明：原始录屏 04（同步与深色模式）误录为手机桌面，故未嵌入页面；相关功能已采用下方实拍的 sync-preview.png、sync.png、dark-home.png 与 dark-read.png 完整呈现。',
  },
  statement: {
    en: 'Looma v0.5.0 unites plain UTF-8 Markdown files, pure-Kotlin rendering, three-layer Safe Writes, on-device LiteRT-LM AI, Google ADK 2.2.0 orchestration, and Remotely Save-compatible R2/S3 sync.',
    zh: 'Looma v0.5.0 将纯 UTF-8 Markdown 文件、纯 Kotlin 解析渲染、三层安全写入、端侧 LiteRT-LM 推理、Google ADK 2.2.0 编排与 R2/S3 双向同步融为一体。',
  },
  featIntroKicker: { en: 'Inside the Core Engine', zh: '深入 Looma 核心底座' },
  featIntroBody: {
    en: 'Scroll through the three foundations that keep notes portable on disk while feeling modern and intelligent on Android.',
    zh: '向下滚动，逐步拆解让笔记本既“磁盘完全开放可迁移”、又“端侧智能且并发安全”的三重基座。',
  },
  steps: [
    {
      step: 0,
      num: '01',
      title: { en: 'Plain-text first & Obsidian fluent', zh: '纯文本真源，天然兼容 Obsidian' },
      body: {
        en: 'Reads .md files in-place via java.io.File. Full support for YAML frontmatter, GFM tables, interactive checklists, [[wiki links]], nested tags, and ![[image.png|300]] embeds.',
        zh: '直接基于 java.io.File 原地读写 .md 文件。完整支持 YAML 属性、GFM 表格、可点击复选框、[[双链]]、嵌套标签与 ![[图片.png|300]] 宽度嵌入。',
      },
    },
    {
      step: 1,
      num: '02',
      title: { en: 'sora-editor paired with RaTeX math & outline', zh: 'sora-editor 源码编辑 + RaTeX 数学渲染' },
      body: {
        en: 'Switch seamlessly between raw Markdown with a reorderable toolbar and calm Reading view. Inline $q · p$ and block cosine formulas render crisply while $5 stays plain text.',
        zh: '源码编辑与清爽阅读视图秒切。工具栏可自定义顺序，行内与块级余弦相似度公式由 RaTeX 清晰绘制，同时避开如 $5 这样的货币误触发。',
      },
    },
    {
      step: 2,
      num: '03',
      title: { en: 'Three-layer Safe Writes & R2/S3 sync shield', zh: '三层 Safe Writes + R2/S3 冲突防线' },
      body: {
        en: 'VaultWriteCoordinator path Mutex, SHA-256 NoteRevision checks, VaultRelocation crash-safe journal (.looma/operations/), soft-delete trash, and separate Keystore AES-256-GCM keys.',
        zh: '路径级 Mutex 串行锁、SHA-256 修订哈希校验、重命名崩溃可续跑日志（.looma/operations/）、.looma/trash/ 回收站与硬件密钥加密凭据。',
      },
    },
  ] as FeatureStep[],
  tileCards: [
    { small: { en: 'Direct Disk I/O', zh: '原地磁盘读写' }, title: { en: 'Obsidian Ready', zh: 'Obsidian 互通' }, desc: { en: 'Zero database lock-in', zh: '无专有数据库锁定' } },
    { small: { en: 'Pure Kotlin', zh: '纯 Kotlin 解析' }, title: { en: 'RaTeX + Code', zh: '公式与高亮' }, desc: { en: 'Zero android.* deps', zh: 'JVM 毫秒级单测' } },
    { small: { en: 'Mutex + SHA-256', zh: '互斥锁与哈希' }, title: { en: 'Conflict Shield', zh: '防冲突保护' }, desc: { en: '.looma/trash/ recovery', zh: '崩溃日志续跑机制' } },
    { small: { en: 'ADK 2.2 + S3', zh: 'ADK 与同步' }, title: { en: 'Local + Cloud', zh: '端云双模协同' }, desc: { en: 'AES-256-GCM Keystore', zh: '密钥绝不离开本机' } },
  ],
  marqueeTitle: { en: 'All 17 v0.5.0\ncaptured screens', zh: '全量 17 张\nv0.5.0 真机截图' },
  marqueeSub: {
    en: 'Drag sideways to browse every freshly captured screen: Vault Home, Reading + RaTeX, Sora Editor, Defense Checklist, Semantic vs. Keyword Search, Weave, ADK Agent, Skills, Models, Local Models, R2 Sync Preview & Ready, and Dark Theme.',
    zh: '左右拖动浏览全部实拍新界面：首页、LaTeX 阅读、Sora 编辑器、答辩清单、语义与关键词对比、Weave、ADK 助手、技能面板、端云模型、本地导入、首次同步预览与完成页、深色主题。',
  },
  marqueeNote: {
    en: 'Verified on Android 9.0–16 (API 28–37) · Baseline Profile (40,601 lines) generated via :baselineprofile.',
    zh: '支持 Android 9.0+ (API 28–37) · 已生成 :baselineprofile 基线配置（40,601 行规则）。',
  },
  shots: [
    { src: 'assets/screenshots/home.png', caption: { en: 'Vault Home (Light)', zh: '笔记库首页（浅色）' } },
    { src: 'assets/screenshots/note-read.png', caption: { en: 'RaTeX Cosine Formula', zh: '阅读与 RaTeX 公式' } },
    { src: 'assets/screenshots/note-edit.png', caption: { en: 'Sora Source Editor', zh: 'Sora 源码编辑器' } },
    { src: 'assets/screenshots/note-tasks.png', caption: { en: 'Defense Checklist Tasks', zh: '答辩清单与交互任务' } },
    { src: 'assets/screenshots/semantic-search.png', caption: { en: 'Cross-Lingual Semantic', zh: '跨语言语义搜索' } },
    { src: 'assets/screenshots/keyword-search.png', caption: { en: 'Keyword: 0 Hits', zh: '关键词搜：零命中' } },
    { src: 'assets/screenshots/weave.png', caption: { en: 'Weave Link Sheet', zh: 'Weave 双链推荐' } },
    { src: 'assets/screenshots/agent.png', caption: { en: 'ADK Agent (19 calls)', zh: 'ADK 助手（19 次调用）' } },
    { src: 'assets/screenshots/skills.png', caption: { en: 'Built-in & Custom Skills', zh: '内置与自定义技能' } },
    { src: 'assets/screenshots/models.png', caption: { en: 'Gemma 4 & DeepSeek', zh: 'Gemma 4 与云端模型' } },
    { src: 'assets/screenshots/local-models.png', caption: { en: 'On-Device .litertlm', zh: '本地模型与 SAF 导入' } },
    { src: 'assets/screenshots/sync-preview.png', caption: { en: 'First Sync Preview', zh: 'R2 首次同步安全预览' } },
    { src: 'assets/screenshots/sync.png', caption: { en: 'Sync Ready (15 files)', zh: '同步完成（15 文件）' } },
    { src: 'assets/screenshots/dark-home.png', caption: { en: 'Vault Home (Dark)', zh: '深色主题首页' } },
    { src: 'assets/screenshots/dark-read.png', caption: { en: 'Dark Mode RaTeX', zh: '深色公式阅读模式' } },
    { src: 'assets/screenshots/semantic-setup.png', caption: { en: 'EmbeddingGemma Setup', zh: '端侧向量模型下载' } },
    { src: 'assets/screenshots/vault-gate.png', caption: { en: 'Vault Access Gate', zh: '安全笔记库授权入口' } },
  ] as MarqueeShot[],
};

export const CRAFT_COPY = {
  tag: { en: 'Markdown Craft & Flow', zh: '源码与阅读的双态流转' },
  line1: { en: 'Write plain text,', zh: '写下纯文本源码，' },
  line2: { en: 'read living knowledge.', zh: '阅读流动的知识网络。' },
  sub: {
    en: 'Edit cleanly in sora-editor with a reorderable formatting toolbar and 2-second debounced autosave, then switch straight into clean typographic reading with RaTeX formulas and checklists.',
    zh: '在 sora-editor 中搭配可排序快捷工具栏与 2 秒防抖保存顺畅书写，轻触即可切入包含 RaTeX 公式与交互任务清单的阅读视图。',
  },
  btnPrimary: { en: 'Explore ADK Agent', zh: '查看 ADK 助手' },
  btnSecondary: { en: 'Inspect Safe Writes', zh: '查看同步与安全写' },
  morphTitle: { en: 'Watch raw Markdown\nresolve into Weave view.', zh: '点击切换：看 Markdown 源码\n如何化为可交互阅读视图。' },
  tabRaw: { en: 'Raw .md Source', zh: 'Markdown 源码' },
  tabPolished: { en: 'Reading + Weave', zh: '阅读视图 + 织链' },
  labelRaw: { en: 'Editing via sora-editor (2s autosave)', zh: '正在 sora-editor 中编辑源码（2 秒防抖）' },
  labelPolished: { en: 'Rendered by core/markdown + Weave index', zh: 'core/markdown 纯 Kotlin 渲染 · 双链已就绪' },
  chip: { en: '100% plain .md on disk', zh: '磁盘依然保留 100% 纯 .md' },
  metaSyntax: { en: 'Markdown delimiters hidden', zh: '已渲染隐藏源码符号' },
  metaLinks: { en: 'wiki & math tokens active', zh: '已激活双链与公式高亮' },
  metaChars: { en: 'tokens displayed', zh: '展示词元' },
  tokensEn: [
    { raw: '##', kind: 'drop' },
    { raw: 'Semantic Search', kind: 'keep' },
    { raw: '- [x]', polished: '✓', kind: 'swap' },
    { raw: 'split', kind: 'keep' },
    { raw: '**H1–H3**', polished: 'H1–H3', kind: 'swap' },
    { raw: 'passages,', kind: 'keep' },
    { raw: 'link', kind: 'keep' },
    { raw: 'eval', polished: '[[研究/端侧向量检索评测记录]]', kind: 'vocab' },
    { raw: 'with', kind: 'keep' },
    { raw: '$q·p$', polished: 'cos(θ) = q·p', kind: 'vocab' },
    { raw: '#rag', kind: 'drop' },
    { polished: '· Backlinks live', kind: 'add' },
  ] as CraftToken[],
  tokensZh: [
    { raw: '##', kind: 'drop' },
    { raw: '端侧语义检索', kind: 'keep' },
    { raw: '- [x]', polished: '✓', kind: 'swap' },
    { raw: '按', kind: 'keep' },
    { raw: '**H1–H3**', polished: 'H1–H3', kind: 'swap' },
    { raw: '分段，', kind: 'keep' },
    { raw: '关联', kind: 'keep' },
    { raw: '评测记录', polished: '[[研究/端侧向量检索评测记录]]', kind: 'vocab' },
    { raw: '与公式', kind: 'keep' },
    { raw: '$q·p$', polished: 'cos(θ) = q·p', kind: 'vocab' },
    { raw: '#rag', kind: 'drop' },
    { polished: '· 反向链接已就绪', kind: 'add' },
  ] as CraftToken[],
  horizKicker: { en: 'In your hand', zh: '实机视图巡礼' },
  horizTitle: { en: 'From source\nto clarity.', zh: '从纯文本源码，\n到清澈结构。' },
  horizBody: {
    en: 'Every edit saves atomically via VaultWriteCoordinator without breaking desktop Obsidian, Syncthing, or Git workflows.',
    zh: '每一次修改都经由 VaultWriteCoordinator 互斥锁原子落盘，与桌面端 Obsidian、Git 或 R2 双向同步和平共处。',
  },
  panels: [
    {
      num: '01',
      title: { en: 'Reorderable toolbar & 2s autosave in sora-editor', zh: 'sora-editor 自定义工具栏与 2 秒防抖保存' },
      kind: 'phone',
      images: ['assets/screenshots/note-edit.png'],
    },
    {
      num: '02',
      title: { en: 'RaTeX cosine formula & inline code rendering', zh: 'RaTeX 余弦相似度公式与行内代码排版' },
      kind: 'phone',
      images: ['assets/screenshots/note-read.png'],
    },
    {
      num: '03',
      title: { en: 'Defense checklist & Dark Mode RaTeX fidelity', zh: '答辩清单复选框与深色公式阅读保真' },
      statBefore: { en: '', zh: '' },
      statCount: 100,
      statAfter: { en: '% plain UTF-8 .md files shared seamlessly', zh: '% 纯 UTF-8 .md 原样互通无转码' },
      kind: 'wide',
      images: ['assets/screenshots/note-tasks.png', 'assets/screenshots/dark-read.png'],
    },
    {
      num: '04',
      title: { en: 'Adaptive dark cards & Material 3 Expressive', zh: 'Material 3 Expressive 形状与深色卡片质感' },
      kind: 'phone',
      images: ['assets/screenshots/dark-home.png'],
    },
  ] as HorizontalPanel[],
};

export const AGENT_COPY = {
  tag: { en: 'Google ADK 2.2.0 · LiteRT-LM 0.19.1', zh: 'Google ADK 2.2.0 · 端云统一智能体' },
  title: {
    en: 'Ask your vault.\nRead-only by design.',
    zh: '向笔记库提问，\n默认只读更安心。',
  },
  sub: {
    en: 'Rebuilt on Google ADK for Kotlin 2.2.0 (replacing v0.3.0’s custom loop & Firebase AI Logic). Run Gemma 4 E2B / E4B offline via LiteRT-LM or connect OpenAI, Anthropic, or Gemini providers with Keystore AES-256-GCM encryption.',
    zh: '基于 Google ADK for Kotlin 2.2.0 全面重建（取代 v0.3.0 自研循环与 Firebase AI Logic）。支持离线下载 Gemma 4 E2B/E4B 或导入 .litertlm，也可接入 OpenAI、Anthropic、Gemini 等云端协议，密钥仅存 Android Keystore。',
  },
  pills: [
    { cls: '', text: { en: 'Read-only tools only', zh: '纯只读工具边界' } },
    { cls: 'agent-pill--green', text: { en: 'Gemma 4 E2B / E4B offline', zh: 'Gemma 4 端侧离线' } },
    { cls: 'agent-pill--purple', text: { en: 'Room + AppSearch memory', zh: '分库会话 + 跨会话记忆' } },
  ],
  fanCaptions: {
    left: { en: 'Skills (3 built-in + 2 vault)', zh: '技能面板（内置 3 + 库内 2）' },
    center: { en: '19 tool calls · LOOMA-DEFENSE-050', zh: '19 次工具调用 · 答辩口令命中' },
    right: { en: 'On-device & DeepSeek cloud', zh: '端侧 Gemma 4 与云端服务商' },
  },
  traceKicker: { en: 'Verified Device Run · Recording 03 Replay', zh: '真机闭环实录回放 · defense-brief 技能' },
  traceTitle: {
    en: 'Multi-hop tool-call trace for the defense brief',
    zh: '交互式回放：19 次只读工具调用如何生成答辩简报',
  },
  traceSub: {
    en: 'Step through how AdkAgentRuntime loads a custom .looma/skills/defense-brief/SKILL.md guide, locates LOOMA-DEFENSE-050, cross-reads architecture notes, and cites exact vault paths.',
    zh: '点击逐步回放 AdkAgentRuntime 如何按需加载自定义技能、检索口令校验码 LOOMA-DEFENSE-050、交叉阅读架构/同步/助手笔记并输出带相对路径引用的 3 条答辩要点。',
  },
  tracePromptLabel: { en: 'Prompt:', zh: '提问：' },
  tracePrompt: 'Use defense brief for Looma 0.5.0 architecture evolution and find the LOOMA-DEFENSE code.',
  traceReadonlyBadge: {
    en: 'Zero write tools · Save via NoteStore only on tap',
    zh: '无写入工具 · 仅点“另存为笔记”经 NoteStore 落盘',
  },
  traceControls: {
    play: { en: 'Play trace', zh: '自动回放' },
    pause: { en: 'Pause', zh: '暂停' },
    next: { en: 'Next step', zh: '下一步' },
    all: { en: 'Show all', zh: '展开全部' },
    reset: { en: 'Reset', zh: '重置' },
  },
  traceSteps: [
    {
      num: '1',
      tool: 'load_skill',
      title: { en: 'Load custom skill defense-brief', zh: '加载笔记库自定义技能 defense-brief' },
      detail: {
        en: 'SkillToolset merges built-in assets/skills/ with .looma/skills/defense-brief/SKILL.md (UTF-8 no-BOM YAML frontmatter).',
        zh: 'SkillToolset 合并内置技能与 .looma/skills/defense-brief/SKILL.md（SnakeYAML 解析无 BOM 的 YAML frontmatter）。',
      },
    },
    {
      num: '2',
      tool: 'search_notes',
      title: { en: 'Locate LOOMA-DEFENSE marker', zh: '关键词检索 LOOMA-DEFENSE 口令' },
      detail: {
        en: 'Queries titles, tags, and bodies across the local index to locate the defense checklist note.',
        zh: '基于本地索引快速定位包含答辩口令与发版清单的目标笔记。',
      },
    },
    {
      num: '3',
      tool: 'read_note',
      title: { en: 'Read 日志/0.5.0 发版与答辩清单.md', zh: '读取 日志/0.5.0 发版与答辩清单.md' },
      detail: {
        en: 'Extracts verified defense code LOOMA-DEFENSE-050, baseline commit db2d46d, and offline fallback plan.',
        zh: '提取现场验证口令 LOOMA-DEFENSE-050、演进基线 db2d46d 与断网切换端侧预案。',
      },
    },
    {
      num: '4',
      tool: 'read_note × 15',
      title: { en: 'Cross-read architecture, ADK & sync notes', zh: '交叉检索并阅读架构 / 助手 / 同步笔记（累计 19 次）' },
      detail: {
        en: 'Collects citations across 架构/Looma 架构设计总览.md, 架构/安全写入与并发控制.md, 研究/Google ADK 助手运行时设计.md, and 日志/本周开发复盘.md.',
        zh: '跨目录汇总架构边界、三层安全写入、ADK 运行时与 R2 弱 ETag / R8 SnakeYAML 修复等真实工程细节。',
      },
    },
    {
      num: '5',
      tool: 'stream output',
      title: { en: 'Stream cited 3-point defense brief', zh: '流式输出答辩口令与 3 条精炼要点' },
      detail: {
        en: 'Formats strictly per SKILL.md rules with relative path citations; user can tap Save as note to persist via NoteStore.',
        zh: '严格遵循 SKILL.md 约束输出 3 条 [答辩要点] 并附来源路径，支持用户主动一键另存为笔记。',
      },
    },
  ] as AgentTraceStep[],
  traceOutputHead: { en: 'Verified Agent Output (agent.png)', zh: '实机输出摘要（对应 agent.png）' },
  traceOutputWaiting: {
    en: 'Click "Play trace" or any step on the left to inspect how ADK executes read-only tool calls.',
    zh: '点击“自动回放”或左侧任意步骤，查看 ADK 只读工具调用链如何收敛为可引用结论。',
  },
  traceOutputItems: [
    {
      label: { en: 'Architecture & Safe Writes', zh: '[答辩要点] 架构分层与写入安全' },
      text: {
        en: 'Plain .md single source, verifyFeatureBoundaries gate, Mutex + SHA-256 NoteRevision + VaultRelocation journal.',
        zh: '纯 .md 唯一真源，verifyFeatureBoundaries 边界门禁，Mutex 串行锁 + SHA-256 哈希校验 + Journal 崩溃续跑。',
      },
      cite: '架构/Looma 架构设计总览.md · 架构/安全写入与并发控制.md',
    },
    {
      label: { en: 'On-Device AI & ADK Runtime', zh: '[答辩要点] 端侧 AI 与 Google ADK 助手' },
      text: {
        en: 'ADK 2.2.0 unifies LiteRtLmAdkModel (Gemma 4 thoughts) and 3 cloud protocols with Room sessions & AppSearch memory.',
        zh: 'ADK 2.2.0 统一封装 LiteRtLmAdkModel（Gemma 4 思考通道）与三类云端协议，内置分库历史与端侧跨会话记忆。',
      },
      cite: '研究/Google ADK 助手运行时设计.md',
    },
    {
      label: { en: 'Device-Verified Fixes', zh: '[答辩要点] 真机验证成果与修复' },
      text: {
        en: 'Fixed Cloudflare R2 weak ETag deletes (1e4724b) and R8 SnakeYAML SKILL.md parsing (0506731).',
        zh: '真机闭环修复 Cloudflare R2 弱 ETag 条件删除（1e4724b）与 R8 混淆破坏 SnakeYAML 技能解析（0506731）。',
      },
      cite: '日志/本周开发复盘.md · 日志/0.5.0 发版与答辩清单.md',
    },
  ],
  cards: [
    {
      icon: 'i-cpu',
      bg: '#e8f0fe',
      fg: '#1a73e8',
      title: { en: 'On-Device LiteRT-LM (Gemma 4)', zh: '端侧 LiteRT-LM 与低内存互斥' },
      body: {
        en: 'Resumable SHA-256 downloads for Gemma 4 E2B (2.59 GB, ≥6 GB RAM) and E4B (3.66 GB, ≥8 GB RAM), plus SAF .litertlm import. GPU-first initialization with fingerprinted CPU fallback, thought budgets (512/1024/2048), and incremental KV reuse.',
        zh: '支持 Gemma 4 E2B（2.59 GB，建议 ≥6 GB 内存）、E4B（3.66 GB，建议 ≥8 GB）断点续传与 SAF 导入。GPU 优先失败持久化回退 CPU；低于 6 GB 内存设备自动经 leaseGeneration 暂停向量检索并回退关键词避免 OOM。',
      },
      tags: ['Backend.GPU() → CPU', 'leaseGeneration', 'KV reuse', 'ThinkingConfig'],
    },
    {
      icon: 'i-shield',
      bg: '#e6f4ea',
      fg: '#137333',
      title: { en: 'Cloud Providers & Keystore Security', zh: '云端 3 协议与硬件级密钥隔离' },
      body: {
        en: 'Native Ktor clients for OpenAI Chat Completions, Anthropic Messages, and Gemini generateContent with presets (OpenAI, Anthropic, Gemini, DeepSeek, OpenRouter, OpenCode Go). API keys stay AES-256-GCM encrypted in Android Keystore.',
        zh: '原生适配 OpenAI、Anthropic 与 Gemini 三大协议，内置 DeepSeek、OpenRouter、OpenCode Go 等预设。API key 经 Android Keystore AES-256-GCM 加密保存在本机，仅在调用云端模型时发送相关片段。',
      },
      tags: ['OpenAI / Anthropic', 'Gemini API', 'AES-256-GCM', 'DeepSeek'],
    },
    {
      icon: 'i-bot',
      bg: '#f3e8fd',
      fg: '#681da8',
      title: { en: 'Sessions, Compaction, Memory & Skills', zh: '分库会话、滑动压缩、记忆与技能' },
      body: {
        en: 'RoomSessionService isolates history per vaultId. EventsCompactionConfig summarizes long threads (4/1 on-device, 6/2 cloud). AppSearchMemoryService indexes cross-session recall locally, while SkillToolset loads built-in + .looma/skills/.',
        zh: 'RoomSessionService 按 vaultId 隔离对话历史；EventsCompactionConfig 自动压缩长上下文（端侧 4/1、云端 6/2）；AppSearchMemoryService 端侧索引跨会话记忆；SkillToolset 支持内置 3 个与自定义技能。',
      },
      tags: ['RoomSessionService', 'EventsCompaction', 'AppSearchMemory', 'SkillToolset'],
    },
  ],
  strips: [
    {
      src: 'assets/screenshots/local-models.png',
      title: { en: 'Local Model Management & SAF Import', zh: '本地模型导入与推荐档位' },
      body: {
        en: 'Active imported 2.5 GB .litertlm model alongside recommended Gemma 4 E2B (2.6 GB) and E4B (3.7 GB) catalog cards verified via LiteRT-LM before saving.',
        zh: '真实展示已激活的 2.5 GB 本地导入 .litertlm 模型，以及推荐的 Gemma 4 E2B / E4B 目录项；导入前会先经 LiteRT-LM 校验完整性。',
      },
    },
    {
      src: 'assets/screenshots/skills.png',
      title: { en: 'Built-in & Vault SKILL.md Toggles', zh: '内置技能与笔记库自定义技能' },
      body: {
        en: 'Enable or disable note-organizer, vault-briefing, and wiki-linker, plus custom UTF-8 no-BOM vault skills (architecture-review & defense-brief).',
        zh: '可逐项开关内置 note-organizer、vault-briefing、wiki-linker，以及置于 .looma/skills/ 的中文自定义技能 architecture-review 与 defense-brief。',
      },
    },
  ],
};

export const SYNC_SIM_COPY = {
  kicker: { en: 'Interactive SyncPlanner State Machine', zh: '交互演示：SyncPlanner 三向差分状态机' },
  title: { en: 'How two-way R2/S3 sync avoids losing a single note', zh: '双向同步如何做到“零静默删除、零写覆盖”？' },
  scenarios: [
    {
      id: 'first-sync',
      tab: { en: 'First sync (preview)', zh: '首次同步（安全预览）' },
      local: {
        title: { en: '15 files · 86.91 kB', zh: '15 个文件 · 86.91 kB' },
        desc: { en: 'Fresh LoomaDemoVault on device storage (Markdown + weave-cover.png).', zh: '手机本地 LoomaDemoVault（14 篇 Markdown + 封面附件）。' },
        meta: 'local: present',
      },
      baseline: {
        title: { en: 'Empty baseline', zh: '无同步基线' },
        desc: { en: 'First run against Cloudflare R2 prefix; looma_sync.db has no prior snapshot.', zh: '首次连接 Cloudflare R2 存储桶前缀，looma_sync.db 尚无历史快照。' },
        meta: 'baseline: none',
      },
      remote: {
        title: { en: '0 remote objects', zh: '远端 0 个对象' },
        desc: { en: 'Verified with List + Put + Delete probe object during connection test.', zh: '已通过列举 + 上传 + 删除临时探针校验读写删权限。' },
        meta: 'remote: empty',
      },
      action: {
        title: { en: 'Preview → Upload 15, Delete 0', zh: '先预览 → 上传 15，删除 0' },
        desc: { en: 'First sync never deletes any file; user inspects counts and taps Start sync.', zh: '首次同步绝不删除任何文件；确认预览后再由 WorkManager 前台服务执行。' },
        meta: 'If-None-Match: * · x-amz-meta-mtime',
      },
      footnote: {
        en: 'Real capture match: sync-preview.png shows 15 file(s) · 86.91 kB to upload, and sync.png shows "15 up, 0 down, 0 conflicts".',
        zh: '与实机截图一致：sync-preview.png 预览上传 15 个文件（86.91 kB），sync.png 完成状态显示 “15 up, 0 down, 0 conflicts”。',
      },
    },
    {
      id: 'remote-delete',
      tab: { en: 'Remote delete', zh: '远端删除未改笔记' },
      local: {
        title: { en: 'Unchanged .md file', zh: '本地未修改的 .md' },
        desc: { en: 'Local SHA-256 matches the last synced baseline in looma_sync.db.', zh: '磁盘文件哈希与上次同步基线完全一致，说明本地未改动。' },
        meta: 'localHash == baselineHash',
      },
      baseline: {
        title: { en: 'Synced previously', zh: '曾完成同步' },
        desc: { en: 'Baseline records the previous remote ETag and local mtime/hash.', zh: '基线记录了该笔记上次的远端 ETag 与本地哈希。' },
        meta: 'baseline: exists',
      },
      remote: {
        title: { en: 'Deleted on desktop', zh: '电脑端已删除' },
        desc: { en: 'Obsidian Remotely Save deleted the object from the R2/S3 bucket.', zh: '另一台电脑的 Obsidian Remotely Save 删除了远端对象。' },
        meta: 'remote: 404 missing',
      },
      action: {
        title: { en: 'Soft-move to .looma/trash/', zh: '安全移入 .looma/trash/' },
        desc: { en: 'NoteStore.trashIf() checks revision under VaultWriteCoordinator Mutex so you can still restore it.', zh: '由 NoteStore.trashIf() 在互斥锁下复核未变更后移入回收站，仍可随时还原。' },
        meta: 'NoteStore.trashIf(expectedRev)',
      },
      footnote: {
        en: 'Unlike destructive mirror tools, Looma preserves recovery via the in-vault Trash screen even after remote deletes.',
        zh: '区别于直接硬删除的同步工具，Looma 把远端删除的未改笔记移入回收站，防止误删不可逆。',
      },
    },
    {
      id: 'conflict',
      tab: { en: 'Concurrent edit conflict', zh: '双端并发修改冲突' },
      local: {
        title: { en: 'Edited on phone', zh: '手机端已修改' },
        desc: { en: 'User edited the note offline while commuting; local hash diverged.', zh: '用户在地铁离线编辑了笔记，本地哈希已变化。' },
        meta: 'localHash != baselineHash',
      },
      baseline: {
        title: { en: 'Old shared revision', zh: '旧共同基线' },
        desc: { en: 'Both sides started from the same earlier version before going divergent.', zh: '双方此前均基于同一个旧版本分别展开编辑。' },
        meta: 'ETag: "abc123" (normalized)',
      },
      remote: {
        title: { en: 'Edited on desktop', zh: '电脑端同步修改' },
        desc: { en: 'Remote ETag changed (weak W/"..." stripped via normalizeS3Etag).', zh: '远端 ETag 已改变（经 normalizeS3Etag 剥离 Cloudflare R2 弱 ETag 前缀）。' },
        meta: 'remoteETag != baselineETag',
      },
      action: {
        title: { en: 'Keep both versions', zh: '保留双方 · 生成冲突副本' },
        desc: { en: 'Saves local edits as "<name> (conflicted copy yyyy-MM-dd HHmmss).md" and downloads remote cleanly.', zh: '将本地版本另存为带时间戳的 conflicted copy 副本，同时拉取远端版本，零内容丢失。' },
        meta: 'Accept-Encoding: identity · If-Match',
      },
      footnote: {
        en: 'Conditional headers prevent silent last-write-wins overwrites; .looma/ and .obsidian/ are excluded from sync.',
        zh: '通过条件请求头拒绝静默覆写；.looma/ 与 .obsidian/ 目录自动排除同步，各端保留独立配置。',
      },
    },
  ] as SyncScenario[],
};

export const WEAVE_COPY = {
  tag: { en: 'Weave, Sync & Safe Writes', zh: 'Weave 织链、R2 同步与安全写入' },
  title: {
    en: 'Connected Notes, Safe Sync & Solid Storage',
    zh: '智能织链、安全双向同步与并发防护',
  },
  sub: {
    en: 'Hybrid link discovery · Cloudflare R2 / S3 Remotely Save · Three-layer Safe Writes',
    zh: '混合语义织链 · R2/S3 双向同步 · 三层 Safe Writes 写入防护',
  },
  ctaPrimary: { en: 'Try Semantic Search Probe', zh: '体验语义检索对比' },
  ctaSecondary: { en: 'Architecture & Evolution', zh: '查看架构边界与演进' },
  statement: {
    en: 'Most mobile note apps either lock you into a proprietary cloud database or leave plain Markdown files fragile under sync. Looma blends local similarity discovery with three-layer atomic file protection and account-free R2/S3 sync.',
    zh: '多数移动端笔记要么把数据锁死在私有云数据库，要么在多端同步时极易覆盖丢稿。Looma 在本机完成语义织链的同时，用三层原子防护与无需账号的 R2/S3 双向同步守住每份纯文本。',
  },
  cards: [
    {
      badge: { en: 'Weave discovery', zh: '混合信号推荐' },
      title: { en: 'Turn isolated notes into an interconnected graph', zh: '让孤立草稿自己长出双向关联' },
      body: {
        en: 'Weave blends 768-dim cosine similarity with keyword signals to surface unlinked related notes right while you read.',
        zh: 'Weave 融合余弦向量相似度与关键词信号，在阅读时自动发现尚未建立链接的相关笔记。',
      },
      bullets: [
        { en: 'Preview target passages before committing a [[wiki link]]', zh: '插入 [[双链]] 前先预览目标段落，拒绝盲链' },
        { en: 'Filter with "Hide linked" and persist pin/dismiss state in looma_search.db', zh: '支持“隐藏已链接”筛选，并在 looma_search.db 记住偏好' },
        { en: 'Live Backlinks strip lists incoming references without full-disk scans', zh: '阅读页底部即时显示反向链接，免去全盘扫描' },
      ],
      mbg: '#e4e9f4',
      images: ['assets/screenshots/weave.png', 'assets/screenshots/note-read.png'],
    },
    {
      badge: { en: 'R2 / S3 two-way sync', zh: 'R2 / S3 双向同步' },
      title: { en: 'Sync without an account, compatible with Obsidian', zh: '无需账号，与 Obsidian Remotely Save 互通' },
      body: {
        en: 'Pure-function SyncPlanner diffs local files, remote objects, and looma_sync.db baselines; WorkManager runs dataSync in the foreground.',
        zh: '纯函数 SyncPlanner 对比本地、远端与 looma_sync.db 基线生成计划；WorkManager 前台服务保证切后台不断连。',
      },
      bullets: [
        { en: 'First sync preview uploads 15 files · 86.91 kB and deletes nothing', zh: '首次同步先预览（如 15 文件 / 86.91 kB），零删除保护' },
        { en: 'Accept-Encoding: identity & weak ETag W/ stripping on HEAD/DELETE', zh: 'HEAD/DELETE 显式 identity 并剥离 Cloudflare R2 弱 ETag' },
        { en: 'Callback NoteStore.applyExternalChanges() refreshes index & vectors cleanly', zh: '通过回调刷新索引与向量库，无需跨 feature 直接导入' },
      ],
      mbg: '#e9eef6',
      images: ['assets/screenshots/sync-preview.png', 'assets/screenshots/sync.png'],
    },
    {
      badge: { en: 'Safe Writes', zh: '三层安全写入' },
      title: { en: 'Atomic protection against concurrent edits & crashes', zh: '面对外部编辑与中途崩溃依然零静默丢数据' },
      body: {
        en: 'NoteStore is the single write entry for notes, folders, and trash—guarded by three coordinated defenses.',
        zh: 'NoteStore 是笔记、文件夹与回收站的唯一写入入口，由三层协同机制保护磁盘文件安全。',
      },
      bullets: [
        { en: 'VaultWriteCoordinator path Mutex in Dispatchers.IO + NonCancellable', zh: '按规范化路径分配 Mutex，NonCancellable 防止退页中断落盘' },
        { en: 'SHA-256 NoteRevision checks create conflict copies when disk changed', zh: '保存前校验 SHA-256 修订哈希，外部已改则自动保留冲突副本' },
        { en: 'VaultRelocation writes .looma/operations/ journal and recovers on launch', zh: '重命名批量改链先写操作日志，中断后启动调用 recoverPending() 续跑' },
      ],
      mbg: '#e4e9f4',
      images: ['assets/screenshots/home.png', 'assets/screenshots/vault-gate.png'],
    },
    {
      badge: { en: 'S3 Image Bed & Keystore', zh: 'S3 图床与硬件加密' },
      title: { en: 'Local attachments by default, optional SigV4 image bed', zh: '默认本地附件离线可用，按需启用加密图床' },
      body: {
        en: 'Images up to 12 MiB name by SHA-256 first 16 hex chars. Share one R2/S3 bucket with non-overlapping vault/ and images/ prefixes.',
        zh: '支持最大 12 MiB 图片，按内容 SHA-256 前 16 位命名；与双向同步共用存储桶时只需错开前缀（如 vault/ 与 images/）。',
      },
      bullets: [
        { en: 'Separate Android Keystore AES-256-GCM keys for sync vs image bed', zh: '同步凭据与图床密钥在 Android Keystore 中分钥独立加密' },
        { en: 'Custom AWS SigV4 request signer (core/s3/S3RequestSigner.kt) via Ktor', zh: '基于 Ktor 自实现 AWS SigV4 签名，不绑死重型云 SDK' },
        { en: 'HTTPS enforced in release; debug permits localhost / 10.0.2.2 MinIO', zh: 'Release 强制 HTTPS；Debug 支持连本地 MinIO 联调' },
      ],
      mbg: '#e9eef6',
      images: ['assets/screenshots/models.png', 'assets/screenshots/dark-home.png'],
    },
  ] as WeaveCard[],
};

export const GEMMA_COPY = {
  badge: { en: 'LiteRT-LM 0.19.1 · EmbeddingGemma 2 (270M)', zh: 'LiteRT-LM 0.19.1 · EmbeddingGemma 2 (270M)' },
  titleA: { en: 'Keyword search hits zero.', zh: '字面关键词搜不到时，' },
  titleB: { en: 'Meaning connects everything.', zh: '语义向量依然直达答案。' },
  desc: {
    en: '<strong>EmbeddingGemma 2</strong> (157 MiB / 164.6 MB, SHA-256 verified) runs purely on <code>Backend.CPU()</code> to embed heading-aware Markdown passages into 768-dim vectors. Query across English prompts and Chinese notes completely offline.',
    zh: '<strong>EmbeddingGemma 2</strong>（157 MiB / 164.6 MB，SHA-256 校验）纯 CPU 运行，按标题切分段落并编码为 768 维单位向量。即使中英文跨语言提问，也能在断网环境下按含义精准召回。',
  },
  legend: [
    { cls: 'lg--en', label: { en: 'English query', zh: '英文笔记/提问' } },
    { cls: 'lg--zh', label: { en: '中文笔记', zh: '中文笔记' } },
    { cls: 'lg--code', label: { en: 'RaTeX & Code', zh: '公式与代码' } },
    { cls: 'lg--links', label: { en: '[[Wiki Links]]', zh: '[[双向链接]]' } },
  ],
  note: {
    en: 'Conceptual 3D illustration of cosine clustering inside PassageVectorStore (768 dims).',
    zh: '概念示意图：呈现 PassageVectorStore 中 768 维向量按语义主题聚拢的余弦检索原理。',
  },
  probeTitle: { en: 'Compare Keyword vs. On-Device Semantic Search', zh: '实地对比：关键词搜索 vs 端侧 EmbeddingGemma 2' },
  keywordCol: { en: 'Keyword Match Only', zh: '传统关键词匹配' },
  semanticCol: { en: 'EmbeddingGemma 2 + Weave', zh: 'EmbeddingGemma 2 端侧语义' },
  emptyKeyword: {
    en: '0 exact keyword hits — matches real capture keyword-search.png ("No matching notes").',
    zh: '返回 0 条结果——与真机截图 keyword-search.png（“No matching notes”）一致。',
  },
  probes: [
    {
      id: 'drink',
      query: 'drink to make at home',
      keywordHits: 0,
      explanation: {
        en: 'Verified in recording 02 & semantic-search.png: "冷萃咖啡.md" contains zero literal words matching "drink" or "home", yet cross-lingual semantic search ranks it #1.',
        zh: '实录 02 与 semantic-search.png 验证：《冷萃咖啡.md》没有任何英文词匹配 “drink” 或 “home”，但跨语言语义检索将其排在首位。',
      },
      semanticHits: [
        { path: '冷萃咖啡.md', score: 'Rank #1', reason: { en: '1. 将粗磨咖啡粉倒入玻璃冷萃瓶，缓缓注入冷水…', zh: '冷萃咖啡制作步骤与冷藏萃取配方' } },
        { path: '欢迎使用 Looma.md', score: 'Related', reason: { en: 'Demo vault guide & cross-topic overview', zh: '演示库总览与双链引导内容' } },
      ],
    },
    {
      id: 'memory',
      query: 'avoid OOM running two models on phone',
      keywordHits: 0,
      explanation: {
        en: 'Retrieves the qualitative memory-tuning note discussing LocalModelSession.leaseGeneration mutual exclusion on <6 GB RAM devices.',
        zh: '即使不输入具体类名，也能命中讨论 <6 GB 内存互斥租约（leaseGeneration）的端侧调优笔记。',
      },
      semanticHits: [
        { path: '研究/端侧大模型内存与推理调优.md', score: 'Rank #1', reason: { en: 'leaseGeneration mutex, GPU→CPU fallback & 30s idle unload', zh: '低内存互斥租约、CPU 回退与 30 秒空闲释放' } },
        { path: '研究/端侧语义检索架构.md', score: 'Related', reason: { en: 'Pure Backend.CPU() strategy & PassageVectorStore isolation', zh: '纯 CPU 向量推理选型与独立向量库设计' } },
      ],
    },
    {
      id: 'cards-zh',
      query: '如何用卡片做阅读思考',
      keywordHits: 1,
      keywordSample: {
        path: '阅读/Zettelkasten 与卡片盒笔记法.md',
        reason: { en: 'Matches literal "卡片" token in title/body', zh: '标题与正文命中字面词“卡片”' },
      },
      explanation: {
        en: 'Semantic search connects Chinese card-note queries with both Zettelkasten principles and the curated technical reading list.',
        zh: '在字面匹配“卡片”之外，语义搜索还将中文阅读思考问题关联到《技术阅读书单》与《本地优先软件七大原则》。',
      },
      semanticHits: [
        { path: '阅读/Zettelkasten 与卡片盒笔记法.md', score: 'Rank #1', reason: { en: 'Bottom-up knowledge graph via atomic Markdown cards', zh: '自底向上生长的原子卡片双链网络' } },
        { path: '阅读/技术阅读书单.md', score: 'Related', reason: { en: 'Linked reading notes & local-first references', zh: '双向链接《本地优先软件七大原则》与核心书目' } },
      ],
    },
  ] as SemanticProbe[],
  cards: [
    {
      kicker: { en: 'Runtime · Pure CPU & Smart Lease', zh: '推理策略 · 纯 CPU 与低内存协同' },
      title: { en: 'Consistent across chipsets, coordinated with Gemma 4', zh: '跨机型驱动稳定，与大模型协同防 OOM' },
      body: {
        en: 'Consolidating EmbeddingGemma 2 on Backend.CPU() avoids fragmented vendor NPU SDKs. LocalModelSession coordinates memory with Gemma 4 and unloads weights automatically on onTrimMemory.',
        zh: '统一收敛至 Backend.CPU() 避免多家 NPU 驱动碎片化与包体膨胀；LocalModelSession 在低内存设备上与 Gemma 4 互斥并响应 onTrimMemory 及时释放权重。',
      },
      linkLabel: { en: 'Watch Recording 02', zh: '观看实录 02 演示' },
      linkHref: '#gallery',
    },
    {
      kicker: { en: 'Storage · Isolated SQLite', zh: '隔离存储 · 独立向量库' },
      title: { en: 'Incremental WorkManager indexing', zh: 'WorkManager 增量构建与实时取消' },
      body: {
        en: 'Changed notes trigger SemanticSearchWorkers with accurate queued, running, partial-failure, and cancel states. Keeping PassageVectorStore separate from Room enables clean model upgrades.',
        zh: '变更笔记触发后台增量重算，精准上报排队、运行、部分失败与取消状态；独立于 Room 的向量表让后续切换模型无需繁重数据库迁移。',
      },
      linkLabel: { en: 'Inspect Architecture Map', zh: '查看分层架构图' },
      linkHref: '#evolution',
    },
  ],
};

export const EVOLUTION_COPY = {
  kicker: { en: 'Defense Engineering Brief · Verified Metrics', zh: '答辩工程总览 · 全量数据核对自源码与构建产物' },
  title: { en: 'Built to inspect,\nverified by gates.', zh: '经得起评委深挖，\n由门禁守护边界。' },
  sub: {
    en: 'Every metric below is read directly from Looma v0.5.0 source files, latest testDebugUnitTest XML, lint-results-debug.xml, and release APKs—zero fabricated benchmarks.',
    zh: '以下数字均直接提取自 Looma v0.5.0 源码、最新单测 XML、Lint 报告与正式签名 APK，不掺杂任何虚构跑分。',
  },
  kpis: [
    { val: '251', c: '#8ab4f8', lbl: { en: 'Kotlin main files', zh: 'Kotlin 源文件' }, sub: { en: 'core 79 · feature 166 · nav 3 · app 3', zh: 'core 79 · feature 166 · nav 3 · 入口 3' } },
    { val: '398', c: '#81c995', lbl: { en: 'Active unit tests', zh: '活跃单元测试' }, sub: { en: '60 suites · 0 fail · 0 error', zh: '60 套全部通过 · 0 失败 / 0 错误' } },
    { val: '0', c: '#81c995', lbl: { en: 'Lint Errors / Fatal', zh: 'Lint 错误 / 致命' }, sub: { en: 'CI automated lintDebug gate', zh: 'lintDebug 门禁零错误' } },
    { val: '2', c: '#fdd663', lbl: { en: 'Custom Gradle gates', zh: '自定义架构门禁' }, sub: { en: 'verifyFeatureBoundaries & Typography', zh: '依赖边界 + 字体规范强制校验' } },
    { val: '37.93', c: '#d7aefb', lbl: { en: 'MiB Release APK', zh: 'MiB 正式版 APK' }, sub: { en: 'arm64-v8a · R8 · 39.77 MB', zh: 'arm64-v8a · R8 · Baseline Profile' } },
    { val: '2', c: '#f6aea9', lbl: { en: 'Gradle modules', zh: 'Gradle 构建模块' }, sub: { en: ':app + :baselineprofile', zh: ':app 主工程 + 基线配置生成' } },
  ],
  archTitle: { en: 'Interactive Layer & Boundary Inspector', zh: '交互式分层架构与依赖边界检视器' },
  archSub: { en: 'Click any layer to highlight allowed dependencies and Gradle-enforced rules.', zh: '点击任意分层，高亮其允许依赖方向与 verifyFeatureBoundaries 门禁规则。' },
  archLayers: [
    {
      id: 'nav',
      label: 'navigation/ + app entry',
      count: { en: '6 .kt files', zh: '6 个 .kt 文件' },
      packages: ['LoomaApp (by lazy)', 'MainActivity', 'LaunchGate', 'LoomaRoute', 'LoomaNavGraph', 'LoomaNavigationRail'],
      allowedTargets: ['feature', 'core'],
      summary: {
        en: 'Manual by-lazy dependency assembly inside LoomaApp keeps the entire dependency graph readable with zero DI codegen. Navigation 3 defines 12 @Serializable routes and 4 top-level rail entries.',
        zh: 'LoomaApp 使用 by lazy 手动装配全部服务，无需代码生成即可一眼看清依赖图；Navigation 3 定义 12 个 @Serializable 路由与 4 个顶层导航入口（笔记 / 助手 / 回收站 / 设置）。',
      },
      rules: [
        { kind: 'allow', text: { en: 'Coordinates feature/* screens and wires callbacks like NoteStore.applyExternalChanges()', zh: '允许装配 feature/* 并以回调解耦跨模块联动（如同步后刷新索引）' } },
        { kind: 'info', text: { en: 'Includes 40,601-line generated Baseline Profile for startup & scrolling', zh: 'Release 集成 :baselineprofile 生成的 40,601 行启动与滑动优化配置' } },
      ],
    },
    {
      id: 'feature',
      label: 'feature/*',
      count: { en: '166 .kt · 8 packages', zh: '166 个 .kt · 8 模块' },
      packages: ['agent (39)', 'note (34)', 'search (30)', 'home (20)', 'sync (17)', 'imagebed (15)', 'settings (7)', 'vault (4)'],
      allowedTargets: ['core'],
      summary: {
        en: 'Each feature exposes a single StateFlow per ViewModel (unidirectional data flow). Cross-feature communication is strictly restricted to tiny api/ contracts.',
        zh: '各功能模块遵循单向数据流（每页单一 StateFlow）；功能之间严禁直接互引内部实现，仅允许依赖对方极简的 api/ 契约包。',
      },
      rules: [
        { kind: 'allow', text: { en: 'Allowed cross-feature imports: api/ contracts only (ImageInserter, NoteWeaveHost, NoteSearch)', zh: '跨模块仅允许导入对方 api/ 接口包（ImageInserter、NoteWeaveHost、NoteSearch）' } },
        { kind: 'block', text: { en: 'Blocked by Gradle: importing another feature’s internal/UI/data package fails check', zh: '门禁禁止：直接导入其他 feature 的内部实现会导致 ./gradlew check 构建失败' } },
        { kind: 'block', text: { en: 'Blocked by verifyTypography: hardcoded fontSize/fontWeight outside core/ui/theme/', zh: '门禁禁止：在 core/ui/theme/ 与 markdown/ 外硬编码字体样式会触发构建失败' } },
      ],
    },
    {
      id: 'core',
      label: 'core/*',
      count: { en: '79 .kt · 10 packages', zh: '79 个 .kt · 10 子包' },
      packages: ['ui (33)', 'index (9)', 'note (9)', 'markdown (7)', 'model (7)', 'localmodel (4)', 's3 (4)', 'vault (4)', 'http (1)', 'security (1)'],
      allowedTargets: ['storage'],
      summary: {
        en: 'Reusable infrastructure covering direct Markdown file I/O, pure-Kotlin parser, Safe Writes, LiteRT-LM downloader/session, custom AWS SigV4 S3 client, and Android Keystore AES-256-GCM.',
        zh: '沉淀通用基础设施：磁盘安全读写、纯 Kotlin Markdown 解析、LiteRT-LM 下载与生命周期、自实现 AWS SigV4 S3 客户端与 Keystore 硬件加密。',
      },
      rules: [
        { kind: 'block', text: { en: 'Blocked: core/* must NEVER import feature/* or legacy com.example.looma.data.*', zh: '门禁禁止：core/* 严禁反向依赖任何 feature/* 或遗留 data/ 包' } },
        { kind: 'block', text: { en: 'Blocked: core/markdown/ forbids android.* & androidx.* for pure JVM unit testing', zh: '门禁禁止：core/markdown/ 严禁导入 android.* 与 androidx.*，保障纯 JVM 快测' } },
        { kind: 'block', text: { en: 'Blocked: core/note/ and core/model/ must NOT import core/index/', zh: '门禁禁止：core/note/ 与 core/model/ 不得依赖派生索引层 core/index/' } },
      ],
    },
    {
      id: 'storage',
      label: 'Storage, SQLite & External',
      count: { en: '7 isolated targets', zh: '7 类物理隔离存储与服务' },
      packages: ['*.md & .looma/', 'looma_index.db', 'looma_search.db', 'looma_sync.db', 'PassageVectorStore', 'ADK Room + AppSearch', 'R2/S3 & LLM APIs'],
      allowedTargets: [],
      summary: {
        en: 'Physical separation guarantees that upgrading an embedding model, resetting sync state, or clearing Agent chat history never touches a single user Markdown note.',
        zh: '物理隔离确保存储职责清晰：重建向量库、重置同步基线或清空助手会话，永远不会损伤磁盘上的任何一篇 Markdown 笔记。',
      },
      rules: [
        { kind: 'allow', text: { en: 'Vault files (*.md) stay the sole source of truth; everything else is rebuildable or scoped', zh: '磁盘 *.md 始终为唯一内容真源，其余索引与向量库均可独立重建' } },
        { kind: 'info', text: { en: 'Credentials stored in separate Keystore AES-256-GCM aliases (agent, sync, imagebed)', zh: '三类云端凭据（助手、同步、图床）分别使用独立 Keystore AES-256-GCM 密钥' } },
      ],
    },
  ] as ArchLayerSpec[],
  evoTableHead: [
    { en: 'Dimension', zh: '维度' },
    { en: 'v0.3.0 (db2d46d)', zh: 'v0.3.0 (中期基线)' },
    { en: 'v0.4.0 (e0814a8)', zh: 'v0.4.0 (架构重构)' },
    { en: 'v0.5.0 (Current)', zh: 'v0.5.0 (当前答辩版)' },
  ],
  evoRows: [
    [
      { en: 'Gradle Modules', zh: 'Gradle 模块' },
      { en: '5 (:app, :markdown-core, :embedding, 2 benchmarks)', zh: '5 个（拆散为多库与基准模块）' },
      { en: '2 (:app + :baselineprofile)', zh: '2 个（:app + :baselineprofile）' },
      { en: '2 + automated boundary & typography gates', zh: '2 个 + 边界与字体双重自动化门禁' },
    ],
    [
      { en: 'Release APK (arm64-v8a)', zh: 'Release APK 体积' },
      { en: '29.58 MiB (31.02 MB)', zh: '29.58 MiB (31.02 MB)' },
      { en: '37.28 MiB (39.09 MB)', zh: '37.28 MiB (39.09 MB)' },
      { en: '37.93 MiB (39.77 MB) · R8 + Baseline Profile', zh: '37.93 MiB (39.77 MB) · R8 + 基线配置' },
    ],
    [
      { en: 'Vault Agent', zh: '笔记库助手' },
      { en: 'Custom loop + Firebase AI Logic', zh: '自研工具循环 + Firebase AI Logic' },
      { en: 'Removed during lean refactor', zh: '重构精简期间暂时裁剪' },
      { en: 'Google ADK 2.2.0 · Gemma 4 E2B/E4B · 3 cloud APIs · Skills & AppSearch', zh: 'Google ADK 2.2.0 · Gemma 4 · 云端 3 协议 · 技能与记忆' },
    ],
    [
      { en: 'Vault Two-Way Sync', zh: '双向同步' },
      { en: 'Legacy data-layer R2/S3 sync', zh: '旧数据层 R2/S3 同步' },
      { en: 'Removed during lean refactor', zh: '重构精简期间暂时裁剪' },
      { en: 'Rebuilt feature/sync/ · SyncPlanner · weak ETag fix · WorkManager', zh: 'feature/sync/ 重建 · 首次预览 · 弱 ETag 修复 · 前台服务' },
    ],
    [
      { en: 'Semantic Search', zh: '端侧语义检索' },
      { en: 'Early multi-backend prototype', zh: '早期多后端原型' },
      { en: 'CPU-only LiteRT-LM EmbeddingGemma 2', zh: '纯 CPU LiteRT-LM EmbeddingGemma 2' },
      { en: 'CPU LiteRT-LM 0.19.1 + Gemma 4 low-RAM lease mutex', zh: 'CPU LiteRT-LM 0.19.1 + 低内存租约协同' },
    ],
    [
      { en: 'Docs & Sample Vault', zh: '文档与演示库' },
      { en: 'English-first basics', zh: '基础英文说明' },
      { en: 'Realigned architecture notes', zh: '重构架构说明' },
      { en: 'Full EN/ZH bilingual guides + 14-note CN vault & 2 skills', zh: '全站中英双语文档 + 14 篇演示库 + 2 自定义技能' },
    ],
  ],
  fixesTitle: { en: 'Real Device-Verified Fixes', zh: '真机闭环暴露并修复的典型硬核问题' },
  fixes: [
    {
      sha: '1e4724b',
      tag: { en: 'Sync · Cloudflare R2', zh: '同步 · Cloudflare R2' },
      title: { en: 'Weak ETag (W/"...") & safe conditional DELETE', zh: '弱 ETag 导致条件删除误判与空 ETag 防护' },
      body: {
        en: 'Cloudflare R2 edge compression can return weak ETags (<code>W/"..."</code>) on HEAD/DELETE. Fixed by sending explicit <code>Accept-Encoding: identity</code>, adding <code>normalizeS3Etag()</code> in S3XmlParser, rejecting empty expected ETags prior to remote delete, and adding 6 regression unit tests.',
        zh: '真机联调发现 Cloudflare R2 边缘压缩可能返回 RFC 9110 弱 ETag（<code>W/"..."</code>）导致条件删除失败。修复方案：在 HEAD/DELETE 上显式发送 <code>Accept-Encoding: identity</code>，在 S3XmlParser 中统一剥离 <code>W/</code> 前缀，删除前拒绝空预期 ETag，并补充 6 条回归单测。',
      },
    },
    {
      sha: '0506731',
      tag: { en: 'Release · R8 ProGuard', zh: '发版 · R8 混淆' },
      title: { en: 'SnakeYAML class names stripped in minified builds', zh: 'R8 Release 混淆破坏 SKILL.md frontmatter 解析' },
      body: {
        en: 'Debug builds passed, yet R8 release minification broke ADK <code>SkillToolset</code> when parsing YAML frontmatter in <code>SKILL.md</code>. Diagnosed on real hardware and resolved cleanly via <code>-keepnames class org.yaml.snakeyaml.**</code> in <code>proguard-rules.pro</code>.',
        zh: 'Debug 包一切正常，但开启 R8 压缩后的 Release 包在加载 <code>SKILL.md</code> 时因 SnakeYAML 类名被混淆导致解析失败。通过真机验收定位后，在 <code>proguard-rules.pro</code> 精准增补 <code>-keepnames class org.yaml.snakeyaml.**</code>，保留压缩收益的同时恢复技能加载。',
      },
    },
  ],
  honestyNote: {
    en: 'Transparency note for reviewers: Qualitative evaluation and tuning notes inside docs/sample-vault/ (e.g., 端侧向量检索评测记录.md) are illustrative demo notes for showcasing Weave and Agent retrieval—they are NOT synthetic benchmark scores, and we do not display invented latency/recall numbers on this page.',
    zh: '答辩透明性说明：docs/sample-vault/ 中的《端侧向量检索评测记录》等文档属于演示 Weave 与助手召回的定性示例笔记，不包含可复现基准测试原始跑分；本展示页严格遵循实事求是原则，仅展示来自真实源码、测试 XML、Lint 报告与 APK 产物的可核验数据。',
  },
};

export const GET_COPY = {
  title: { en: 'Get Looma\n& Build Specs', zh: '获取与\n工程规格' },
  cols: [
    { en: 'Deliverable', zh: '组件 / 产物' },
    { en: 'Format', zh: '形态与格式' },
    { en: 'Requirement', zh: '运行 / 构建条件' },
    { en: 'Integrity & Privacy', zh: '安全与隐私机制' },
    { en: 'Access', zh: '获取入口' },
  ],
  rows: [
    {
      target: '#gallery',
      accent: '#4285f4',
      icon: 'gallery',
      name: { en: 'Looma Android', zh: 'Looma Android 客户端' },
      sub: { en: 'v0.5.0 · arm64-v8a · 37.93 MiB', zh: 'v0.5.0 正式版 · arm64-v8a · 37.93 MiB' },
      cells: [
        { label: { en: 'Format', zh: '形态' }, kind: 'text', text: { en: 'Signed Release APK (R8)', zh: 'V3 签名 Release APK (R8)' } },
        { label: { en: 'Requirement', zh: '条件' }, kind: 'text', text: { en: 'Android 9.0+ (API 28–37)', zh: 'Android 9.0+ (API 28–37)' } },
        { label: { en: 'Privacy', zh: '机制' }, kind: 'text', text: { en: 'Zero account · Offline first', zh: '零账号 · 本地优先' } },
        { label: { en: 'Access', zh: '入口' }, kind: 'link', text: { en: 'GitHub Releases', zh: 'GitHub Releases' }, href: RELEASES_URL },
      ],
    },
    {
      target: '#evolution',
      accent: '#19b94e',
      icon: 'edit',
      name: { en: 'Build from Source', zh: '从源码编译检查' },
      sub: { en: 'AGP 9.5 · Kotlin 2.4.21', zh: 'AGP 9.5 · Kotlin 2.4.21' },
      cells: [
        { label: { en: 'Format', zh: '形态' }, kind: 'text', text: { en: 'Gradle 9.6 (:app, :baselineprofile)', zh: 'Gradle 9.6 双模块工程' } },
        { label: { en: 'Requirement', zh: '条件' }, kind: 'text', text: { en: 'JDK 25 · Android SDK 37.1', zh: 'JDK 25 · Android SDK 37.1' } },
        { label: { en: 'Quality', zh: '门禁' }, kind: 'text', text: { en: '398 tests · 2 custom checks', zh: '398 单测 · 2 项架构门禁' } },
        { label: { en: 'Source', zh: '源码' }, kind: 'dashed', text: { en: 'Inspect Source', zh: '访问仓库源码' }, href: GITHUB_URL },
      ],
    },
    {
      target: '#agent',
      accent: '#7e57c2',
      icon: 'cpu',
      name: { en: 'On-Device Models', zh: '端侧 LiteRT-LM 模型' },
      sub: { en: 'EmbeddingGemma 2 + Gemma 4', zh: '语义向量 + 生成式助手模型' },
      cells: [
        { label: { en: 'Size', zh: '体积' }, kind: 'text', text: { en: '157 MiB / 2.59 GB / 3.66 GB', zh: '157 MiB / 2.59 GB / 3.66 GB' } },
        { label: { en: 'Inference', zh: '推理' }, kind: 'text', text: { en: 'CPU / GPU-first + SAF import', zh: 'CPU / GPU 优先 + 本地导入' } },
        { label: { en: 'Integrity', zh: '校验' }, kind: 'text', text: { en: 'SHA-256 resumable download', zh: '断点续传 + SHA-256 校验' } },
        { label: { en: 'Setup', zh: '配置' }, kind: 'link', text: { en: 'Agent Section', zh: '查看模型详情' }, href: '#agent' },
      ],
    },
    {
      target: '#weave',
      accent: '#fbbc04',
      icon: 'sync',
      name: { en: 'R2/S3 Sync & Bed', zh: 'R2/S3 同步与图床' },
      sub: { en: 'Obsidian Remotely Save layout', zh: '兼容 Remotely Save 未加密布局' },
      cells: [
        { label: { en: 'Storage', zh: '存储' }, kind: 'text', text: { en: 'Plain .md + 12 MiB images', zh: '纯 .md + 12 MiB 图片上限' } },
        { label: { en: 'Engine', zh: '机制' }, kind: 'text', text: { en: 'WorkManager dataSync foreground', zh: 'WorkManager 前台同步服务' } },
        { label: { en: 'Credentials', zh: '密钥' }, kind: 'text', text: { en: 'Separate Keystore AES-256-GCM', zh: '独立 Keystore 硬件加密' } },
        { label: { en: 'Guide', zh: '文档' }, kind: 'dashed', text: { en: 'Sync Guide', zh: '阅读同步指南' }, href: `${DOCS_URL}/guides/sync.zh-CN.md` },
      ],
    },
  ] as MatrixRow[],
  buildCommand: 'cd android && ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:verifyTypography :app:verifyFeatureBoundaries',
  copyLabel: { en: 'Copy CI command', zh: '复制 CI 全检命令' },
  copiedLabel: { en: 'Copied!', zh: '已复制' },
  ciSteps: [
    {
      cmd: 'android-ci.yml · step 1–2',
      desc: { en: ':app:assembleDebug & :app:testDebugUnitTest (JDK 25 Temurin, ubuntu-latest)', zh: '自动编译 Debug 包并运行全部 60 套 / 398 个单元测试' },
    },
    {
      cmd: 'android-ci.yml · step 3',
      desc: { en: ':app:lintDebug + :app:verifyTypography + :app:verifyFeatureBoundaries', zh: '强制校验零 Lint 错误、排版规范与单向模块依赖边界' },
    },
    {
      cmd: 'android-release.yml',
      desc: { en: 'V3 signing check, apksigner verify, SHA256SUMS.txt & R8 mapping.txt artifact', zh: 'Tag 与版本号对齐 → 强制验签 → 生成校验和与 R8 mapping 附件' },
    },
  ],
};

export const FAQ_COPY = {
  title: { en: 'Defense\nQ&A.', zh: '答辩常见\n问题。' },
  sub: {
    en: 'Aligned with Looma v0.5.0 bilingual guides and verified source code.',
    zh: '以下回答均严格对齐 Looma v0.5.0 双语文档与源码实现。',
  },
  subLink: { en: 'Browse full docs on GitHub', zh: '查阅 GitHub 双语文档' },
  groups: [
    {
      id: 'faq-vault',
      accent: '#4285f4',
      icon: 'gallery',
      title: { en: 'Vault & Obsidian', zh: '笔记库与权限' },
      sub: { en: 'Plain .md · Storage', zh: '本地存储 · 权限说明' },
      items: [
        {
          q: { en: 'Why does Looma request All Files Access?', zh: '为什么 Looma 需要所有文件访问权限？' },
          a: {
            en: 'Looma reads and writes <code>.md</code> files in-place via <code>java.io.File</code> so Obsidian, Syncthing, and Git open the exact same folder without copying the vault. It only touches the vault folder you explicitly connect. Android 9–10 use legacy storage permission.',
            zh: 'Looma 通过 <code>java.io.File</code> 原地读写 <code>.md</code> 文件，让 Obsidian、Syncthing 与 Git 直接共享同一份目录而无需整库复制。Looma 仅访问你主动选定的笔记库文件夹（Android 9–10 使用常规存储读写权限）。',
          },
        },
        {
          q: { en: 'What are the file size and filename limits?', zh: '单文件大小和文件名长度有限制吗？' },
          a: {
            en: 'Single Markdown note: <code>2 MiB</code>. Inserted image: <code>12 MiB</code>. Filename length: <code>72</code> characters. Note on sync filter: <code>SyncFileFilter.kt</code> currently enforces <code>100 MiB</code> in code (earlier docs list 20 MiB).',
            zh: '单篇笔记上限 <code>2 MiB</code>，插入图片上限 <code>12 MiB</code>，文件名上限 <code>72</code> 个字符。同步过滤方面：实际源码 <code>SyncFileFilter.kt</code> 当前限制为 <code>100 MiB</code>（较早文档表述为 20 MiB，后续可统一文档）。',
          },
        },
        {
          q: { en: 'Where do deleted notes and conflict copies go?', zh: '删除的笔记和冲突副本放在哪里？' },
          a: {
            en: 'Deleted notes move into <code>.looma/trash/</code> inside the vault so you can restore them anytime. Concurrent edits save <code>&lt;name&gt; (conflicted copy yyyy-MM-dd HHmmss).md</code> beside the note so neither version is lost.',
            zh: '删除的笔记移入笔记库内的 <code>.looma/trash/</code>，在回收站随时可还原。双端并发冲突时保存为同目录下的 <code>&lt;文件名&gt; (conflicted copy yyyy-MM-dd HHmmss).md</code>，保留双方内容。',
          },
        },
      ],
    },
    {
      id: 'faq-agent',
      accent: '#7e57c2',
      icon: 'bot',
      title: { en: 'ADK Agent & Privacy', zh: 'ADK 助手与隐私' },
      sub: { en: 'Google ADK 2.2.0', zh: '端云双模 · 安全边界' },
      items: [
        {
          q: { en: 'How is v0.5.0 Agent different from v0.3.0 Ask?', zh: 'v0.5.0 的助手与 v0.3.0 的 Ask 有何本质区别？' },
          a: {
            en: 'v0.3.0 used a custom loop and Firebase AI Logic. v0.5.0 removes Firebase and rebuilds on <strong>Google ADK 2.2.0</strong> with unified <code>LiteRtLmAdkModel</code> (Gemma 4 E2B/E4B + SAF import) and 3 native cloud protocols, plus Room vault-isolated sessions, sliding-window compaction, on-device AppSearch memory, and <code>SkillToolset</code>.',
            zh: 'v0.3.0 采用自研循环与 Firebase AI Logic；v0.5.0 彻底移除 Firebase，基于 <strong>Google ADK 2.2.0</strong> 重建，统一承接端侧 Gemma 4（及本地 <code>.litertlm</code> 导入）与三类云端协议，并新增分库 Room 历史、滑动压缩、AppSearch 跨会话记忆与 <code>SkillToolset</code>。',
          },
        },
        {
          q: { en: 'Does the Agent ever send notes out or overwrite files?', zh: '助手会私自上传笔记或改写原文件吗？' },
          a: {
            en: 'When using an on-device model, zero note content leaves your phone. Cloud providers only receive excerpts when you explicitly select and query them. The Agent exposes <strong>read-only tools only</strong>—files are written exclusively when you tap <strong>Save as note</strong>.',
            zh: '使用端侧模型时数据完全不出设备；仅在你主动选择并提问云端模型时才发送相关片段。且助手仅挂载<strong>只读工具</strong>，唯有用户主动点击<strong>另存为笔记</strong>才会经 <code>NoteStore</code> 落盘。',
          },
        },
        {
          q: { en: 'Why must custom SKILL.md omit UTF-8 BOM?', zh: '为什么自定义 SKILL.md 必须是无 BOM 的 UTF-8？' },
          a: {
            en: 'ADK’s YAML frontmatter parser checks for <code>---</code> at the very start of the file. A UTF-8 BOM prepends invisible bytes that prevent recognizing <code>name</code> and <code>description</code>.',
            zh: 'YAML frontmatter 解析器要求文件开头严格为 <code>---</code>。带 BOM 的 UTF-8 会在开头插入不可见字节，导致无法识别必填项 <code>name</code> 与 <code>description</code>。',
          },
        },
      ],
    },
    {
      id: 'faq-ai',
      accent: '#fbbc04',
      icon: 'cpu',
      title: { en: 'Semantic Search & Weave', zh: '端侧语义与 Weave' },
      sub: { en: 'EmbeddingGemma 2 · CPU', zh: '768 维离线推理' },
      items: [
        {
          q: { en: 'Is downloading any AI model mandatory?', zh: '必须先下载 AI 模型才能使用 Looma 吗？' },
          a: {
            en: 'No. Folder browsing, editing, RaTeX rendering, checklists, and keyword search work immediately on install. EmbeddingGemma 2 (157 MiB / 164.6 MB) and Gemma 4 are completely opt-in.',
            zh: '完全不用。安装即可浏览笔记库、编辑、渲染公式与关键词搜索。EmbeddingGemma 2（157 MiB）与 Gemma 4 均为按需下载。',
          },
        },
        {
          q: { en: 'How do Gemma 4 and EmbeddingGemma avoid OOM together?', zh: '手机同时运行向量模型与大模型会 OOM 吗？' },
          a: {
            en: 'On devices below 6 GB RAM, <code>LocalModelSession.leaseGeneration</code> pauses semantic indexing/search while Gemma 4 is answering and gracefully falls back to keyword search. Idle engines release automatically after backgrounding or <code>onTrimMemory</code>.',
            zh: '在低于 6 GB 内存的设备上，<code>LocalModelSession.leaseGeneration</code> 会在端侧大模型生成期间暂停向量推理，助手自动优雅降级为关键词检索；退后台或收到 <code>onTrimMemory</code> 时及时释放模型内存。',
          },
        },
      ],
    },
    {
      id: 'faq-sync',
      accent: '#19b94e',
      icon: 'sync',
      title: { en: 'R2/S3 Sync & Platform', zh: '双向同步与平台范围' },
      sub: { en: 'Remotely Save · Android', zh: '跨端互通 · 范围说明' },
      items: [
        {
          q: { en: 'Can Vault Sync and S3 Image Bed share one bucket?', zh: '笔记库同步与 S3 图床可以共用同一个存储桶吗？' },
          a: {
            en: 'Yes—simply set non-overlapping prefixes such as <code>vault/</code> for sync and <code>images/</code> for the image bed. Their credentials remain encrypted under separate Android Keystore AES-256-GCM keys.',
            zh: '可以，只需设置互不重叠的前缀（如同步用 <code>vault/</code>、图床用 <code>images/</code>）。两者凭据在 Android Keystore 中采用独立密钥分别加密。',
          },
        },
        {
          q: { en: 'Which devices are supported, and what about desktop?', zh: '支持哪些设备？有桌面端吗？' },
          a: {
            en: 'The signed Release APK targets <code>arm64-v8a</code> Android 9.0+ phones. For x86 emulators or 32-bit devices, build <code>devRelease</code> or <code>debug</code> from source. On desktop, pair Looma with Obsidian + Remotely Save (unencrypted mode); the experimental Windows client in this repo is currently paused.',
            zh: '正式 Release APK 面向 <code>arm64-v8a</code> Android 9.0+ 真机（x86 模拟器或 32 位请构建 <code>devRelease</code> / <code>debug</code>）。桌面端推荐搭配 Obsidian + Remotely Save（未加密模式）；仓库内的 Windows 客户端目前暂停开发。',
          },
        },
      ],
    },
  ] as FaqGroup[],
};

export const CHAPTER_RAIL_ITEMS: Array<{ id: string; label: BiText }> = [
  { id: 'top', label: { en: 'Hero', zh: '首页' } },
  { id: 'why', label: { en: 'Why', zh: '理念' } },
  { id: 'apps', label: { en: 'Index', zh: '目录' } },
  { id: 'gallery', label: { en: 'Demos', zh: '实机录屏' } },
  { id: 'craft', label: { en: 'Craft', zh: '读写流' } },
  { id: 'agent', label: { en: 'ADK Agent', zh: 'ADK 助手' } },
  { id: 'weave', label: { en: 'Sync & Weave', zh: '同步与织链' } },
  { id: 'gemma', label: { en: 'Embedding', zh: '端侧向量' } },
  { id: 'evolution', label: { en: 'Arch & QA', zh: '架构与演进' } },
  { id: 'get', label: { en: 'Build & CI', zh: '构建与 CI' } },
  { id: 'faq', label: { en: 'FAQ', zh: '答辩问答' } },
];

export const FOOTER_COPY = {
  intro: {
    en: 'Local-first Markdown notes for Android with EmbeddingGemma 2 semantic search, Google ADK 2.2.0 agent, and R2/S3 sync. GPLv3 open-source.',
    zh: '面向 Android 的本地优先 Markdown 笔记，内置端侧语义检索、Google ADK 2.2.0 助手与 R2/S3 双向同步。GPLv3 开源项目。',
  },
  colArch: { en: 'Bilingual Docs', zh: '双语文档' },
  colProject: { en: 'Open Source & Release', zh: '开源与发布' },
  linksArch: [
    { label: { en: 'Getting Started', zh: '入门教程' }, href: `${DOCS_URL}/getting-started.zh-CN.md`, external: true },
    { label: { en: 'ADK Agent Guide', zh: '助手使用指南' }, href: `${DOCS_URL}/guides/agent.zh-CN.md`, external: true },
    { label: { en: 'R2/S3 Sync Guide', zh: '同步与图床指南' }, href: `${DOCS_URL}/guides/sync.zh-CN.md`, external: true },
    { label: { en: 'Obsidian Guide', zh: 'Obsidian 互通' }, href: `${DOCS_URL}/guides/obsidian.zh-CN.md`, external: true },
    { label: { en: 'Architecture Spec', zh: '架构说明' }, href: `${DOCS_URL}/architecture.zh-CN.md`, external: true },
    { label: { en: 'Changelog', zh: '更新日志' }, href: `${GITHUB_URL}/blob/main/CHANGELOG.zh-CN.md`, external: true },
  ],
  linksProject: [
    { label: { en: 'GitHub Repository', zh: 'GitHub 开源仓库' }, href: GITHUB_URL, external: true },
    { label: { en: 'v0.5.0 Releases', zh: 'v0.5.0 下载发布' }, href: RELEASES_URL, external: true },
    { label: { en: 'Build Matrix & CI', zh: '构建规格与 CI' }, href: '#get', external: false },
  ],
  copyright: {
    en: 'Looma v0.5.0 · HUST Software Engineering Defense Showcase · GPLv3',
    zh: 'Looma v0.5.0 · 华中科技大学软件工程课程项目答辩展示 · GPLv3',
  },
  bigWord: { en: 'weave locally.', zh: 'weave locally.' },
};

export const VAULT_CONSTELLATION_NODES: Array<[string, 'md' | 'math' | 'wiki' | 'task' | 'book' | 'tag']> = [
  ['Looma 架构设计总览.md', 'md'],
  ['R2 双向同步与冲突策略.md', 'task'],
  ['安全写入与并发控制.md', 'task'],
  ['Google ADK 助手运行时设计.md', 'wiki'],
  ['端侧语义检索架构.md', 'math'],
  ['端侧向量检索评测记录.md', 'math'],
  ['端侧大模型内存与推理调优.md', 'md'],
  ['0.5.0 发版与答辩清单.md', 'task'],
  ['冷萃咖啡.md', 'book'],
  ['Zettelkasten 卡片法.md', 'wiki'],
  ['本地优先软件七大原则.md', 'book'],
  ['defense-brief/SKILL.md', 'tag'],
  ['architecture-review', 'tag'],
  ['LOOMA-DEFENSE-050', 'tag'],
  ['SHA-256 NoteRevision', 'math'],
  ['[[Backlinks]]', 'wiki'],
];
