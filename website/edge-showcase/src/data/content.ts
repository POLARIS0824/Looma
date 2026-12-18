export type Lang = 'en' | 'zh';

export interface BiText {
  en: string;
  zh: string;
}

export interface CaptionedImage {
  src: string;
  alt: BiText;
}

export interface PillarSpec {
  id: 'private' | 'offline' | 'instant' | 'obsidian';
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
  images: CaptionedImage[];
}

export interface WeaveCard {
  badge: BiText;
  title: BiText;
  body: BiText;
  bullets: BiText[];
  mbg: string;
  images: [CaptionedImage, CaptionedImage];
}

export interface SemanticProbe {
  id: string;
  query: string;
  explanation: BiText;
  keywordHits: number;
  semanticHits: Array<{
    path: string;
    score: string;
    reason: BiText;
  }>;
}

export interface MatrixRow {
  target: string;
  accent: string;
  icon: 'gallery' | 'edit' | 'cpu' | 'obsidian';
  name: BiText;
  sub: BiText;
  cells: Array<{
    label: BiText;
    kind: 'link' | 'dashed' | 'text' | 'na';
    text: BiText;
    href?: string;
  }>;
}

export interface FaqGroup {
  id: string;
  accent: string;
  icon: 'gallery' | 'cpu' | 'weave';
  title: BiText;
  sub: BiText;
  items: Array<{
    q: BiText;
    a: BiText;
  }>;
}

export const GITHUB_URL = 'https://github.com/POLARIS0824/HUST-Software-Engineering-Project';
export const RELEASES_URL = `${GITHUB_URL}/releases`;

export const PAGE_META: Record<Lang, { title: string; description: string }> = {
  en: {
    title: 'Looma v0.4.0 — Local-First Markdown Notes with On-Device Semantic Search',
    description:
      'Looma stores plain UTF-8 Markdown notes compatible with Obsidian and runs EmbeddingGemma 2 semantic search locally on Android CPU.',
  },
  zh: {
    title: 'Looma v0.4.0 — 本地纯文本 Markdown 笔记与端侧语义搜索',
    description:
      'Looma 以纯 UTF-8 Markdown 原地存储笔记并兼容 Obsidian，内置 EmbeddingGemma 2 在 Android 手机 CPU 本地离线运行语义搜索。',
  },
};

export const CHROME_COPY = {
  loaderText: { en: 'Preparing local vault experience', zh: '正在准备本地笔记体验' },
  brand: { en: 'Looma', zh: 'Looma' },
  versionTag: 'v0.4.0',
  nav: [
    { id: 'why', href: '#why', label: { en: 'Why local-first', zh: '本地理念' } },
    { id: 'gallery', href: '#gallery', label: { en: 'Gallery', zh: '核心概览' }, hasIcon: true },
    { id: 'craft', href: '#craft', label: { en: 'Markdown', zh: '写作阅读' } },
    { id: 'weave', href: '#weave', label: { en: 'Weave', zh: 'Weave 织链' } },
    { id: 'gemma', href: '#gemma', label: { en: 'Embedding', zh: '端侧模型' } },
    { id: 'faq', href: '#faq', label: { en: 'FAQ', zh: '常见问题' } },
  ],
  cta: { en: 'Get Looma', zh: '获取 Looma' },
};

export const HERO_COPY = {
  badge: { en: 'Android 9.0+ · Plain .md · v0.4.0', zh: 'Android 9.0+ · 纯文本 .md · v0.4.0' },
  lines: {
    en: ['Local-first notes,', 'searchable by meaning.'],
    zh: ['本地纯文本笔记，', '端侧语义懂你所想。'],
  },
  sub: {
    en: 'Explore Looma v0.4.0: plain UTF-8 Markdown compatible with Obsidian, paired with on-device EmbeddingGemma 2 CPU semantic search. Private by default, offline by nature.',
    zh: '探索 Looma v0.4.0：与 Obsidian 完全互通的纯文本 Markdown 笔记库，内置基于 EmbeddingGemma 2 的端侧 CPU 语义检索。默认私密、天生离线、即时响应。',
  },
  readouts: {
    aLabel: { en: 'inference', zh: '推理位置' },
    aVal: { en: 'on-device CPU', zh: '手机端侧 CPU' },
    bLabel: { en: 'cloud vault out', zh: '笔记云端上传' },
    bVal: { en: 'bytes', zh: '字节' },
    cLabel: { en: 'vector dims', zh: '向量维度' },
    dLabel: { en: 'internet', zh: '联网依赖' },
    dVal: { en: 'not needed', zh: '无需联网' },
  },
  chips: [
    { href: '#gallery', accent: '#4285f4', label: { en: 'Vault Gallery', zh: '核心功能馆' } },
    { href: '#craft', accent: '#566cde', label: { en: 'Sora + RaTeX', zh: '编辑与公式' } },
    { href: '#weave', accent: '#19b94e', label: { en: 'Weave Graph', zh: 'Weave 织链' } },
    { href: '#gemma', accent: '#fbbc04', label: { en: 'EmbeddingGemma 2', zh: '端侧向量' } },
  ],
  scroll: { en: 'Scroll', zh: '向下滚动' },
};

export const WHY_COPY = {
  kicker: { en: 'Why local-first on Android?', zh: '为什么坚持端侧与纯文件？' },
  manifesto: {
    en: {
      text: 'Your thinking deserves a home you actually own. No proprietary lock-in, no account wall, and no cloud round-trips. Write plain Markdown alongside desktop Obsidian, and search by meaning right on your phone even in airplane mode.',
      keys: ['you', 'actually', 'own.', 'right', 'on', 'your', 'phone'],
    },
    zh: {
      text: '你的长期思考应当保存在真正属于自己的目录里。没有专有数据库锁死，不设账号门槛，也不把笔记上传云端。像用桌面端 Obsidian 一样书写纯 Markdown，即便身处飞行模式，也能在手机本地凭意思找到灵感。',
      keys: ['真正属于自己', '纯 Markdown', '飞行模式', '凭意思找到灵感。'],
    },
  },
  pillars: [
    {
      id: 'private',
      num: '01',
      title: { en: 'Plain .md ownership', zh: '磁盘 .md 为唯一真源' },
      body: {
        en: 'Notes are read and written directly via java.io.File. Room and vector SQLite stay purely rebuildable derived indexes.',
        zh: '所有正文通过 java.io.File 原地读写为 UTF-8 Markdown。Room 与向量库仅作可随时重建的派生索引。',
      },
    },
    {
      id: 'offline',
      num: '02',
      title: { en: 'Offline by nature', zh: '天生离线，不靠云端' },
      body: {
        en: 'Zero account system or telemetry. Download EmbeddingGemma 2 once in Settings and search 100% locally in a subway tunnel.',
        zh: '零账号、零遥测埋点。只需在设置中下载一次 165 MB 模型，地铁与断网环境下照样精准检索。',
      },
    },
    {
      id: 'instant',
      num: '03',
      title: { en: 'Instant 768-dim recall', zh: '768 维毫秒级召回' },
      body: {
        en: 'LiteRT-LM embeds passages into unit FloatArrays on device CPU and blends semantic hits with keyword matches via RRF.',
        zh: '通过 LiteRT-LM 在手机 CPU 本地编码段落向量，并以倒数排名融合（RRF）兼顾字面与语义。',
      },
    },
    {
      id: 'obsidian',
      num: '04',
      title: { en: 'Obsidian interoperable', zh: '与 Obsidian 无缝共用' },
      body: {
        en: 'Sync one folder with Syncthing or Git. Shared YAML frontmatter, [[wiki links]], checklists, and ![[image|width]] stay intact.',
        zh: '配合 Syncthing 或 Git 同步同一个目录，YAML、[[双链]]、任务清单与宽度图片语法两边打开完全一致。',
      },
    },
  ] as PillarSpec[],
  offlineBubbleUser: { en: 'drink to make at home', zh: '想在家自己做的饮品' },
  offlineBubbleAi: { en: 'Cold brew.md · 0.84 semantic match', zh: '命中 Cold brew.md · 相似度 0.84' },
  offlineLabel: { en: 'Airplane mode', zh: '飞行模式' },
  offlineNoSig: { en: 'No signal', zh: '无网络' },
  orbitLabels: {
    en: ['Markdown', '[[Wiki]]', 'RaTeX', 'YAML', 'Git'],
    zh: ['.md 原文', '[[双链]]', 'RaTeX', 'YAML', 'Git'],
  },
};

export const INDEX_COPY = {
  title: { en: 'Start inside\nyour vault.', zh: '从同一个笔记库\n自然生长。' },
  sub: {
    en: 'One cohesive Android app built with Jetpack Compose Material 3 Expressive, uniting direct disk I/O with local semantic intelligence.',
    zh: '基于 Jetpack Compose Material 3 Expressive 构建，将磁盘直写可靠性与端侧向量智能融为一体。',
  },
  items: [
    {
      id: 'vault',
      num: '01',
      name: { en: 'Vault Gallery', zh: '笔记库与安全读写' },
      desc: { en: 'Plain .md folders, Sora source editor, RaTeX math & M3 UI', zh: '纯 .md 目录、Sora 编辑器、RaTeX 公式与 M3 界面' },
      meta: { en: 'java.io.File · SHA-256', zh: 'java.io.File · SHA-256' },
      target: '#gallery',
      image: 'assets/screenshots/home.png',
      accent: '#4285f4',
    },
    {
      id: 'craft',
      num: '02',
      name: { en: 'Edit & Read', zh: '源码与阅读双向切换' },
      desc: { en: '2s debounced autosave, reorderable toolbar, interactive tasks', zh: '2 秒防抖落盘、可排序工具栏与可点击任务清单' },
      meta: { en: 'sora-editor · core/markdown', zh: 'sora-editor · Markdown' },
      target: '#craft',
      image: 'assets/screenshots/note-read.png',
      accent: '#566cde',
    },
    {
      id: 'weave',
      num: '03',
      name: { en: 'Weave Graph', zh: 'Weave 智能织链' },
      desc: { en: 'Hybrid link suggestions, preview before insert, rename relinking', zh: '混合信号推荐双链、插入前正文预览与重命名全库重写' },
      meta: { en: 'Backlinks · VaultRelocation', zh: '反向链接 · 安全迁移' },
      target: '#weave',
      image: 'assets/screenshots/weave.png',
      accent: '#19b94e',
    },
    {
      id: 'gemma',
      num: '04',
      name: { en: 'Semantic Search', zh: 'EmbeddingGemma 2 搜索' },
      desc: { en: 'Cross-lingual 768-dim retrieval running completely on phone CPU', zh: '跨语言 768 维向量检索，全程在手机 CPU 离线计算' },
      meta: { en: 'LiteRT-LM · 165 MB', zh: 'LiteRT-LM · 165 MB' },
      target: '#gemma',
      image: 'assets/screenshots/semantic-search.png',
      accent: '#fbbc04',
    },
  ] as IndexItem[],
};

export const GALLERY_COPY = {
  tag: { en: 'Looma Gallery · v0.4.0', zh: 'Looma 核心功能馆 · v0.4.0' },
  title: {
    en: 'Discover private, local-first notes that think with you',
    zh: '真正属于你的私密、离线与有生命的笔记库',
  },
  sub: {
    en: 'Built around plain Markdown files on Android storage with zero cloud lock-in. Inspect the full Kotlin source on GitHub or try the sample vault walkthrough below.',
    zh: '一切以本地磁盘上的纯 Markdown 为根基，没有任何账号或数据库绑架。欢迎在 GitHub 检阅源码，或在下方浏览实机流程。',
  },
  ctaPrimary: { en: 'Get Android APK', zh: '获取 Android APK' },
  ctaSecondary: { en: 'View GitHub Repo', zh: '浏览 GitHub 源码' },
  ctaTertiary: { en: 'Semantic Lab', zh: '语义搜索试玩' },
  dragHint: { en: 'Drag, toss, and stack the woven tiles', zh: '拖拽、抛掷并堆叠这些编织色块' },
  videoHeading: { en: 'Real device walkthrough', zh: '真机实录全流程演示' },
  videoSub: {
    en: 'Watch Looma navigate folders, toggle Reading Mode checklists, author LaTeX formulas in sora-editor, initialize EmbeddingGemma 2 locally, and weave backlinks.',
    zh: '查看 Looma 浏览目录、直接在阅读模式勾选任务、用 sora-editor 编写 LaTeX 公式、端侧加载 EmbeddingGemma 2 并触发 Weave 双链推荐。',
  },
  chapters: [
    { time: 0, label: { en: '00:00 Vault Home', zh: '00:00 笔记库首页' } },
    { time: 42, label: { en: '00:42 Read & Tasks', zh: '00:42 阅读与任务' } },
    { time: 98, label: { en: '01:38 Sora Editor', zh: '01:38 源码编辑器' } },
    { time: 165, label: { en: '02:45 CPU Search', zh: '02:45 端侧语义搜' } },
    { time: 218, label: { en: '03:38 Weave Links', zh: '03:38 Weave 织链' } },
  ] as VideoChapter[],
  statement: {
    en: 'Looma unites plain UTF-8 Markdown files, Kotlin Markdown & RaTeX rendering, Safe Writes protection, and CPU-native semantic search into one calm Material 3 Expressive workspace.',
    zh: 'Looma 将纯文本 UTF-8 Markdown、Kotlin Markdown 与 RaTeX 渲染、安全写入事务保护与端侧 CPU 语义检索引擎，收束于一个克制而灵动的 Material 3 Expressive 空间。',
  },
  featIntroKicker: { en: 'Inside Looma Gallery', zh: '深入 Looma 核心能力' },
  featIntroBody: {
    en: 'Scroll through the three pillars that keep your vault portable on disk yet deeply searchable on your phone.',
    zh: '向下滚动，逐步拆解让笔记本既“磁盘完全开源可移植”、又“手机端智能可检索”的三重支柱。',
  },
  steps: [
    {
      step: 0,
      num: '01',
      title: { en: 'Plain-text first & Obsidian fluent', zh: '纯文本基座，天然兼容 Obsidian' },
      body: {
        en: 'Reads .md files in-place via java.io.File. Full support for YAML frontmatter, GFM tables, interactive checklists (- [ ] / - [x]), [[wiki links]], nested tags, and embedded images with custom width ![[pic.png|300]].',
        zh: '直接基于 java.io.File 读写文件夹中的 .md 文件。完整解析 YAML frontmatter、GFM 表格、交互式任务列表、[[双链]]、嵌套标签与自定义宽度图片语法 ![[pic.png|300]]。',
      },
    },
    {
      step: 1,
      num: '02',
      title: { en: 'sora-editor paired with RaTeX math & syntax highlight', zh: 'sora-editor 源码编辑 + RaTeX 公式高亮' },
      body: {
        en: 'Switch seamlessly between raw Markdown and clean Reading view. Inline $q · p$ and block equations render sharply in Light and Dark themes while currency like $5 stays plain text.',
        zh: '源码编辑与清爽阅读模式自由切换。行内 $q · p$ 与块级数学公式由 RaTeX 清晰绘制，并智能避开如 $5 这样的货币符号误触发。',
      },
    },
    {
      step: 2,
      num: '03',
      title: { en: 'Safe Writes transaction shield & optional S3 image bed', zh: 'Safe Writes 安全写入防护与可选 S3 图床' },
      body: {
        en: 'Per-vault Mutex serialization, SHA-256 NoteRevision checks against external Syncthing/Git edits, soft-delete into .looma/trash/, plus optional SigV4-signed S3 uploads with Keystore AES-256-GCM encrypted credentials.',
        zh: '按笔记库粒度互斥锁 + SHA-256 修订哈希校验，遇到外部 Syncthing/Git 冲突自动保留副本；删文移入 .looma/trash/ 可随时还原；可选 AWS SigV4 签名 S3 图床，密钥经 Keystore AES-256-GCM 加密存储。',
      },
    },
  ] as FeatureStep[],
  tileCards: [
    { small: { en: 'Direct Disk I/O', zh: '原地磁盘读写' }, title: { en: 'Obsidian Ready', zh: 'Obsidian 互通' }, desc: { en: 'Zero database lock-in', zh: '无专有数据库锁定' } },
    { small: { en: 'Pure Kotlin', zh: '纯 Kotlin 解析' }, title: { en: 'RaTeX + Code', zh: '公式与高亮' }, desc: { en: 'Inline & block math', zh: '精准公式与语法着色' } },
    { small: { en: 'Mutex + SHA-256', zh: '互斥锁与哈希' }, title: { en: 'Conflict Shield', zh: '防冲突保护' }, desc: { en: '.looma/trash/ recovery', zh: '可恢复回收站机制' } },
    { small: { en: 'Optional Cloud', zh: '按需可选上传' }, title: { en: 'SigV4 S3 Bed', zh: 'SigV4 S3 图床' }, desc: { en: 'Keystore AES-256-GCM keys', zh: '密钥经 Keystore 加密存储' } },
  ],
  marqueeTitle: { en: 'Every screen crafted\nfor real writing', zh: '每一个界面，\n都为真实写作而打磨' },
  marqueeSub: {
    en: 'Drag sideways through captured Android builds—spanning Vault Home, Sora Editor, Reading Mode, Keyword vs. Semantic Search, Weave panel, and Dark Dynamic Color.',
    zh: '可左右拖动浏览真实 Android 设备截图：覆盖笔记库首页、Sora 编辑器、阅读视图、关键词与语义检索、Weave 面板与深色动态取色。',
  },
  marqueeNote: {
    en: 'Verified on Android 9.0–16 (API 28–37) · Baseline Profiles compiled for cold-start & scroll smoothness.',
    zh: '已在 Android 9.0–16 (API 28–37) 验证 · 内置 Baseline Profile 预编译冷启动与滑动帧率优化。',
  },
  shots: [
    { src: 'assets/screenshots/home.png', caption: { en: 'Vault Home (Light)', zh: '笔记库首页（浅色）' } },
    { src: 'assets/screenshots/note-read.png', caption: { en: 'Reading View & Math', zh: '阅读视图与数学公式' } },
    { src: 'assets/screenshots/note-edit.png', caption: { en: 'Sora Source Editor', zh: 'Sora 源码编辑器' } },
    { src: 'assets/screenshots/note-tasks.png', caption: { en: 'Interactive Checklists', zh: '交互式任务列表' } },
    { src: 'assets/screenshots/semantic-search.png', caption: { en: 'EmbeddingGemma Search', zh: '端侧语义搜索结果' } },
    { src: 'assets/screenshots/weave.png', caption: { en: 'Weave Link Suggestions', zh: 'Weave 双链推荐' } },
    { src: 'assets/screenshots/dark-home.png', caption: { en: 'Vault Home (Dark)', zh: '笔记库首页（深色）' } },
    { src: 'assets/screenshots/dark-read.png', caption: { en: 'Dark Mode Backlinks', zh: '深色阅读与反向链接' } },
    { src: 'assets/screenshots/keyword-search.png', caption: { en: 'Keyword Signal', zh: '字面关键词检索' } },
    { src: 'assets/screenshots/semantic-setup.png', caption: { en: '165 MB Model Setup', zh: '165 MB 端侧模型配置' } },
    { src: 'assets/screenshots/vault-gate.png', caption: { en: 'Safe Vault Picker', zh: '安全笔记库授权入口' } },
  ] as MarqueeShot[],
};

export const CRAFT_COPY = {
  tag: { en: 'Markdown Craft & Flow', zh: '源码与阅读的双态流转' },
  line1: { en: 'Write plain text,', zh: '写下纯文本源码，' },
  line2: { en: 'read living knowledge.', zh: '阅读流动的知识网络。' },
  sub: {
    en: 'Edit cleanly in sora-editor with reorderable toolbar actions and 2-second debounced autosave, then tap straight into clean 640dp typographic reading.',
    zh: '在 sora-editor 中搭配可排序快捷工具栏与 2 秒防抖落盘顺畅书写，轻触即可切入 640dp 最佳行宽的舒适阅读视图。',
  },
  btnPrimary: { en: 'Inspect Safe Writes', zh: '查看安全写入机制' },
  btnSecondary: { en: 'Jump to Weave Graph', zh: '查看 Weave 织链' },
  morphTitle: { en: 'Watch raw Markdown\nresolve into Weave view.', zh: '点击切换：看 Markdown 源码\n如何化为可交互阅读视图。' },
  tabRaw: { en: 'Raw .md Source', zh: 'Markdown 源码' },
  tabPolished: { en: 'Reading + Weave', zh: '阅读视图 + 织链' },
  labelRaw: { en: 'Editing via sora-editor (2s autosave)', zh: '正在 sora-editor 中编辑源码（2 秒防抖）' },
  labelPolished: {
    en: 'Rendered by multiplatform-markdown-renderer + RaTeX + Weave index',
    zh: 'multiplatform-markdown-renderer + RaTeX 渲染 · 已接入 Weave 索引',
  },
  chip: { en: '100% plain .md on disk', zh: '磁盘依然保留 100% 纯 .md' },
  metaSyntax: { en: 'Markdown delimiters hidden', zh: '已渲染隐藏源码符号' },
  metaLinks: { en: 'wiki links & math highlights active', zh: '已激活双链与公式高亮' },
  metaChars: { en: 'tokens displayed', zh: '展示词元' },
  tokensEn: [
    { raw: '##', kind: 'drop' },
    { raw: 'Cold brew', kind: 'keep' },
    { raw: '- [ ]', polished: '✓', kind: 'swap' },
    { raw: 'steep', kind: 'keep' },
    { raw: '**100g**', polished: '100g', kind: 'swap' },
    { raw: 'coffee,', kind: 'keep' },
    { raw: 'compare', kind: 'keep' },
    { raw: 'w/ Mia', polished: '[[Coffee chat with Mia]]', kind: 'vocab' },
    { raw: 'for', kind: 'keep' },
    { raw: '$q·p$', polished: 'sim(q,p) 0.84', kind: 'vocab' },
    { raw: '#recipe', kind: 'drop' },
    { polished: '· Backlinks ready', kind: 'add' },
  ] as CraftToken[],
  tokensZh: [
    { raw: '##', kind: 'drop' },
    { raw: '冷萃配方', kind: 'keep' },
    { raw: '- [ ]', polished: '✓', kind: 'swap' },
    { raw: '浸泡', kind: 'keep' },
    { raw: '**100g**', polished: '100g', kind: 'swap' },
    { raw: '咖啡粉，', kind: 'keep' },
    { raw: '关联', kind: 'keep' },
    { raw: 'Mia笔记', polished: '[[Coffee chat with Mia]]', kind: 'vocab' },
    { raw: '与公式', kind: 'keep' },
    { raw: '$q·p$', polished: 'sim(q,p) 0.84', kind: 'vocab' },
    { raw: '#recipe', kind: 'drop' },
    { polished: '· 反向链接已就绪', kind: 'add' },
  ] as CraftToken[],
  horizKicker: { en: 'In your hand', zh: '实机视图巡礼' },
  horizTitle: { en: 'From source\nto clarity.', zh: '从纯文本源码，\n到清澈结构。' },
  horizBody: {
    en: 'Every edit saves atomically via VaultWriteCoordinator without locking you out of external Obsidian or Git workflows.',
    zh: '每一次修改都由 VaultWriteCoordinator 互斥协调安全落盘，决不破坏你电脑端 Obsidian 或 Git 工作流。',
  },
  panels: [
    {
      num: '01',
      title: { en: 'Reorderable toolbar & 2s autosave in sora-editor', zh: 'sora-editor 自定义工具栏与 2 秒自动落盘' },
      kind: 'phone',
      images: [
        {
          src: 'assets/screenshots/note-edit.png',
          alt: {
            en: 'sora-editor Markdown source view with reorderable formatting toolbar',
            zh: 'sora-editor Markdown 源码编辑视图与可排序工具栏',
          },
        },
      ],
    },
    {
      num: '02',
      title: { en: 'RaTeX equations, code blocks & clean reading measure', zh: 'RaTeX 数学公式、代码块与自适应行宽' },
      kind: 'phone',
      images: [
        {
          src: 'assets/screenshots/note-read.png',
          alt: {
            en: 'Reading view rendering RaTeX equations, code blocks, and 640dp line measure',
            zh: '阅读视图渲染 RaTeX 数学公式、代码块与 640dp 行宽',
          },
        },
      ],
    },
    {
      num: '03',
      title: { en: 'Light & Dark Dynamic Color with Backlinks panel', zh: '浅色/深色动态取色与底部反向链接面板' },
      statBefore: { en: '', zh: '' },
      statCount: 100,
      statAfter: { en: '% pure UTF-8 .md files shared seamlessly', zh: '% 纯 UTF-8 .md 格式保真互通' },
      kind: 'wide',
      images: [
        {
          src: 'assets/screenshots/note-tasks.png',
          alt: {
            en: 'Interactive Markdown checklists in light Dynamic Color reading view',
            zh: '浅色动态取色阅读视图下的可交互 Markdown 任务列表',
          },
        },
        {
          src: 'assets/screenshots/dark-read.png',
          alt: {
            en: 'Dark Dynamic Color reading view showing incoming Backlinks panel',
            zh: '深色动态取色阅读视图与底部反向链接面板',
          },
        },
      ],
    },
    {
      num: '04',
      title: { en: 'M3 Expressive shapes & adaptive dark cards', zh: 'Material 3 Expressive 形状与深色质感卡片' },
      kind: 'phone',
      images: [
        {
          src: 'assets/screenshots/dark-home.png',
          alt: {
            en: 'Dark theme Vault Home featuring Material 3 Expressive card shapes',
            zh: '深色主题笔记库首页展示 Material 3 Expressive 卡片造型',
          },
        },
      ],
    },
  ] as HorizontalPanel[],
};

export const WEAVE_COPY = {
  tag: { en: 'Weave & Safe Architecture', zh: 'Weave 知识织链与安全基座' },
  title: {
    en: 'Intelligent Linking Connected to Your Real Notes',
    zh: '扎根于本地笔记体系的智能织链引擎',
  },
  sub: {
    en: 'Hybrid semantic + keyword discovery · Runs offline on Android',
    zh: '混合语义与关键词召回 · 全程离线运行于 Android',
  },
  ctaPrimary: { en: 'Try Semantic Search Probe', zh: '体验语义检索对比' },
  ctaSecondary: { en: 'Build Matrix & FAQ', zh: '下载构建与常见问题' },
  statement: {
    en: 'Most Android note apps either lock you into a proprietary SQLite blob or leave plain Markdown files completely disconnected. Looma computes local similarity signals and keeps every file safe under concurrent edits.',
    zh: '多数 Android 笔记要么把你锁在专有数据库里，要么让纯文本彼此孤立。Looma 在本机计算语义相似度的同时，依然用严谨的事务防护守住磁盘上的每份 Markdown。',
  },
  cards: [
    {
      badge: { en: 'Weave discovery', zh: '混合信号推荐' },
      title: { en: 'Turn isolated drafts into an interconnected graph', zh: '让孤立草稿自己长出双向关联' },
      body: {
        en: 'Weave blends cosine vector similarity with keyword term signals to surface unlinked related notes right inside your reading flow.',
        zh: 'Weave 融合余弦向量相似度与关键词共现，无需手动翻目录即可发现尚未建立关联的相关笔记。',
      },
      bullets: [
        { en: 'Preview target passages before committing a [[wiki link]]', zh: '插入 [[双链]] 前直接预览目标笔记相关段落' },
        { en: 'Filter with "Hide linked" and remember pinned or dismissed notes in looma_search.db', zh: '支持“隐藏已链接”筛选，并在 looma_search.db 记住固定或忽略偏好' },
        { en: 'Live Backlinks strip shows incoming references without full-disk scans', zh: '阅读页底部即时显示反向链接列表，免去全盘扫目录开销' },
      ],
      mbg: '#e4e9f4',
      images: [
        {
          src: 'assets/screenshots/weave.png',
          alt: {
            en: 'Weave suggestion sheet listing related notes with passage previews',
            zh: 'Weave 智能推荐面板展示相关笔记与段落预览',
          },
        },
        {
          src: 'assets/screenshots/note-read.png',
          alt: {
            en: 'Reading view showing inserted wiki links and live backlinks',
            zh: '阅读视图展示已插入的双链与实时反向链接',
          },
        },
      ],
    },
    {
      badge: { en: 'Safe Writes', zh: '安全写入防护' },
      title: { en: 'Atomic protection against external edits & stale renames', zh: '面对 Syncthing / Git 并发修改依然稳如磐石' },
      body: {
        en: 'Serialized through VaultWriteCoordinator with a per-vault Mutex lock so concurrent file writes and relocations never race.',
        zh: '所有目录与正文写入统一收口至 VaultWriteCoordinator 的笔记库互斥锁，防止并发写入与目录迁移冲突。',
      },
      bullets: [
        { en: 'SHA-256 NoteRevision verification creates safe conflict copies when disk changed', zh: '写入前比对 SHA-256 修订哈希，发现外部变更时自动保留冲突副本' },
        { en: 'VaultRelocation crash-safe journal rewrites incoming [[links]] on note rename', zh: '笔记重命名或移动目录时，通过可恢复日志原子更新全库引用链接' },
        { en: 'Soft deletion sends removed files to .looma/trash/ inside your vault', zh: '删除的笔记进入 .looma/trash/，不破坏磁盘目录秩序且随时可找回' },
      ],
      mbg: '#e9eef6',
      images: [
        {
          src: 'assets/screenshots/home.png',
          alt: {
            en: 'Vault Home browsing local Markdown folders backed by Safe Writes',
            zh: '笔记库首页浏览受 Safe Writes 保护的本地 Markdown 目录',
          },
        },
        {
          src: 'assets/screenshots/vault-gate.png',
          alt: {
            en: 'Safe Vault Picker granting direct folder access on Android storage',
            zh: '安全笔记库授权入口授予 Android 本地目录直接读写权限',
          },
        },
      ],
    },
    {
      badge: { en: 'Clean boundaries', zh: '分层模块架构' },
      title: { en: 'Separation enforced across navigation, feature & core', zh: '严格隔离的 Android 分层架构与零泄漏设计' },
      body: {
        en: 'Features never import each other directly; database schemas keep rebuildable Room metadata isolated from heavy vector stores.',
        zh: '各 feature 模块严禁横向互相依赖，由 Gradle 规则自动守护边界；轻量索引数据库与向量库物理隔离，模型升级互不污染。',
      },
      bullets: [
        { en: 'navigation/ -> feature/* -> core/* -> plain storage & SQLite stores', zh: '严格单向依赖流：navigation/ -> feature/* -> core/* -> 磁盘与索引' },
        { en: 'Pure-Kotlin core/markdown runs sub-second JVM tests with zero Android deps', zh: 'core/markdown 为纯 Kotlin 实现，不依赖 Android Framework' },
        { en: 'WorkManager background indexing & onTrimMemory automatic model release', zh: 'WorkManager 后台增量建库，内存紧张时由 LocalModelSession 自动释放模型' },
      ],
      mbg: '#e4e9f4',
      images: [
        {
          src: 'assets/screenshots/semantic-setup.png',
          alt: {
            en: 'EmbeddingGemma 2 settings screen showing 165 MB CPU model download and index status',
            zh: 'EmbeddingGemma 2 设置界面展示 165 MB 模型下载与索引状态',
          },
        },
        {
          src: 'assets/screenshots/dark-home.png',
          alt: {
            en: 'Dark theme Vault Home demonstrating Material 3 Expressive surface hierarchy',
            zh: '深色主题笔记库首页展示 Material 3 Expressive 层级结构',
          },
        },
      ],
    },
  ] as WeaveCard[],
};

export const GEMMA_COPY = {
  badge: { en: 'LiteRT-LM · EmbeddingGemma 2 (270M)', zh: 'LiteRT-LM · EmbeddingGemma 2 (270M)' },
  titleA: { en: 'Keyword search hits zero.', zh: '字面关键词搜不到时，' },
  titleB: { en: 'Meaning connects everything.', zh: '语义向量依然直达答案。' },
  desc: {
    en: '<strong>EmbeddingGemma 2</strong> embeds passages into 768-dimensional FloatArrays directly on your phone CPU. Query conceptually across English Markdown, 中文读书笔记, [[wiki links]], and formulas with zero cloud servers.',
    zh: '<strong>EmbeddingGemma 2</strong> 直接在手机 CPU 上将笔记段落编码为 768 维单位向量。无论是英文笔记、中文《读书笔记》、[[双链]]还是公式研究，都能跨语言按含义召回，不走任何云端服务器。',
  },
  legend: [
    { cls: 'lg--en', label: { en: 'English .md', zh: '英文笔记' } },
    { cls: 'lg--zh', label: { en: '中文笔记', zh: '中文笔记' } },
    { cls: 'lg--code', label: { en: 'Math & Code', zh: '公式与代码' } },
    { cls: 'lg--links', label: { en: '[[Wiki Links]]', zh: '[[双向链接]]' } },
  ],
  note: {
    en: 'Conceptual 3D visualization reflecting cosine clustering in PassageVectorStore (768 dims).',
    zh: '示意图：展示 PassageVectorStore 中 768 维向量按语义主题聚拢的检索原理。',
  },
  probeTitle: { en: 'Compare Keyword vs. On-Device Semantic Search', zh: '实地对比：关键词搜索 vs 端侧 EmbeddingGemma 2' },
  keywordCol: { en: 'Keyword Match Only', zh: '传统关键词匹配' },
  semanticCol: { en: 'EmbeddingGemma 2 + RRF', zh: 'EmbeddingGemma 2 端侧语义' },
  emptyKeyword: {
    en: '0 exact keyword hits — your query words never appear verbatim in the note.',
    zh: '返回 0 条结果——笔记原文字面上没有出现你输入的关键字。',
  },
  probes: [
    {
      id: 'drink',
      query: 'drink to make at home',
      keywordHits: 0,
      explanation: {
        en: '"Cold brew.md" only mentions coffee powder, cold water, and milk—zero literal words match "drink" or "home", yet semantic search places it #1.',
        zh: '“Cold brew.md” 全文只有咖啡粉、冷水和牛奶，没有任何字面匹配；但 EmbeddingGemma 2 理解了“自制饮品”的含义并排在第一。',
      },
      semanticHits: [
        { path: 'Cold brew.md', score: '0.84', reason: { en: '100 g coarse ground coffee · 1 L cold water · 14 hours in fridge', zh: '冷萃咖啡自制配方与牛奶 1:1 饮用说明' } },
        { path: 'Journal/Coffee chat with Mia.md', score: '0.61', reason: { en: 'Coffee workflow context', zh: '包含咖啡探讨语境' } },
      ],
    },
    {
      id: 'subway',
      query: 'offline git workflow across devices',
      keywordHits: 1,
      explanation: {
        en: 'Highlights both explicit Git context in Mia’s journal and Obsidian folder compatibility in Welcome to Looma.',
        zh: '不仅匹配到 Mia 的三端 Git 同步记录，也把 Obsidian 共用文件夹说明一同拉到前列。',
      },
      semanticHits: [
        { path: 'Journal/Coffee chat with Mia.md', score: '0.87', reason: { en: 'Git repo across 3 devices + offline subway editing', zh: '三端 Git 仓库与地铁离线编辑需求' } },
        { path: 'Welcome to Looma.md', score: '0.69', reason: { en: 'Same plain .md folder opened in desktop Obsidian', zh: '与桌面 Obsidian 打开同一纯文本目录' } },
      ],
    },
    {
      id: 'cards-zh',
      query: '如何用卡片做阅读思考',
      keywordHits: 1,
      explanation: {
        en: 'Cross-lingual embeddings bridge Chinese “读书笔记.md” directly with English “Zettelkasten method.md”!',
        zh: '跨语言向量检索同时命中中文《读书笔记.md》与英文《Zettelkasten method.md》！',
      },
      semanticHits: [
        { path: 'Reading/读书笔记.md', score: '0.89', reason: { en: '将每天读到的东西写成卡片 · 写作就是思考本身', zh: '卡片摘录与思考方法直接契合' } },
        { path: 'Reading/Zettelkasten method.md', score: '0.82', reason: { en: 'One idea per card + growing link structure', zh: '跨语言匹配 Zettelkasten 卡片笔记写作法' } },
      ],
    },
  ] as SemanticProbe[],
  cards: [
    {
      kicker: { en: 'Runtime · LiteRT-LM CPU', zh: '推理引擎 · LiteRT-LM CPU' },
      title: { en: 'Zero GPU lock-in, smart memory lifecycle', zh: '不挑 GPU 芯片，主动释放内存压力' },
      body: {
        en: 'Runs quantized EmbeddingGemma 2 purely on ARM64 CPU threads via litertlm-android. LocalModelSession automatically unloads weights when the OS signals onTrimMemory.',
        zh: '通过 litertlm-android 在 ARM64 CPU 上稳定推理，无需特定 NPU 即可跨机型运行；收到系统 onTrimMemory 信号时自动释放模型内存。',
      },
      linkLabel: { en: 'See Search Screenshots', zh: '查看搜索实机截图' },
      linkHref: '#gallery',
    },
    {
      kicker: { en: 'Storage · PassageVectorStore', zh: '隔离存储 · PassageVectorStore' },
      title: { en: 'Incremental WorkManager indexing', zh: 'WorkManager 增量构建段落向量索引' },
      body: {
        en: 'Changed notes trigger background passage re-embedding cleanly without re-indexing your entire vault. PassageVectorStore uses its own SQLite database separate from the Room databases (looma_index.db & looma_search.db), simplifying model upgrades.',
        zh: '仅对变更段落由 WorkManager 后台增量重建向量；PassageVectorStore 使用独立 SQLite 数据库，与 Room 数据库（looma_index.db 与 looma_search.db）物理隔离，日后升级嵌入模型也能轻松重建。',
      },
      linkLabel: { en: 'Review Matrix & Build', zh: '查看构建与环境规格' },
      linkHref: '#get',
    },
  ],
};

export const GET_COPY = {
  title: { en: 'Get Looma\n& Build Specs', zh: '获取与\n环境规格' },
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
      sub: { en: 'Release v0.4.0 · arm64-v8a', zh: 'v0.4.0 正式版 · arm64-v8a' },
      cells: [
        { label: { en: 'Format', zh: '形态' }, kind: 'text', text: { en: 'Signed Release APK', zh: '签名 Release APK' } },
        { label: { en: 'Requirement', zh: '条件' }, kind: 'text', text: { en: 'Android 9.0+ (API 28–37)', zh: 'Android 9.0+ (API 28–37)' } },
        { label: { en: 'Privacy', zh: '机制' }, kind: 'text', text: { en: 'Zero account · Offline first', zh: '无账号 · 完全本地存储' } },
        { label: { en: 'Access', zh: '入口' }, kind: 'link', text: { en: 'GitHub Releases', zh: 'GitHub Releases' }, href: RELEASES_URL },
      ],
    },
    {
      target: '#weave',
      accent: '#19b94e',
      icon: 'edit',
      name: { en: 'Build from Source', zh: '从源码编译调试' },
      sub: { en: 'Kotlin 2.4 · M3 1.5', zh: 'Kotlin 2.4 · M3 1.5' },
      cells: [
        { label: { en: 'Format', zh: '形态' }, kind: 'text', text: { en: '2 Gradle modules (:app & :baselineprofile)', zh: '双 Gradle 模块（:app 与 :baselineprofile）' } },
        { label: { en: 'Requirement', zh: '条件' }, kind: 'text', text: { en: 'JDK 25 · Android SDK 37', zh: 'JDK 25 · Android SDK 37' } },
        { label: { en: 'Quality', zh: '规范' }, kind: 'text', text: { en: 'verifyTypography & Boundaries', zh: '字体规范与模块边界检查' } },
        { label: { en: 'Source', zh: '源码' }, kind: 'dashed', text: { en: 'Inspect Source', zh: '访问仓库源码' }, href: GITHUB_URL },
      ],
    },
    {
      target: '#gemma',
      accent: '#fbbc04',
      icon: 'cpu',
      name: { en: 'EmbeddingGemma 2', zh: 'EmbeddingGemma 2 模型' },
      sub: { en: 'Optional on-device search', zh: '按需下载端侧语义搜索模型' },
      cells: [
        { label: { en: 'Size', zh: '体积' }, kind: 'text', text: { en: '165 MB quantized weights', zh: '165 MB 量化权重文件' } },
        { label: { en: 'Inference', zh: '推理' }, kind: 'text', text: { en: 'On-device CPU · 768 dims', zh: '纯端侧 CPU · 768 维向量' } },
        { label: { en: 'Integrity', zh: '校验' }, kind: 'text', text: { en: 'Verified by SHA-256 on device', zh: '端侧校验 SHA-256 哈希' } },
        { label: { en: 'Setup', zh: '配置' }, kind: 'link', text: { en: 'In-app Settings', zh: '应用设置内下载' }, href: '#gemma' },
      ],
    },
    {
      target: '#craft',
      accent: '#a78bfa',
      icon: 'obsidian',
      name: { en: 'Obsidian & S3', zh: 'Obsidian 互通与图床' },
      sub: { en: 'Desktop companion workflows', zh: '桌面协同与可选图片托管' },
      cells: [
        { label: { en: 'Storage', zh: '存储' }, kind: 'text', text: { en: 'Plain UTF-8 .md + attachments', zh: '纯 UTF-8 .md 与本地附件' } },
        { label: { en: 'Sync', zh: '同步' }, kind: 'text', text: { en: 'Bring your Syncthing or Git', zh: '配合 Syncthing 或 Git 同步' } },
        { label: { en: 'Credentials', zh: '密钥' }, kind: 'text', text: { en: 'Optional S3 Keystore AES-256-GCM', zh: '可选 S3 密钥硬件加密保护' } },
        { label: { en: 'Guide', zh: '说明' }, kind: 'dashed', text: { en: 'Syntax FAQ', zh: '查看兼容说明' }, href: '#faq' },
      ],
    },
  ] as MatrixRow[],
  buildCommand: 'cd android && ./gradlew assembleDebug && ./gradlew check',
  copyLabel: { en: 'Copy Gradle command', zh: '复制编译检查命令' },
  copiedLabel: { en: 'Copied!', zh: '已复制' },
};

export const FAQ_COPY = {
  title: { en: 'Got\nquestions?', zh: '常见\n问题。' },
  sub: {
    en: 'Verified details for Looma v0.4.0. Want deeper architectural specs or changelog history?',
    zh: '以下说明均严格对齐 Looma v0.4.0 实装特性。如需检阅历史版本或模块细则，请访问 GitHub 仓库。',
  },
  subLink: { en: 'View source on GitHub', zh: '前往 GitHub 仓库' },
  groups: [
    {
      id: 'faq-vault',
      accent: '#4285f4',
      icon: 'gallery',
      title: { en: 'Vault & Obsidian', zh: '笔记库与 Obsidian 互通' },
      sub: { en: 'Storage · Plain .md', zh: '本地存储 · 纯文本' },
      items: [
        {
          q: { en: 'Will Looma alter my existing Obsidian vault structure?', zh: 'Looma 会破坏我现有的 Obsidian 仓库结构吗？' },
          a: {
            en: 'No. Your <code>.md</code> files on shared storage are the single source of truth. Looma supports nested folders, YAML frontmatter, GFM checklists, <code>[[wiki links]]</code>, nested tags like <code>#project/android</code>, and <code>![[image.png|300]]</code> width embeds. Derived indexes stay inside app-private Room databases and trash moves into <code>.looma/trash/</code>.',
            zh: '不会。磁盘上的 <code>.md</code> 文件始终是唯一真源。Looma 原样兼容多级子目录、YAML 属性、复选框、<code>[[双链]]</code>、嵌套标签以及 <code>![[图片.png|300]]</code> 语法；派生索引存在应用私有数据库，软删除则放入笔记库内的 <code>.looma/trash/</code>。',
          },
        },
        {
          q: { en: 'How does Looma prevent losing edits when I sync with Syncthing or Git?', zh: '搭配 Syncthing 或 Git 多端同步时如何防止写覆盖？' },
          a: {
            en: 'Before writing back to disk, Looma verifies the note’s <code>SHA-256 NoteRevision</code>. If the file on disk was modified externally while you were editing, Looma preserves a conflict copy instead of silently overwriting your synced changes.',
            zh: '每次落盘前都会校验文件当前的 <code>SHA-256 NoteRevision</code> 哈希。若检测到外部同步修改了磁盘文件，会保留冲突副本而不是静默覆盖你的最新内容。',
          },
        },
        {
          q: { en: 'Where do pasted or picked images live?', zh: '笔记里插入的图片默认存放在哪里？' },
          a: {
            en: 'By default, images save directly beside your Markdown files inside the vault so everything stays offline. If you prefer cloud image URLs, v0.4.0 includes an optional S3-compatible image bed signed with AWS SigV4 (Ktor) and keys encrypted via Android Keystore <code>AES-256-GCM</code>.',
            zh: '默认直接保存在本地笔记目录旁，完全离线。如果你希望生成图床外链，可以在设置中可选配置任意 S3 兼容图床，请求通过 AWS SigV4 签名上传，密钥经 Android Keystore <code>AES-256-GCM</code> 加密保存，不启用则不触发图片上传。',
          },
        },
      ],
    },
    {
      id: 'faq-ai',
      accent: '#fbbc04',
      icon: 'cpu',
      title: { en: 'On-Device AI', zh: '端侧语义与模型下载' },
      sub: { en: 'EmbeddingGemma 2 · CPU', zh: 'EmbeddingGemma 2 · CPU' },
      items: [
        {
          q: { en: 'Does Looma require downloading an AI model to take notes?', zh: '必须先下载 AI 模型才能记笔记吗？' },
          a: {
            en: 'Not at all. Folder browsing, <code>sora-editor</code>, RaTeX math rendering, interactive checklists, and fast keyword + tag search work immediately on install without downloading any model. Semantic search is an opt-in 165 MB download from Hugging Face verified with SHA-256.',
            zh: '完全不用。安装后无需任何模型即可立刻浏览目录、用 <code>sora-editor</code> 编辑、渲染 RaTeX 公式以及做关键词检索。端侧语义搜索在设置中按需下载一次性 165 MB 模型权重即可解锁。',
          },
        },
        {
          q: { en: 'Does semantic search send my notes or queries anywhere?', zh: '语义搜索会把笔记或搜索词发给任何服务器吗？' },
          a: {
            en: 'Never. Once EmbeddingGemma 2 finishes downloading, inference runs 100% on your phone CPU using <code>litertlm-android</code> and 768-dimensional vectors stay inside your private SQLite <code>PassageVectorStore</code>. You can run Looma permanently in airplane mode.',
            zh: '绝不会。模型权重下载校验完成后，所有向量推理均通过 <code>litertlm-android</code> 在手机 CPU 上运行，768 维向量全部存入私有 SQLite <code>PassageVectorStore</code>，开启飞行模式也能完整使用。',
          },
        },
      ],
    },
    {
      id: 'faq-weave',
      accent: '#19b94e',
      icon: 'weave',
      title: { en: 'Weave & Scope', zh: 'Weave 与 v0.4.0 定位' },
      sub: { en: 'v0.4.0 Focus', zh: 'v0.4.0 当前聚焦' },
      items: [
        {
          q: { en: 'What makes Weave different from manual [[wiki links]]?', zh: 'Weave 与手动输入 [[双链]] 有什么区别？' },
          a: {
            en: 'Manual linking works best when you already remember a note’s title. Weave combines semantic passage embeddings with keyword overlap to proactively suggest connections you hadn’t noticed, lets you preview context before inserting <code>[[Note]]</code>, and uses <code>VaultRelocation</code> journals to update incoming links automatically on rename.',
            zh: '手动打链需要你还记得目标标题。Weave 会结合段落向量与关键词为你发现隐含关联，支持插入前预览正文，并在你重命名笔记时由 <code>VaultRelocation</code> 日志安全重写全库双向引用。',
          },
        },
        {
          q: { en: 'What about desktop versions or built-in S3 vault sync?', zh: '桌面端或内置双端云盘笔记库同步现状如何？' },
          a: {
            en: 'In <code>v0.4.0</code>, Looma stays sharply focused on Android local-first notes, Weave, and on-device semantic search—removing the legacy experimental Ask agent and built-in two-way R2/S3 vault sync from the active Android app in favor of external tools like Syncthing, Git, and desktop Obsidian.',
            zh: '在当前 <code>v0.4.0</code> 中，Looma 专注打磨 Android 本地优先 Markdown 写作、Weave 织链与端侧语义检索；此前试验性的 Ask 对话与内置双向 S3/R2 Vault 同步已从主版本裁剪，多端同步推荐使用 Syncthing、Git 或 Obsidian 共用同一文件夹。',
          },
        },
      ],
    },
  ] as FaqGroup[],
};

export const FOOTER_COPY = {
  intro: {
    en: 'Local-first Markdown notes for Android with on-device EmbeddingGemma 2 semantic search. Plain files on disk, never locked away.',
    zh: '面向 Android 的本地优先 Markdown 笔记，搭载端侧 EmbeddingGemma 2 语义搜索。纯文件永留你手。',
  },
  colArch: { en: 'Architecture & Docs', zh: '架构与文档' },
  colProject: { en: 'Open Source', zh: '开源项目' },
  linksArch: [
    { label: { en: 'Why Local-First', zh: '本地理念' }, href: '#why' },
    { label: { en: 'Core Gallery', zh: '核心功能馆' }, href: '#gallery' },
    { label: { en: 'Sora + RaTeX Craft', zh: '源码与公式' }, href: '#craft' },
    { label: { en: 'Weave & Safe Writes', zh: 'Weave 与安全写' }, href: '#weave' },
    { label: { en: 'EmbeddingGemma 2', zh: 'EmbeddingGemma 2' }, href: '#gemma' },
  ],
  linksProject: [
    { label: { en: 'GitHub Repository', zh: 'GitHub 开源仓库' }, href: GITHUB_URL, external: true },
    { label: { en: 'v0.4.0 Releases', zh: 'v0.4.0 下载发布' }, href: RELEASES_URL, external: true },
    { label: { en: 'Build Matrix & FAQ', zh: '构建规格与问答' }, href: '#get', external: false },
  ],
  copyright: {
    en: 'Looma · Open-source Android Project (v0.4.0)',
    zh: 'Looma · 开源 Android 项目 (v0.4.0)',
  },
  bigWord: { en: 'weave locally.', zh: 'weave locally.' },
};

export const VAULT_CONSTELLATION_NODES: Array<[string, 'md' | 'math' | 'wiki' | 'task' | 'book' | 'tag']> = [
  ['Cold brew.md', 'md'],
  ['Embedding notes.md', 'math'],
  ['Zettelkasten method.md', 'wiki'],
  ['Weekly review.md', 'task'],
  ['Coffee chat with Mia.md', 'md'],
  ['读书笔记.md', 'book'],
  ['Welcome to Looma.md', 'wiki'],
  ['Looma roadmap.md', 'task'],
  ['Reading list.md', 'book'],
  ['sim(q, p) = q·p', 'math'],
  ['#recipe', 'tag'],
  ['[[Backlinks]]', 'wiki'],
  ['NoteRevision SHA-256', 'task'],
  ['sora-editor', 'md'],
  ['RaTeX math', 'math'],
  ['768-dim CPU', 'tag'],
];
