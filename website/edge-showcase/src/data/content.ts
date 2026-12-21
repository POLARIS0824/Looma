export type Lang = 'en' | 'zh';

export interface BiText {
  en: string;
  zh: string;
}

export interface HeroSlide {
  prefix: BiText;
  highlight: BiText;
  sub: BiText;
  accent: string;
}

export interface FlowSource {
  id: string;
  icon: string;
  label: BiText;
  color: string;
  tag: BiText;
}

export interface ShowcaseSlide {
  id: string;
  kind: 'morph' | 'video' | 'shots';
  title: BiText;
  desc: BiText;
  shots?: Array<{ src: string; alt: BiText; label: BiText }>;
}

export interface CraftToken {
  raw?: string;
  polished?: string;
  kind: 'keep' | 'drop' | 'swap' | 'vocab' | 'add';
}

export interface VideoChapter {
  time: number;
  label: BiText;
}

export interface ExploreCard {
  id: string;
  icon: string;
  title: BiText;
  meta: BiText;
  desc: BiText;
  href: string;
  accent: string;
  glow: string;
  slideIndex?: number;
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

export interface FaqItem {
  q: BiText;
  a: BiText;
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
  loaderText: { en: 'Opening local vault', zh: '正在准备本地笔记库' },
  brand: { en: 'Looma', zh: 'Looma' },
  versionTag: 'v0.4.0',
  nav: [
    { id: 'how', href: '#how', label: { en: 'How it works', zh: '工作原理' } },
    { id: 'showcase', href: '#showcase', label: { en: 'Showcase', zh: '功能演示' } },
    { id: 'gemma', href: '#gemma', label: { en: 'Embedding', zh: '端侧语义' } },
    { id: 'faq', href: '#faq', label: { en: 'FAQ', zh: '常见问题' } },
  ],
  cta: { en: 'Get the App', zh: '获取 APK' },
};

export const HERO_COPY = {
  cta: { en: 'Get Looma v0.4.0', zh: '获取 Looma v0.4.0' },
  secondaryNote: { en: 'Android 9.0+ · Plain .md · Offline CPU', zh: 'Android 9.0+ · 纯文本 .md · 离线 CPU' },
  slides: [
    {
      prefix: { en: 'Write plain notes,', zh: '写纯文本笔记，' },
      highlight: { en: 'search by meaning', zh: '按意思秒级找到' },
      sub: {
        en: 'Plain UTF-8 Markdown compatible with Obsidian, paired with on-device EmbeddingGemma 2 semantic search running locally on Android CPU.',
        zh: '与 Obsidian 无缝互通的纯 UTF-8 Markdown 笔记库，内置端侧 EmbeddingGemma 2 语义检索，完全离线运行于手机 CPU。',
      },
      accent: '#258bfd',
    },
    {
      prefix: { en: 'Turn your vault into', zh: '把零散草稿织成' },
      highlight: { en: 'living knowledge', zh: '流动的知识网络' },
      sub: {
        en: 'Weave blends semantic similarity with keyword overlap to surface unlinked [[wiki links]], preview passages, and keep every rename crash-safe.',
        zh: 'Weave 融合语义相似度与关键词信号，主动推荐未建立关联的 [[双链]]，插入前预览正文并在重命名时原子更新全库引用。',
      },
      accent: '#19b94e',
    },
    {
      prefix: { en: 'Find any idea,', zh: '即便没有网络，' },
      highlight: { en: 'even offline', zh: '灵感依然随叫随到' },
      sub: {
        en: 'Zero accounts, zero telemetry, zero cloud round-trips. Download the 165 MB model once in Settings and search inside a subway tunnel.',
        zh: '零账号、零遥测、零云端上传。只需在设置中下载一次 165 MB 量化模型，飞行模式和地铁里照样精准召回。',
      },
      accent: '#fa4438',
    },
  ] as HeroSlide[],
  cards: [
    { src: 'assets/screenshots/home.png', alt: { en: 'Looma Vault Home', zh: 'Looma 笔记库首页' } },
    { src: 'assets/screenshots/note-read.png', alt: { en: 'Reading View with RaTeX math', zh: '含 RaTeX 公式的阅读视图' } },
    { src: 'assets/screenshots/weave.png', alt: { en: 'Weave link suggestions', zh: 'Weave 双链推荐面板' } },
    { src: 'assets/screenshots/semantic-search.png', alt: { en: 'On-device semantic search', zh: '端侧语义搜索结果' } },
  ],
};

export const HOW_COPY = {
  kicker: { en: 'How it works', zh: '工作原理' },
  title: { en: 'Plain files in.\nMeaning out.', zh: '磁盘纯文件为根，\n端侧向量为桥。' },
  body: {
    en: 'Looma reads and writes your folder directly via java.io.File. Room metadata and the 768-dim SQLite vector store stay purely rebuildable derived indexes—never locking in your notes.',
    zh: 'Looma 通过 java.io.File 原地读写你的 Markdown 目录。Room 元数据与 768 维向量 SQLite 库仅作可随时重建的派生索引，笔记永远属于你自己。',
  },
  sources: [
    { id: 'md', icon: 'i-file', label: { en: 'Markdown .md', zh: '纯文本 .md' }, color: '#258bfd', tag: { en: 'UTF-8', zh: 'UTF-8' } },
    { id: 'wiki', icon: 'i-link', label: { en: '[[Wiki Links]]', zh: '[[双向链接]]' }, color: '#19b94e', tag: { en: 'Graph', zh: '双链' } },
    { id: 'math', icon: 'i-sigma', label: { en: 'RaTeX Math', zh: 'RaTeX 公式' }, color: '#fec911', tag: { en: 'LaTeX', zh: '公式' } },
    { id: 'task', icon: 'i-check', label: { en: 'Checklists', zh: '任务清单' }, color: '#fa4438', tag: { en: '- [ ]', zh: '- [x]' } },
    { id: 'yaml', icon: 'i-shield', label: { en: 'YAML & SHA-256', zh: 'YAML 与校验' }, color: '#258bfd', tag: { en: 'Safe', zh: '防冲突' } },
  ] as FlowSource[],
  hubTitle: { en: 'Looma Engine', zh: 'Looma 本地引擎' },
  hubSub: { en: 'On-device CPU · 768-dim', zh: '端侧 CPU · 768 维' },
  outputs: [
    { en: 'Obsidian Ready', zh: 'Obsidian 互通' },
    { en: 'Weave Backlinks', zh: 'Weave 反向链接' },
    { en: 'Offline Search', zh: '离线语义搜索' },
  ],
};

export const CRAFT_COPY = {
  tabRaw: { en: 'Raw .md Source', zh: 'Markdown 源码' },
  tabPolished: { en: 'Reading + Weave', zh: '阅读视图 + 织链' },
  labelRaw: { en: 'Editing in sora-editor · 2s debounced autosave', zh: 'sora-editor 源码编辑 · 2 秒防抖落盘' },
  labelPolished: {
    en: 'Rendered with multiplatform-markdown-renderer + RaTeX + Weave',
    zh: 'multiplatform-markdown-renderer + RaTeX 渲染 · 已接入 Weave',
  },
  chip: { en: '100% plain .md on disk', zh: '磁盘保留 100% 纯 .md' },
  metaSyntax: { en: 'delimiters hidden', zh: '已隐藏源码符号' },
  metaLinks: { en: 'links & tags active', zh: '已激活双链与标签' },
  metaChars: { en: 'tokens displayed', zh: '展示词元' },
  tokensEn: [
    { raw: '##', kind: 'drop' },
    { raw: 'Cold brew', kind: 'keep' },
    { raw: '- [ ]', polished: '✓', kind: 'swap' },
    { raw: '100 g', kind: 'keep' },
    { raw: '**coarse coffee**,', polished: 'coarse coffee,', kind: 'swap' },
    { raw: '1 L cold water,', kind: 'keep' },
    { raw: '14 h in fridge', kind: 'keep' },
    { raw: '-> notes', polished: '[[Coffee chat with Mia]]', kind: 'vocab' },
    { raw: '#recipe', kind: 'drop' },
    { polished: '· 1 Backlink ready', kind: 'add' },
  ] as CraftToken[],
  tokensZh: [
    { raw: '##', kind: 'drop' },
    { raw: '冷萃咖啡', kind: 'keep' },
    { raw: '- [ ]', polished: '✓', kind: 'swap' },
    { raw: '100 g', kind: 'keep' },
    { raw: '**粗磨咖啡粉**、', polished: '粗磨咖啡粉、', kind: 'swap' },
    { raw: '1 L 冷水，', kind: 'keep' },
    { raw: '冷藏萃取 14 小时', kind: 'keep' },
    { raw: '-> 关联笔记', polished: '[[Coffee chat with Mia]]', kind: 'vocab' },
    { raw: '#recipe', kind: 'drop' },
    { polished: '· 反向链接已就绪', kind: 'add' },
  ] as CraftToken[],
};

export const GALLERY_COPY = {
  chapters: [
    { time: 0, label: { en: '00:00 Vault Home', zh: '00:00 笔记库首页' } },
    { time: 42, label: { en: '00:42 Read & Tasks', zh: '00:42 阅读与任务' } },
    { time: 98, label: { en: '01:38 Sora Editor', zh: '01:38 源码编辑器' } },
    { time: 165, label: { en: '02:45 CPU Search', zh: '02:45 端侧语义搜' } },
    { time: 218, label: { en: '03:38 Weave Links', zh: '03:38 Weave 织链' } },
  ] as VideoChapter[],
};

export const SHOWCASE_COPY = {
  note: {
    en: 'Verified on Android 9.0–16 (API 28–36) · Baseline Profiles compiled for cold-start and scroll smoothness.',
    zh: '已在 Android 9.0–16 (API 28–36) 验证 · 内置 Baseline Profile 预编译优化冷启动与滑动流畅度。',
  },
  slides: [
    {
      id: 'morph',
      kind: 'morph',
      title: { en: 'Source ↔ Reading Mode', zh: '源码与阅读双向流转' },
      desc: {
        en: 'Edit plain Markdown in sora-editor, then switch straight into clean reading view with RaTeX fractions and live backlinks.',
        zh: '在 sora-editor 书写纯文本源码，轻触即切入清爽阅读视图，支持分式 RaTeX 公式渲染与实时反向链接。',
      },
    },
    {
      id: 'video',
      kind: 'video',
      title: { en: 'Real Device Walkthrough', zh: 'Android 真机实录演示' },
      desc: {
        en: 'Jump across folders, interactive checklists, LaTeX editing, on-device model initialization, and Weave suggestions.',
        zh: '一键跳转查看目录浏览、任务勾选、公式编辑、端侧模型初始化与 Weave 双链推荐的实机录屏。',
      },
    },
    {
      id: 'vault',
      kind: 'shots',
      title: { en: 'Vault Home & Dynamic Color', zh: '笔记库首页与动态取色' },
      desc: {
        en: 'Material 3 Expressive cards adapt smoothly across Light, Dark, and wallpaper Dynamic Color themes.',
        zh: 'Material 3 Expressive 卡片在浅色、深色与壁纸动态取色主题之间自然过渡。',
      },
      shots: [
        { src: 'assets/screenshots/vault-gate.png', alt: { en: 'Safe Vault Picker', zh: '安全目录授权入口' }, label: { en: 'Safe Vault Picker', zh: '安全目录授权' } },
        { src: 'assets/screenshots/home.png', alt: { en: 'Vault Home in Light mode', zh: '浅色笔记库首页' }, label: { en: 'Home · Light', zh: '首页 · 浅色' } },
        { src: 'assets/screenshots/dark-home.png', alt: { en: 'Vault Home in Dark mode', zh: '深色笔记库首页' }, label: { en: 'Home · Dark', zh: '首页 · 深色' } },
      ],
    },
    {
      id: 'editor',
      kind: 'shots',
      title: { en: 'Sora Editor & RaTeX Math', zh: 'Sora 编辑器与公式渲染' },
      desc: {
        en: 'Reorderable toolbar actions, 2-second debounced autosave, stacked equations, and interactive task checkboxes.',
        zh: '可排序工具栏、2 秒防抖自动保存、标准分式公式排版与阅读态直接勾选任务。',
      },
      shots: [
        { src: 'assets/screenshots/note-edit.png', alt: { en: 'Sora Source Editor', zh: 'Sora 源码编辑器' }, label: { en: 'Sora Editor', zh: '源码编辑器' } },
        { src: 'assets/screenshots/note-read.png', alt: { en: 'Reading View with RaTeX math', zh: '阅读视图与公式' }, label: { en: 'Reading & RaTeX', zh: '阅读与公式' } },
        { src: 'assets/screenshots/note-tasks.png', alt: { en: 'Interactive checklists', zh: '交互式任务清单' }, label: { en: 'Checklists', zh: '任务清单' } },
      ],
    },
    {
      id: 'search',
      kind: 'shots',
      title: { en: 'Weave & Semantic Setup', zh: 'Weave 织链与端侧检索' },
      desc: {
        en: 'Combine keyword precision with 165 MB CPU embeddings, then link related notes with inline passage previews.',
        zh: '结合关键词精准度与 165 MB 端侧向量模型，关联前直接预览目标段落内容。',
      },
      shots: [
        { src: 'assets/screenshots/weave.png', alt: { en: 'Weave suggestion panel', zh: 'Weave 推荐面板' }, label: { en: 'Weave Panel', zh: 'Weave 面板' } },
        { src: 'assets/screenshots/semantic-search.png', alt: { en: 'Semantic search results', zh: '语义搜索结果' }, label: { en: 'Semantic Hits', zh: '语义检索结果' } },
        { src: 'assets/screenshots/semantic-setup.png', alt: { en: '165 MB model setup', zh: '165 MB 模型配置' }, label: { en: 'Model Setup', zh: '模型下载配置' } },
      ],
    },
  ] as ShowcaseSlide[],
};

export const EXPLORE_COPY = {
  title: { en: 'Built around your\nreal vault', zh: '围绕你的真实目录，\n扎实打磨每一处' },
  sub: {
    en: 'No proprietary database lock-in, no mandatory cloud subscription. Inspect four architectural pillars that keep Looma fast, interoperable, and safe.',
    zh: '不绑架专有数据库，不依赖云端订阅。四个清晰解耦的工程支柱，让纯文本既轻盈互通又安全可靠。',
  },
  cards: [
    {
      id: 'plain',
      icon: 'i-file',
      title: { en: 'Plain .md & Obsidian Ready', zh: '纯文本 .md 与 Obsidian 互通' },
      meta: { en: 'java.io.File · YAML · ![[img|w]]', zh: 'java.io.File · YAML · 宽度图片' },
      desc: {
        en: 'Share one folder with desktop Obsidian via Syncthing or Git.',
        zh: '配合 Syncthing 或 Git 与桌面 Obsidian 共用同一文件夹。',
      },
      href: '#showcase',
      slideIndex: 2,
      accent: '#258bfd',
      glow: 'rgba(37, 139, 253, 0.22)',
    },
    {
      id: 'safe',
      icon: 'i-shield',
      title: { en: 'Safe Writes & Conflict Shield', zh: 'Safe Writes 安全写入与防冲突' },
      meta: { en: 'Mutex · SHA-256 · .looma/trash/', zh: '互斥锁 · SHA-256 · 可恢复回收站' },
      desc: {
        en: 'Verifies NoteRevision hashes before saving and preserves conflict copies on external edits.',
        zh: '写入前校验修订哈希，遇到外部修改自动保留冲突副本。',
      },
      href: '#privacy',
      accent: '#19b94e',
      glow: 'rgba(25, 185, 78, 0.22)',
    },
    {
      id: 'weave',
      icon: 'i-link',
      title: { en: 'Weave Discovery & Relinking', zh: 'Weave 双链发现与安全重写' },
      meta: { en: 'Hybrid RRF · VaultRelocation', zh: '混合信号 · 可恢复重命名日志' },
      desc: {
        en: 'Finds unlinked notes across folders and updates incoming [[wiki links]] automatically on rename.',
        zh: '跨目录推荐关联笔记，重命名时自动原子更新引用链接。',
      },
      href: '#showcase',
      slideIndex: 4,
      accent: '#fa4438',
      glow: 'rgba(250, 68, 56, 0.20)',
    },
    {
      id: 's3',
      icon: 'i-image',
      title: { en: 'Optional S3 Image Host', zh: '可选 S3 兼容图床托管' },
      meta: { en: 'AWS SigV4 · Keystore AES-256-GCM', zh: 'SigV4 签名 · 硬件密钥加密' },
      desc: {
        en: 'Images stay local by default; opt in to any S3-compatible host when you want cloud URLs.',
        zh: '图片默认本地存储，按需配置 S3 兼容图床才会上传外链。',
      },
      href: '#faq',
      accent: '#fec911',
      glow: 'rgba(254, 201, 17, 0.26)',
    },
  ] as ExploreCard[],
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
        en: '"Cold brew.md" only mentions coarse ground coffee, cold water, and 14 hours in the fridge—zero literal words match "drink" or "home", yet semantic search places it #1.',
        zh: '“Cold brew.md” 全文只有粗磨咖啡粉、冷水和冷藏 14 小时，没有任何字面匹配；但 EmbeddingGemma 2 理解了“自制饮品”的含义并排在第一。',
      },
      semanticHits: [
        { path: 'Cold brew.md', score: '0.84', reason: { en: '100 g coarse ground coffee · 1 L cold water · 14 hours in fridge', zh: '100 g 粗磨咖啡粉 · 1 L 冷水 · 冷藏浸泡 14 小时' } },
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
    },
    {
      kicker: { en: 'Storage · PassageVectorStore', zh: '隔离存储 · PassageVectorStore' },
      title: { en: 'Incremental WorkManager indexing', zh: 'WorkManager 增量构建段落向量索引' },
      body: {
        en: 'Changed notes trigger background passage re-embedding cleanly without re-indexing your entire vault. Separate SQLite storage keeps Room databases clean across model upgrades.',
        zh: '仅对变更段落由 WorkManager 后台增量重建向量；独立 SQLite 存储与 Room 数据库物理隔离，日后升级模型互不污染。',
      },
    },
  ],
};

export const PRIVACY_COPY = {
  title: {
    en: 'Your notes stay on your phone.\nZero bytes leave to the cloud.',
    zh: '你的笔记永远留在手机本地，\n云端上传字节始终为零。',
  },
  sub: {
    en: 'No account wall, no telemetry SDK, no hidden server index. All Markdown files and 768-dimensional vectors live strictly inside your device storage.',
    zh: '不设账号门槛、不接遥测 SDK、不建云端索引。所有 Markdown 文件与 768 维向量均严格留在你的设备存储中。',
  },
  link: { en: 'Inspect the open-source code', zh: '检阅开源代码' },
  chips: [
    { label: { en: 'Plain .md', zh: '纯文本 .md' }, icon: 'i-file' },
    { label: { en: 'Offline CPU', zh: '离线 CPU' }, icon: 'i-cloud-off' },
    { label: { en: 'SHA-256', zh: '哈希校验' }, icon: 'i-shield' },
    { label: { en: 'No Account', zh: '零账号' }, icon: 'i-cpu' },
  ],
};

export const FAQ_COPY = {
  title: { en: 'Want to learn more?', zh: '常见问题' },
  sub: {
    en: 'Verified details for Looma v0.4.0. Explore the full Kotlin architecture and changelog on GitHub.',
    zh: '以下说明均对齐 Looma v0.4.0 实装特性，欢迎前往 GitHub 查看完整架构与更新日志。',
  },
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
        en: 'By default, images save directly beside your Markdown files inside the vault so everything stays offline. If you prefer cloud URLs, v0.4.0 includes an optional S3-compatible image host signed with AWS SigV4 (Ktor) and credentials encrypted via Android Keystore <code>AES-256-GCM</code>.',
        zh: '默认直接保存在本地笔记目录旁，完全离线。如果你希望生成外链，可以在设置中可选配置任意 S3 兼容图床，请求通过 AWS SigV4 签名上传，密钥经 Android Keystore <code>AES-256-GCM</code> 加密保存，不启用则不触发图片上传。',
      },
    },
    {
      q: { en: 'Does Looma require downloading an AI model to take notes?', zh: '必须先下载 AI 模型才能记笔记吗？' },
      a: {
        en: 'Not at all. Folder browsing, <code>sora-editor</code>, RaTeX math rendering, interactive checklists, and fast keyword + tag search work immediately on install without any download. Semantic search is an opt-in 165 MB model download verified with SHA-256.',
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
    {
      q: { en: 'What makes Weave different from manual [[wiki links]]?', zh: 'Weave 与手动输入 [[双链]] 有什么区别？' },
      a: {
        en: 'Weave combines semantic passage embeddings with keyword overlap to proactively suggest connections you hadn’t noticed, lets you preview context before inserting <code>[[Note]]</code>, and uses <code>VaultRelocation</code> journals to update incoming links automatically on rename.',
        zh: 'Weave 会结合段落向量与关键词为你发现隐含关联，支持插入前预览正文，并在你重命名笔记时由 <code>VaultRelocation</code> 日志安全重写全库双向引用。',
      },
    },
    {
      q: { en: 'What about desktop versions or built-in S3 vault sync?', zh: '桌面端或内置双端云盘笔记库同步现状如何？' },
      a: {
        en: 'In <code>v0.4.0</code>, Looma stays sharply focused on Android local-first notes, Weave, and on-device semantic search—removing the legacy experimental Ask agent and built-in two-way R2/S3 vault sync in favor of external tools like Syncthing, Git, and desktop Obsidian.',
        zh: '在当前 <code>v0.4.0</code> 中，Looma 专注打磨 Android 本地优先 Markdown 写作、Weave 织链与端侧语义检索；此前试验性的 Ask 对话与内置双向 S3/R2 Vault 同步已裁剪，多端同步推荐使用 Syncthing、Git 或 Obsidian 共用同一文件夹。',
      },
    },
  ] as FaqItem[],
};

export const GET_COPY = {
  title: { en: 'Get Looma v0.4.0', zh: '获取 Looma v0.4.0' },
  specs: {
    en: 'Signed Release APK · Android 9.0–16 (API 28–36) · arm64-v8a · Optional 165 MB EmbeddingGemma 2',
    zh: '签名 Release APK · Android 9.0–16 (API 28–36) · arm64-v8a · 可选 165 MB 端侧模型',
  },
  btnPrimary: { en: 'Download Release APK', zh: '前往下载 APK' },
  btnSecondary: { en: 'View GitHub Source', zh: '浏览仓库源码' },
  buildCommand: 'cd android && ./gradlew assembleDebug && ./gradlew check',
  copyLabel: { en: 'Copy command', zh: '复制命令' },
  copiedLabel: { en: 'Copied!', zh: '已复制' },
};

export const FOOTER_COPY = {
  brandNote: { en: 'Looma v0.4.0 · Local-first Markdown notes for Android', zh: 'Looma v0.4.0 · 面向 Android 的本地纯文本笔记' },
  links: [
    { label: { en: 'GitHub', zh: 'GitHub' }, href: GITHUB_URL, external: true },
    { label: { en: 'Releases', zh: '发布页' }, href: RELEASES_URL, external: true },
    { label: { en: 'Privacy & FAQ', zh: '隐私与问答' }, href: '#faq', external: false },
    { label: { en: 'Back to top', zh: '回到顶部' }, href: '#top', external: false },
  ],
};
