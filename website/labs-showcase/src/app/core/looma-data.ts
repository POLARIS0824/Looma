import { BiText, LabsCategory } from './i18n.service';

export type ShapeKind = 'hexagon' | 'circle' | 'square' | 'clover' | 'leaf';

export interface CategoryMeta {
  key: LabsCategory;
  label: BiText;
  heading: BiText;
  buttonClass: string;
  shape: ShapeKind;
}

export interface HeroSlide {
  id: string;
  mask: ShapeKind;
  eyebrow: BiText;
  title: BiText;
  subtitle: BiText;
  ctaLabel: BiText;
  route: string;
  screenshot: string;
  secondaryScreenshot?: string;
  videoSrc?: string;
  posterSrc?: string;
  accentColor: string;
  tag: BiText;
}

export interface ExperimentCard {
  id: string;
  category: Exclude<LabsCategory, 'all'>;
  dark: boolean;
  title: BiText;
  subtitle: BiText;
  image: string;
  badge: BiText;
  ctaLabel: BiText;
  route: string;
  details: {
    summary: BiText;
    bullets: BiText[];
    tech: string[];
  };
}

export interface GraduationItem {
  id: string;
  origin: BiText;
  destination: BiText;
  headline: BiText;
  description: BiText;
  ctaLabel: BiText;
  route: string;
  image: string;
  accent: string;
}

export interface SampleNote {
  id: string;
  path: string;
  title: string;
  folder: string;
  tags: string[];
  linksTo: string[];
  markdown: string;
  excerpt: BiText;
  semanticConcepts: string[];
}

export interface PresetQuery {
  id: string;
  query: string;
  label: BiText;
  explanation: BiText;
  semanticOrder: { noteId: string; score: number; reason: BiText }[];
}

export const GITHUB_URL = 'https://github.com/POLARIS0824/HUST-Software-Engineering-Project';
export const RELEASES_URL = `${GITHUB_URL}/releases`;

export const CATEGORIES: CategoryMeta[] = [
  {
    key: 'all',
    label: { en: 'All', zh: '全部能力' },
    heading: { en: 'Be the first to weave', zh: '把零散想法织成一张网' },
    buttonClass: 'categories__button--all',
    shape: 'hexagon',
  },
  {
    key: 'create',
    label: { en: 'Vault & Editor', zh: '笔记库与编辑' },
    heading: { en: 'Notes that stay yours', zh: '笔记始终属于你' },
    buttonClass: 'categories__button--create',
    shape: 'square',
  },
  {
    key: 'develop',
    label: { en: 'On-Device AI', zh: '端侧语义引擎' },
    heading: { en: 'Search by meaning, offline', zh: '离线运行的端侧语义搜索' },
    buttonClass: 'categories__button--develop',
    shape: 'hexagon',
  },
  {
    key: 'explore',
    label: { en: 'Weave & Links', zh: '织链与双链' },
    heading: { en: 'Connect ideas automatically', zh: '发现笔记之间的隐含联系' },
    buttonClass: 'categories__button--explore',
    shape: 'clover',
  },
  {
    key: 'learn',
    label: { en: 'M3 Expressive', zh: 'M3 Expressive' },
    heading: { en: 'Fluid shapes and dynamic color', zh: '流动的形状与动态色彩' },
    buttonClass: 'categories__button--learn',
    shape: 'circle',
  },
];

export const HERO_SLIDES: HeroSlide[] = [
  {
    id: 'looma-vault',
    mask: 'square',
    eyebrow: { en: 'ANDROID 9.0+ · LOCAL-FIRST · v0.4.0', zh: 'ANDROID 9.0+ · 本地优先 · v0.4.0' },
    title: { en: 'Looma', zh: 'Looma' },
    subtitle: {
      en: 'Local-first Markdown notes for Android with on-device semantic search. Open the same folder in Obsidian and nothing changes.',
      zh: '本地优先的 Android Markdown 笔记，内置端侧语义搜索。用 Obsidian 打开同一个文件夹，内容完全一致。',
    },
    ctaLabel: { en: 'Try Playground', zh: '体验交互实验室' },
    route: '/playground',
    screenshot: 'assets/screenshots/home.png',
    secondaryScreenshot: 'assets/screenshots/note-read.png',
    videoSrc: 'assets/demo.mp4',
    posterSrc: 'assets/demo.gif',
    accentColor: '#5E9BFF',
    tag: { en: 'Plain UTF-8 .md files', zh: '纯文本 .md 文件' },
  },
  {
    id: 'semantic-cpu',
    mask: 'circle',
    eyebrow: { en: 'LITERT-LM · EMBEDDINGGEMMA 2', zh: 'LITERT-LM · EMBEDDINGGEMMA 2' },
    title: { en: 'Search by meaning', zh: '按意思找笔记' },
    subtitle: {
      en: 'Query "drink to make at home" and find your Cold brew recipe—embedded in 768 dimensions locally on your phone CPU.',
      zh: '搜索 “drink to make at home” 也能命中冷萃咖啡配方——768 维向量全程在手机 CPU 上离线计算。',
    },
    ctaLabel: { en: 'Simulate Search', zh: '试一试语义对比' },
    route: '/playground',
    screenshot: 'assets/screenshots/semantic-search.png',
    secondaryScreenshot: 'assets/screenshots/semantic-setup.png',
    accentColor: '#48F08B',
    tag: { en: '165 MB · Zero cloud leakage', zh: '165 MB · 零云端上传' },
  },
  {
    id: 'weave-links',
    mask: 'hexagon',
    eyebrow: { en: 'HYBRID RECALL · BACKLINKS', zh: '混合召回 · 反向链接' },
    title: { en: 'Weave connections', zh: 'Weave 智能织链' },
    subtitle: {
      en: 'Combine vector similarity and keyword overlap to discover related notes, preview [[wiki links]], and auto-update links on rename.',
      zh: '融合语义向量与关键词信号推荐相关笔记，预览并插入 [[双链]]，重命名文件时自动重写全库引用。',
    },
    ctaLabel: { en: 'Explore Architecture', zh: '查看架构设计' },
    route: '/architecture',
    screenshot: 'assets/screenshots/weave.png',
    secondaryScreenshot: 'assets/screenshots/note-tasks.png',
    accentColor: '#FCC934',
    tag: { en: 'Obsidian syntax ready', zh: '兼容 Obsidian 语法' },
  },
  {
    id: 'm3-expressive',
    mask: 'clover',
    eyebrow: { en: 'JETPACK COMPOSE · NAVIGATION 3', zh: 'JETPACK COMPOSE · NAVIGATION 3' },
    title: { en: 'M3 Expressive', zh: 'M3 Expressive' },
    subtitle: {
      en: 'Dynamic Color, Google Sans Flex typography, predictive back gestures, shape morphing, and RaTeX math in Light & Dark themes.',
      zh: '动态取色、Google Sans Flex 可变字体、预测性返回、形状变形，以及浅色/深色双主题下的 RaTeX 公式渲染。',
    },
    ctaLabel: { en: 'View v0.4.0 Release', zh: '查看 v0.4.0 发布' },
    route: '/releases',
    screenshot: 'assets/screenshots/dark-read.png',
    secondaryScreenshot: 'assets/screenshots/dark-home.png',
    accentColor: '#FFBDF9',
    tag: { en: 'Kotlin 2.4 · API 28–37', zh: 'Kotlin 2.4 · API 28–37' },
  },
];

export const EXPERIMENT_CARDS: ExperimentCard[] = [
  {
    id: 'vault-home',
    category: 'create',
    dark: false,
    title: { en: 'Vault Home & Folders', zh: '笔记库首页与目录' },
    subtitle: {
      en: 'Reads .md files directly in place via java.io.File. Recent cards, nested folders, tags, and atomic Mutex writes.',
      zh: '通过 java.io.File 原地读写 .md 文件，展示最近笔记、多级目录、标签与原子互斥写入。',
    },
    image: 'assets/screenshots/home.png',
    badge: { en: 'Local-First', zh: '本地优先' },
    ctaLabel: { en: 'Inspect flow', zh: '查看细节' },
    route: '/architecture',
    details: {
      summary: {
        en: 'Markdown files on shared storage are the sole source of truth. Room (looma_index.db) only holds a rebuildable index.',
        zh: '磁盘上的 .md 文件是唯一事实来源。Room（looma_index.db）仅存储可随时重建的派生索引。',
      },
      bullets: [
        { en: 'SHA-256 NoteRevision checks prevent overwriting external edits', zh: '写入前校验 SHA-256 修订哈希，外部修改时自动保留冲突副本' },
        { en: 'Deleted notes move safely to .looma/trash/ inside your vault', zh: '删除的笔记移入笔记库内的 .looma/trash/，随时还原' },
        { en: 'Works seamlessly alongside Syncthing, Git, and desktop Obsidian', zh: '可与 Syncthing、Git 或桌面端 Obsidian 共用同一文件夹' },
      ],
      tech: ['java.io.File', 'Room Index', 'Mutex Coordinator', 'SHA-256'],
    },
  },
  {
    id: 'semantic-search',
    category: 'develop',
    dark: true,
    title: { en: 'On-Device Semantic Search', zh: '端侧 CPU 语义检索' },
    subtitle: {
      en: 'EmbeddingGemma 2 (270M) runs locally on CPU via LiteRT-LM. Understands intent even when zero keywords match.',
      zh: '通过 LiteRT-LM 在手机 CPU 上运行 EmbeddingGemma 2，即使字面不匹配也能凭语义精准召回。',
    },
    image: 'assets/screenshots/semantic-search.png',
    badge: { en: '768-dim CPU', zh: '768 维端侧' },
    ctaLabel: { en: 'Try simulator', zh: '在线对比试玩' },
    route: '/playground',
    details: {
      summary: {
        en: 'Passages are embedded into 768-dimensional vectors stored in PassageVectorStore—isolated from Room so model upgrades stay clean.',
        zh: '每篇笔记按段落切分并编码为 768 维向量存入独立的 PassageVectorStore SQLite 数据库。',
      },
      bullets: [
        { en: 'One-time 165 MB Hugging Face download verified by SHA-256', zh: '仅需一次性从 Hugging Face 下载约 165 MB 模型并校验 SHA-256' },
        { en: 'WorkManager updates vectors incrementally in the background', zh: 'WorkManager 后台增量更新变更段落的向量索引' },
        { en: 'LocalModelSession releases memory automatically on onTrimMemory', zh: '退入后台或内存紧张时自动释放推理引擎内存' },
      ],
      tech: ['litertlm-android', 'EmbeddingGemma 2', 'WorkManager', 'SQLite Vectors'],
    },
  },
  {
    id: 'weave-connections',
    category: 'explore',
    dark: false,
    title: { en: 'Weave Connections', zh: 'Weave 智能织链' },
    subtitle: {
      en: 'Combines semantic similarity and keyword overlap to suggest related notes and preview [[wiki links]] before inserting.',
      zh: '融合语义向量与关键词重合度，主动推荐相关笔记，并在插入 [[双链]] 前提供上下文预览。',
    },
    image: 'assets/screenshots/weave.png',
    badge: { en: 'Hybrid Signal', zh: '混合推荐' },
    ctaLabel: { en: 'Preview Weave', zh: '体验织链' },
    route: '/playground',
    details: {
      summary: {
        en: 'Surfaces unlinked connections with similarity percentages and remembers pinned or dismissed suggestions in looma_search.db.',
        zh: '展示相似度评分与共同词汇，并记录固定与忽略偏好，让知识网络随写作自然生长。',
      },
      bullets: [
        { en: 'Preview exact [[Note]] insertion before committing changes', zh: '插入前先预览目标笔记段落与链接位置' },
        { en: 'Filter out already-linked notes with "Hide linked"', zh: '一键隐藏已关联笔记，只发现新的潜在连接' },
        { en: 'Rename any note and VaultRelocation journal updates every reference', zh: '重命名笔记时由操作日志保障全库链接原子更新' },
      ],
      tech: ['Cosine Similarity', 'RRF Fusion', 'SearchDatabase', 'VaultRelocation'],
    },
  },
  {
    id: 'dark-reading',
    category: 'learn',
    dark: true,
    title: { en: 'Dark Theme & RaTeX Math', zh: '深色主题与公式渲染' },
    subtitle: {
      en: 'Crisp LaTeX math blocks, Kotlin syntax highlighting, clickable [[wiki links]], and live Backlinks panel in Dark mode.',
      zh: '深色阅读视图支持 LaTeX 数学公式、代码高亮、可点击 [[双链]] 与底部 Backlinks 反向链接面板。',
    },
    image: 'assets/screenshots/dark-read.png',
    badge: { en: 'RaTeX + Compose', zh: 'RaTeX 公式' },
    ctaLabel: { en: 'Inspect Markdown', zh: '交互式阅读器' },
    route: '/playground',
    details: {
      summary: {
        en: 'Pure-Kotlin Markdown parser in core/markdown/ keeps unit tests blazing fast and renders inline $...$ and block $$...$$ formulas.',
        zh: '位于 core/markdown/ 的纯 Kotlin 解析器不依赖 Android SDK，支持毫秒级单测与公式渲染。',
      },
      bullets: [
        { en: 'Currency amounts like $5 stay plain text without breaking math', zh: '智能区分价格文本如 $5 与行内数学公式' },
        { en: 'Backlinks panel lists every incoming reference without scanning disk', zh: '反向链接面板直接读取索引，无需全盘扫描' },
        { en: 'Follows Material 3 Expressive surface hierarchy in Light and Dark', zh: '严格遵循 Material 3 Expressive 浅色/深色层级配色' },
      ],
      tech: ['core/markdown', 'RaTeX', 'multiplatform-markdown-renderer', 'M3 Expressive'],
    },
  },
  {
    id: 'sora-editor',
    category: 'create',
    dark: false,
    title: { en: 'Sora Source Editor', zh: 'Sora 源码编辑器' },
    subtitle: {
      en: 'Edit raw Markdown with syntax styling, a reorderable formatting toolbar, YAML frontmatter support, and 2s debounced autosave.',
      zh: '基于 sora-editor 的纯文本编辑体验，配备可自定义排序的格式工具栏与 2 秒防抖自动保存。',
    },
    image: 'assets/screenshots/note-edit.png',
    badge: { en: 'sora-editor', zh: '源码直写' },
    ctaLabel: { en: 'Try live editor', zh: '试玩双栏预览' },
    route: '/playground',
    details: {
      summary: {
        en: 'Zero lock-in formatting: toggle bold, links, checklists, or images directly in UTF-8 Markdown with automatic conflict safety.',
        zh: '所见即纯文本源码：工具栏一键插入双链、图片、任务与格式，并保留完整撤销栈。',
      },
      bullets: [
        { en: 'Customizable toolbar action order persisted in DataStore', zh: '支持自定义工具栏按钮顺序并持久化' },
        { en: '2-second debounced saves run in NonCancellable IO scope', zh: '2 秒防抖自动落盘，离开页面也不中断写入' },
        { en: 'Supports up to 2 MiB per note and 72-char filenames', zh: '单篇笔记支持最高 2 MiB，稳健处理长文' },
      ],
      tech: ['sora-editor', 'Debounced Save', 'DataStore', 'NonCancellable IO'],
    },
  },
  {
    id: 'tasks-tables',
    category: 'explore',
    dark: false,
    title: { en: 'Interactive Tasks & Tables', zh: '交互式任务与表格' },
    subtitle: {
      en: 'Tap checkboxes directly in Reading mode to toggle - [ ] / - [x] in the underlying .md file. Full GFM tables included.',
      zh: '在阅读模式下直接点击复选框即可回写 .md 文件中的 - [ ] / - [x]，并完整支持 GFM 表格。',
    },
    image: 'assets/screenshots/note-tasks.png',
    badge: { en: 'GFM + Wiki', zh: 'GFM 扩展' },
    ctaLabel: { en: 'Test in Playground', zh: '体验交互' },
    route: '/playground',
    details: {
      summary: {
        en: 'Task byte offsets are indexed so toggling a checklist updates the exact line safely without re-serializing your whole note.',
        zh: '索引记录任务行位置，勾选复选框时精准原地更新对应行，不破坏原有排版。',
      },
      bullets: [
        { en: 'YAML frontmatter hides cleanly in Read mode', zh: 'YAML frontmatter 在阅读视图自动隐藏' },
        { en: 'Nested tags like #project/android index cleanly onto cards', zh: '支持 #project/android 等嵌套标签检索' },
        { en: 'Embedded images support Obsidian width syntax ![[photo.png|300]]', zh: '兼容 ![[photo.png|300]] 宽度语法嵌入图片' },
      ],
      tech: ['GFM Tables', 'Task Toggle', 'YAML Frontmatter', 'Coil 3'],
    },
  },
  {
    id: 'model-setup',
    category: 'develop',
    dark: true,
    title: { en: 'Zero-Account Model Setup', zh: '零账号端侧模型配置' },
    subtitle: {
      en: 'Download EmbeddingGemma 2 once in Settings, build the local passage index in the background, then search completely offline.',
      zh: '在设置中一次下载 EmbeddingGemma 2 并后台建库，之后断网也能毫秒级完成语义搜索。',
    },
    image: 'assets/screenshots/semantic-setup.png',
    badge: { en: 'Offline First', zh: '完全离线' },
    ctaLabel: { en: 'Read FAQ', zh: '查看隐私说明' },
    route: '/architecture',
    details: {
      summary: {
        en: 'No login, no telemetry, no analytics SDKs. Network access happens only when you opt in to download the model or configure S3 image bed.',
        zh: '无账号系统、无埋点统计。仅在你主动下载模型或配置 S3 图床时产生网络请求。',
      },
      bullets: [
        { en: 'Resumable download & SHA-256 verification before loading model', zh: '支持校验 SHA-256 后加载，保障端侧模型完整性' },
        { en: 'ARM64-v8a release APK keeps binary lean and native inference fast', zh: 'Release 构建精简为 arm64-v8a 原生库，兼顾包体与推理速度' },
        { en: 'Optional S3 image bed encrypts keys with Keystore AES-256-GCM', zh: '可选 S3 图床使用 Android Keystore AES-256-GCM 加密密钥' },
      ],
      tech: ['Hugging Face', 'SHA-256 Verify', 'AES-256-GCM', 'AWS SigV4'],
    },
  },
  {
    id: 'vault-gate',
    category: 'learn',
    dark: false,
    title: { en: 'Shape Morphing & Navigation 3', zh: '形状变形与 Navigation 3' },
    subtitle: {
      en: 'Built on Jetpack Compose Material 3 Expressive with MaterialShapes, predictive back, shared elements, and EN/ZH switching.',
      zh: '基于 Jetpack Compose Material 3 Expressive、MaterialShapes、预测性返回与共享元素过渡，支持中英文一键切换。',
    },
    image: 'assets/screenshots/vault-gate.png',
    badge: { en: 'Compose 1.13', zh: 'M3 1.5.0' },
    ctaLabel: { en: 'Design tokens', zh: '查看设计规范' },
    route: '/architecture',
    details: {
      summary: {
        en: 'Automated Gradle checks verify typography tokens (verifyTypography) and feature boundaries (verifyFeatureBoundaries) on every CI run.',
        zh: '每次 CI 构建均通过 verifyTypography 与 verifyFeatureBoundaries 自动校验字体与模块边界。',
      },
      bullets: [
        { en: 'Google Sans Flex variable axes across Display & Body scales', zh: '全界面采用 Google Sans Flex 可变字体轴配置' },
        { en: 'Baseline & startup profiles in :baselineprofile module', zh: '独立 :baselineprofile 模块优化冷启动与列表滑动帧率' },
        { en: 'Responsive WideNavigationRail for tablets and foldables', zh: '自适应宽屏导航栏与 640dp 单栏阅读限宽' },
      ],
      tech: ['Material 3 1.5.0', 'Navigation 3', 'Baseline Profiles', 'Google Sans Flex'],
    },
  },
  {
    id: 'dark-home',
    category: 'learn',
    dark: true,
    title: { en: 'Dynamic Color & Dark Mode', zh: '动态取色与深色模式' },
    subtitle: {
      en: 'Adapts seamlessly to Material You wallpaper palettes or SchemeTonalSpot presets across light and dark surfaces.',
      zh: '支持 Android 动态取色或预设色调方案，在浅色与深色界面之间保持一致的视觉层次。',
    },
    image: 'assets/screenshots/dark-home.png',
    badge: { en: 'Dynamic Color', zh: '动态取色' },
    ctaLabel: { en: 'See releases', zh: '获取最新版本' },
    route: '/releases',
    details: {
      summary: {
        en: 'Five surface elevation levels replace noisy shadows, focusing visual emphasis on a single primary action per screen.',
        zh: '用五级 surface 容器明度代替杂乱阴影，确保每个页面只突出一个主任务。',
      },
      bullets: [
        { en: '20dp largeIncreased rounded note cards inspired by Google Keep', zh: '20dp largeIncreased 圆角卡片兼顾紧凑与舒适阅读' },
        { en: 'Spatial spring motion spec (fast/default/slow) across sheets', zh: '全界面统一使用 MotionScheme.expressive() 弹性动效' },
        { en: 'In-app English and Simplified Chinese locale switch', zh: '应用内实时切换简体中文与英文，无需重启系统语言' },
      ],
      tech: ['Dynamic Color', 'SchemeTonalSpot', 'MotionScheme', 'Edge-to-Edge'],
    },
  },
];

export const GRADUATION_ITEMS: GraduationItem[] = [
  {
    id: 'obsidian-interoperability',
    origin: { en: 'Plain .md', zh: '纯 .md 文件' },
    destination: { en: 'Obsidian Vault', zh: 'Obsidian 互通' },
    headline: { en: 'Zero database lock-in', zh: '告别数据库锁死' },
    description: {
      en: 'Your notes stay UTF-8 Markdown files on disk. Sync with Syncthing or Git and open the exact same folder in Obsidian on desktop.',
      zh: '所有正文都保存在本地磁盘的 UTF-8 .md 文件中。配合 Syncthing 或 Git，电脑上的 Obsidian 打开即用。',
    },
    ctaLabel: { en: 'See vault architecture', zh: '查看存储架构' },
    route: '/architecture',
    image: 'assets/screenshots/note-tasks.png',
    accent: '#FFBDF9',
  },
  {
    id: 'cpu-embeddings',
    origin: { en: '0 Keyword Hits', zh: '零关键词命中' },
    destination: { en: 'EmbeddingGemma CPU', zh: '端侧语义召回' },
    headline: { en: 'Recall by concept', zh: '凭语义召回记忆' },
    description: {
      en: 'Keyword search finds nothing for "drink to make at home". On-device EmbeddingGemma 2 ranks your Cold brew recipe #1—completely offline.',
      zh: '字面搜索找不到“drink to make at home”，而运行在手机 CPU 上的 EmbeddingGemma 2 会把冷萃咖啡配方排到第一。',
    },
    ctaLabel: { en: 'Try live search lab', zh: '打开语义实验室' },
    route: '/playground',
    image: 'assets/screenshots/semantic-search.png',
    accent: '#48F08B',
  },
  {
    id: 'weave-graph',
    origin: { en: 'Loose Notes', zh: '零散想法' },
    destination: { en: '[[Weave]] Net', zh: '[[织链]] 知识网' },
    headline: { en: 'Effortless linking', zh: '让笔记自己长出连接' },
    description: {
      en: 'Weave surfaces related notes using semantic and keyword signals, previews [[links]], and rewrites references safely when you rename.',
      zh: 'Weave 综合语义向量与关键词推荐相关笔记，插入前可预览正文；重命名笔记时自动更新全库链接。',
    },
    ctaLabel: { en: 'Test Weave preview', zh: '预览 Weave 织链' },
    route: '/playground',
    image: 'assets/screenshots/weave.png',
    accent: '#FCC934',
  },
  {
    id: 's3-image-bed',
    origin: { en: 'Local Media', zh: '本地图片附件' },
    destination: { en: 'AES-256 S3 Bed', zh: '加密 S3 图床' },
    headline: { en: 'Flexible image hosting', zh: '本地与图床随心选' },
    description: {
      en: 'Inserted images save beside your notes by default, or upload cleanly via Ktor + AWS SigV4 to any S3-compatible bucket with Keystore encryption.',
      zh: '插入的图片默认保存在本地笔记目录；需要时也可配置 S3 兼容图床，密钥由 Android Keystore AES-256-GCM 加密。',
    },
    ctaLabel: { en: 'Inspect v0.4.0 stack', zh: '查看 v0.4.0 技术栈' },
    route: '/releases',
    image: 'assets/screenshots/dark-home.png',
    accent: '#5E9BFF',
  },
];

export const SAMPLE_VAULT_NOTES: SampleNote[] = [
  {
    id: 'cold-brew',
    path: 'Cold brew.md',
    title: 'Cold brew',
    folder: 'Root',
    tags: ['#recipe'],
    linksTo: [],
    markdown: `- 100 g coarse ground coffee\n- 1 L cold water\n- 14 hours in the fridge\n\nFilter twice. Mix 1:1 with milk.\n\n#recipe`,
    excerpt: {
      en: '100 g coarse ground coffee · 1 L cold water · 14 hours in the fridge. Filter twice. Mix 1:1 with milk.',
      zh: '100g 粗研磨咖啡粉 · 1L 冷水 · 冰箱冷藏萃取 14 小时，过滤两次后 1:1 兑牛奶。',
    },
    semanticConcepts: ['drink', 'beverage', 'coffee', 'home', 'kitchen', 'fridge', 'brew', 'milk', 'recipe', '冷萃', '咖啡', '饮料', '制作'],
  },
  {
    id: 'coffee-chat',
    path: 'Journal/Coffee chat with Mia.md',
    title: 'Coffee chat with Mia',
    folder: 'Journal',
    tags: ['#people', '#journal'],
    linksTo: ['Weekly review'],
    markdown: `Mia keeps her vault in a Git repo and edits on three devices. She wants:\n\n- Offline editing on the subway.\n- Images stored next to notes, not in a database.\n- A search that finds "that note about caching" without the exact words.\n\nFollow up in [[Weekly review]].\n\n#people #journal`,
    excerpt: {
      en: 'Mia keeps her vault in a Git repo and edits on three devices: offline subway editing, images beside notes, semantic recall.',
      zh: 'Mia 用 Git 管理多端笔记库，需要地铁离线编辑、图片随笔记本地存储，以及模糊意思搜索。',
    },
    semanticConcepts: ['git', 'sync', 'devices', 'offline', 'subway', 'drink', 'coffee', 'images', 'semantic', '同步', '离线', '多端'],
  },
  {
    id: 'embedding-notes',
    path: 'Projects/Embedding notes.md',
    title: 'Embedding notes',
    folder: 'Projects',
    tags: ['#research', '#search'],
    linksTo: ['Looma roadmap'],
    markdown: `Looma ranks passages by cosine similarity between the query vector $q$ and each passage vector $p$:\n\n$$\n\\operatorname{sim}(q, p) = \\frac{q \\cdot p}{\\lVert q \\rVert \\, \\lVert p \\rVert}\n$$\n\nA note scores as well as its best passage:\n\n\`\`\`kotlin\nfun dot(a: FloatArray, b: FloatArray): Float {\n  var dot = 0f\n  for (i in a.indices) dot += a[i] * b[i]\n  return dot // inputs are unit vectors\n}\n\`\`\`\n\nBack to [[Looma roadmap]].\n\n#research #search`,
    excerpt: {
      en: 'Ranks passages by cosine similarity sim(q, p) over unit FloatArray vectors and merges keyword + semantic hits with RRF.',
      zh: '利用单位向量点积计算余弦相似度 sim(q, p)，并通过 RRF 倒数排名融合算法合并关键词与语义召回结果。',
    },
    semanticConcepts: ['vector', 'cosine', 'math', 'similarity', 'ranking', 'embedding', 'kotlin', 'dot', 'algorithm', '向量', '余弦', '数学', '算法'],
  },
  {
    id: 'zettelkasten',
    path: 'Reading/Zettelkasten method.md',
    title: 'Zettelkasten method',
    folder: 'Reading',
    tags: ['#method', '#reading'],
    linksTo: ['Reading list', 'Welcome to Looma'],
    markdown: `A Zettelkasten is a set of small notes. Each note holds one idea and links to related ideas.\n\n1. Write one idea per note.\n2. Use your own words.\n3. Link the new note to at least one old note.\n4. Let structure grow from the links.\n\nLooma shows every note that links here in the **Backlinks** panel. Rename this note and every \`[[Zettelkasten method]]\` link updates.\n\nRelated: [[Reading list]], [[Welcome to Looma]].\n\n#method #reading`,
    excerpt: {
      en: 'One idea per note, linked into a growing knowledge web. Backlinks and safe rename relinking keep connections intact.',
      zh: '每张卡片只记一个核心观点，通过双链和反向链接让知识结构自然生长。',
    },
    semanticConcepts: ['zettelkasten', 'links', 'backlinks', 'knowledge', 'graph', 'writing', 'cards', '双链', '卡片', '笔记法', '反向链接'],
  },
  {
    id: 'welcome',
    path: 'Welcome to Looma.md',
    title: 'Welcome to Looma',
    folder: 'Root',
    tags: ['#getting-started', '#looma'],
    linksTo: ['Weekly review', 'Reading list', 'Looma roadmap'],
    markdown: `![[weave-cover.png|600]]\n\nLooma keeps every note as a plain \`.md\` file in a folder you choose. Open the same folder in Obsidian on your laptop and nothing changes.\n\n## Start here\n\n- [x] Connect a vault folder\n- [x] Write your first note\n- [ ] Link two notes with \`[[double brackets]]\`\n\n## Linked notes\n\n- [[Weekly review]] collects open tasks.\n- [[Reading list]] tracks books and papers.\n- [[Looma roadmap]] lists what ships next.\n\n#getting-started #looma`,
    excerpt: {
      en: 'Every note stays a plain .md file in a folder you pick. Open it in Obsidian on desktop and nothing changes.',
      zh: '每篇笔记都是选定目录中的纯 .md 文件，电脑端用 Obsidian 打开同一文件夹完全无缝。',
    },
    semanticConcepts: ['obsidian', 'markdown', 'vault', 'folder', 'start', 'tutorial', 'wiki', '入门', '教程', '笔记库'],
  },
  {
    id: 'reading-notes-zh',
    path: 'Reading/读书笔记.md',
    title: '读书笔记',
    folder: 'Reading',
    tags: ['#读书', '#笔记方法'],
    linksTo: ['Zettelkasten method', 'Reading list'],
    markdown: `把每天读到的东西写成一张卡片，再用 [[Zettelkasten method]] 的方式连起来。\n\n## 本周摘录\n\n> 写作不是思考的结果，写作就是思考本身。\n\n- [x] 读完《卡片笔记写作法》第三章\n- [ ] 整理 [[Reading list]] 里的待读书目\n\n#读书 #笔记方法`,
    excerpt: {
      en: 'Bilingual sample note capturing book highlights in Chinese and linking directly to [[Zettelkasten method]].',
      zh: '把每天读到的灵感写成原子卡片，再用 [[Zettelkasten method]] 连成网络：“写作就是思考本身。”',
    },
    semanticConcepts: ['读书', '写作', '思考', '卡片', 'book', 'reading', 'zettelkasten', 'method'],
  },
];

export const PRESET_QUERIES: PresetQuery[] = [
  {
    id: 'drink-home',
    query: 'drink to make at home',
    label: { en: '"drink to make at home"', zh: '"drink to make at home"（自制饮品）' },
    explanation: {
      en: 'Keyword search finds 0 matching notes because "Cold brew.md" only mentions coffee, cold water, and milk. On-device EmbeddingGemma 2 connects the meaning immediately.',
      zh: '“Cold brew.md” 中完全没有出现 drink、make 或 home，因此关键词搜索返回 0 条结果；开启端侧语义搜索后，EmbeddingGemma 2 直接将冷萃咖啡配方排在第一位。',
    },
    semanticOrder: [
      { noteId: 'cold-brew', score: 0.84, reason: { en: 'Recipe for cold coffee beverage with water & milk', zh: '咖啡粉 + 冷水 + 牛奶的居家饮品配方' } },
      { noteId: 'coffee-chat', score: 0.61, reason: { en: 'Mentions coffee chat and mobile workflow', zh: '包含咖啡交流语境' } },
      { noteId: 'welcome', score: 0.34, reason: { en: 'General vault overview', zh: '笔记库概览' } },
    ],
  },
  {
    id: 'vector-math',
    query: 'how cosine similarity ranks passages',
    label: { en: '"how cosine similarity ranks passages"', zh: '"how cosine similarity ranks passages"' },
    explanation: {
      en: 'Matches both conceptual query phrasing and exact technical terms in Projects/Embedding notes.md.',
      zh: '同时命中向量排序概念与 Projects/Embedding notes.md 中的数学公式定义。',
    },
    semanticOrder: [
      { noteId: 'embedding-notes', score: 0.91, reason: { en: 'Contains sim(q, p) formula and Kotlin dot()', zh: '包含 sim(q, p) 公式与 Kotlin 点积实现' } },
      { noteId: 'zettelkasten', score: 0.48, reason: { en: 'Explains structured note relationships', zh: '讨论笔记结构与检索关联' } },
      { noteId: 'welcome', score: 0.37, reason: { en: 'References vault structure', zh: '引用笔记库项目结构' } },
    ],
  },
  {
    id: 'sync-subway',
    query: 'offline git workflow across devices',
    label: { en: '"offline git workflow across devices"', zh: '"offline git workflow across devices"' },
    explanation: {
      en: 'Surfaces Mia’s multi-device Git notes and Looma’s plain-file Obsidian interoperability.',
      zh: '精准定位 Mia 的多端 Git 离线需求与 Looma 的纯文本 Obsidian 互通说明。',
    },
    semanticOrder: [
      { noteId: 'coffee-chat', score: 0.87, reason: { en: 'Git repo across 3 devices + offline subway editing', zh: '三端 Git 同步与地铁离线编辑需求' } },
      { noteId: 'welcome', score: 0.69, reason: { en: 'Same .md folder shared with Obsidian on laptop', zh: '与桌面端 Obsidian 共用同一文件夹' } },
      { noteId: 'zettelkasten', score: 0.42, reason: { en: 'Portable linked Markdown notes', zh: '可迁移的双链笔记体系' } },
    ],
  },
  {
    id: 'reading-zh',
    query: '如何用卡片做阅读思考',
    label: { en: '"如何用卡片做阅读思考"', zh: '"如何用卡片做阅读思考"' },
    explanation: {
      en: 'Cross-lingual semantic matching surfaces both Chinese 读书笔记.md and English Zettelkasten method.md!',
      zh: '跨语言语义匹配同时召回中文《读书笔记.md》与英文《Zettelkasten method.md》！',
    },
    semanticOrder: [
      { noteId: 'reading-notes-zh', score: 0.89, reason: { en: '“把每天读到的东西写成一张卡片” + 写作就是思考', zh: '直接探讨卡片笔记与阅读思考' } },
      { noteId: 'zettelkasten', score: 0.82, reason: { en: 'Cross-lingual match for Zettelkasten card method', zh: '跨语言匹配 Zettelkasten 卡片笔记法' } },
      { noteId: 'welcome', score: 0.41, reason: { en: 'Getting started checklist', zh: '入门指南链接' } },
    ],
  },
];
