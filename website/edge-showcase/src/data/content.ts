export type Lang = 'en' | 'zh';

export interface BiText {
  en: string;
  zh: string;
}

export interface HeroSlide {
  prefix: BiText;
  highlight: BiText;
  sub: BiText;
  blueGradient?: boolean;
}

export interface FlowSource {
  id: string;
  icon: string;
  label: BiText;
  sub: BiText;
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
  src: string;
  poster: string;
  chapters: VideoChapter[];
}

export interface ShotGroup {
  id: string;
  tab: BiText;
  shots: Array<{ src: string; alt: BiText; label: BiText }>;
}

export interface ArchNode {
  id: 'nav' | 'feature' | 'core' | 'storage';
  label: BiText;
  meta: BiText;
  leaves: string[];
  gateNote: BiText;
}

export interface AgentStepItem {
  num: string;
  tool: string;
  text: BiText;
  tone: 'blue' | 'green' | 'neutral';
}

export interface SyncFlowScenario {
  id: 'first' | 'trash' | 'conflict';
  tab: BiText;
  localLabel: BiText;
  plannerLabel: BiText;
  remoteLabel: BiText;
  summary: BiText;
}

export interface ShowcaseSlide {
  id: string;
  kind: 'arch' | 'agent' | 'sync' | 'morph' | 'video' | 'shots';
  title: BiText;
  desc: BiText;
}

export interface CraftToken {
  raw?: string;
  polished?: string;
  kind: 'keep' | 'drop' | 'swap' | 'vocab' | 'add';
}

export interface ExploreCard {
  id: string;
  icon: string;
  title: BiText;
  desc: BiText;
  meta: BiText;
  href: string;
  slideIndex?: number;
}

export interface HighlightItem {
  quote: BiText;
  source: BiText;
  href: string;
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

export interface FaqItem {
  q: BiText;
  a: BiText;
}

export const GITHUB_URL = 'https://github.com/POLARIS0824/HUST-Software-Engineering-Project';
export const RELEASES_URL = `${GITHUB_URL}/releases`;
export const DOCS_URL = `${GITHUB_URL}/blob/main/docs`;

export const PAGE_META: Record<Lang, { title: string; description: string }> = {
  en: {
    title: 'Looma v0.5.0 — Weave your thoughts.',
    description:
      'Local-first Markdown notes for Android with EmbeddingGemma 2 semantic search, read-only Google ADK 2.2.0 agent, three-layer Safe Writes, and R2/S3 sync.',
  },
  zh: {
    title: 'Looma v0.5.0 — Weave your thoughts.',
    description:
      '本地优先的 Android Markdown 笔记，融合端侧 EmbeddingGemma 2 语义检索、Google ADK 2.2.0 助手、三层安全写入与 R2/S3 双向同步。',
  },
};

export const CHROME_COPY = {
  loaderText: { en: 'Opening local vault', zh: '正在打开本地笔记库' },
  brand: { en: 'Looma', zh: 'Looma' },
  versionTag: 'v0.5.0',
  nav: [
    { id: 'how', href: '#how', label: { en: 'Architecture', zh: '架构' } },
    { id: 'showcase', href: '#showcase', label: { en: 'Features', zh: '演示' } },
    { id: 'gemma', href: '#gemma', label: { en: 'Embedding', zh: '语义' } },
    { id: 'faq', href: '#faq', label: { en: 'FAQ', zh: '问答' } },
  ],
  cta: { en: 'Get the App', zh: '获取 APK' },
};

export const HERO_COPY = {
  eyebrow: {
    en: 'Local-first Markdown notes · On-device AI · v0.5.0',
    zh: '本地纯文本 Markdown · 端侧语义与 ADK 助手 · v0.5.0',
  },
  cta: { en: 'Explore Looma v0.5.0', zh: '浏览 v0.5.0 架构演示' },
  slides: [
    {
      prefix: { en: 'Weave your', zh: 'Weave your' },
      highlight: { en: 'thoughts.', zh: 'thoughts.' },
      sub: {
        en: 'Plain UTF-8 Markdown compatible with Obsidian, paired with on-device EmbeddingGemma 2, a read-only Google ADK 2.2.0 agent, and R2/S3 two-way sync.',
        zh: '与 Obsidian 互通的纯文本 .md 笔记库，融合端侧 EmbeddingGemma 2 语义检索、Google ADK 2.2.0 只读助手与 R2/S3 双向同步。',
      },
      blueGradient: true,
    },
    {
      prefix: { en: 'Own plain files,', zh: '磁盘纯文本为根，' },
      highlight: { en: 'link by meaning.', zh: '端侧语义自动织链' },
      sub: {
        en: 'Weave blends 768-dim CPU embeddings with keyword signals to surface unlinked [[wiki links]] and keep every rename crash-safe.',
        zh: 'Weave 融合 768 维离线向量与关键词信号，主动发现未连接的 [[双向链接]]，并通过崩溃可续跑日志原子更新全库引用。',
      },
    },
    {
      prefix: { en: 'Ask offline with ADK,', zh: '端云一体 ADK 助手，' },
      highlight: { en: 'sync without loss.', zh: '零丢稿双向同步' },
      sub: {
        en: 'Run Gemma 4 E2B/E4B locally via LiteRT-LM or connect OpenAI, Anthropic, and Gemini APIs—protected by Safe Writes and Keystore AES-256-GCM.',
        zh: '支持 LiteRT-LM 离线运行 Gemma 4 或连接三大云端协议，结合三层安全写入与 Keystore 硬件加密，守住每一篇笔记。',
      },
    },
  ] as HeroSlide[],
  cards: [
    { src: 'assets/screenshots/home.png', alt: { en: 'Vault Home', zh: '笔记库首页' } },
    { src: 'assets/screenshots/agent.png', alt: { en: 'ADK Agent', zh: 'ADK 助手' } },
    { src: 'assets/screenshots/weave.png', alt: { en: 'Weave Suggestions', zh: 'Weave 织链' } },
    { src: 'assets/screenshots/sync-preview.png', alt: { en: 'First Sync Preview', zh: '首次同步预览' } },
  ],
};

export const HOW_COPY = {
  title: { en: 'How Looma works', zh: '核心架构与数据流' },
  body: {
    en: 'Looma reads your .md folder directly via java.io.File as the single source of truth. Derived Room indexes, 768-dim vectors, ADK sessions, and sync baselines live cleanly isolated on device.',
    zh: 'Looma 以磁盘 .md 目录为唯一真源。Room 索引、768 维向量、ADK 会话与同步基线各自物理隔离，由四层单向依赖架构与安全写入引擎协同驱动。',
  },
  sources: [
    { id: 'md', icon: 'i-file', label: { en: 'Markdown .md', zh: '纯文本 .md' }, sub: { en: 'UTF-8 · Obsidian', zh: '唯一内容真源' } },
    { id: 'wiki', icon: 'i-link', label: { en: 'Weave [[Links]]', zh: 'Weave 织链' }, sub: { en: '768-dim · Backlinks', zh: '向量 + 反向链接' } },
    { id: 'adk', icon: 'i-bot', label: { en: 'ADK 2.2.0 Agent', zh: 'ADK 2.2.0 助手' }, sub: { en: 'Gemma 4 · Cloud', zh: '只读工具 · 技能' } },
    { id: 'safe', icon: 'i-shield', label: { en: 'Safe Writes', zh: 'Safe Writes' }, sub: { en: 'Mutex · SHA-256', zh: '防冲突 · 崩溃续跑' } },
    { id: 'sync', icon: 'i-sync', label: { en: 'R2 / S3 Sync', zh: 'R2 / S3 同步' }, sub: { en: 'Remotely Save', zh: '首次预览 · 弱 ETag' } },
  ] as FlowSource[],
  hubTitle: { en: 'Looma v0.5.0', zh: 'Looma v0.5.0' },
  hubSub: { en: '251 .kt · 398 tests', zh: '本地优先核心' },
};

export const ARCH_STAGE = {
  rootTitle: 'LoomaApp',
  rootSub: { en: 'by lazy DI · :app + :baselineprofile', zh: '手动依赖装配 · 双模块工程' },
  nodes: [
    {
      id: 'nav',
      label: { en: 'navigation/', zh: 'navigation/ 入口' },
      meta: { en: '6 .kt · 12 Nav3 routes', zh: '6 文件 · 12 条 Nav3 路由' },
      leaves: ['LoomaRoute', 'LoomaNavGraph', 'NavigationRail', 'Predictive Back'],
      gateNote: {
        en: 'Ships 40,601-line generated Baseline Profile in release builds (37.93 MiB arm64-v8a).',
        zh: 'Release 集成 :baselineprofile 生成的 40,601 行启动与滑动配置（APK 37.93 MiB）。',
      },
    },
    {
      id: 'feature',
      label: { en: 'feature/*', zh: 'feature/* 业务层' },
      meta: { en: '166 .kt · 8 domains', zh: '166 文件 · 8 大隔离域' },
      leaves: ['agent (39)', 'note (34)', 'search (30)', 'home (20)', 'sync (17)', 'imagebed (15)'],
      gateNote: {
        en: 'verifyFeatureBoundaries: cross-feature imports allowed via api/ contracts only.',
        zh: '门禁校验：feature 间严禁互引内部实现，仅允许导入对方 api/ 接口包。',
      },
    },
    {
      id: 'core',
      label: { en: 'core/*', zh: 'core/* 基础层' },
      meta: { en: '79 .kt · 10 packages', zh: '79 文件 · 10 个基础包' },
      leaves: ['ui (33) Tokens', 'note (9) Safe Writes', 'markdown (7) Pure JVM', 'localmodel (4)', 's3 (4) SigV4'],
      gateNote: {
        en: 'core/* forbids importing feature/*; core/markdown/ forbids android.* for fast JVM tests.',
        zh: '门禁校验：core/* 严禁反向依赖 feature/*；core/markdown/ 零 android.* 依赖。',
      },
    },
    {
      id: 'storage',
      label: { en: 'Isolated Stores', zh: '7 类隔离存储' },
      meta: { en: '*.md + 4 scoped DBs', zh: '*.md + 独立分库' },
      leaves: ['*.md & .looma/', 'looma_index.db', 'looma_search.db', 'looma_sync.db', 'PassageVectorStore'],
      gateNote: {
        en: 'Rebuilding vectors, resetting sync, or clearing Agent history never touches user .md files.',
        zh: '重建向量库、重置同步或清空对话均物理隔离，永不损伤磁盘上的 Markdown 笔记。',
      },
    },
  ] as ArchNode[],
};

export const AGENT_STAGE = {
  prompt: 'Use defense brief for Looma 0.5.0 · find LOOMA-DEFENSE',
  modeLocal: { en: 'Gemma 4 On-Device', zh: '端侧 Gemma 4' },
  modeCloud: { en: 'Cloud API (Keystore)', zh: '云端 3 协议' },
  modeDesc: {
    local: {
      en: 'LiteRT-LM GPU→CPU fallback · <6 GB RAM pauses EmbeddingGemma via leaseGeneration',
      zh: 'LiteRT-LM GPU 优先回退 CPU · 低内存设备经 leaseGeneration 与向量引擎互斥防 OOM',
    },
    cloud: {
      en: 'Native Ktor OpenAI / Anthropic / Gemini · API key encrypted in Android Keystore AES-256-GCM',
      zh: 'Ktor 原生适配 OpenAI / Anthropic / Gemini · 密钥由 Keystore AES-256-GCM 硬件加密',
    },
  },
  steps: [
    {
      num: '01',
      tool: 'load_skill',
      text: {
        en: 'Loads .looma/skills/defense-brief/SKILL.md via SkillToolset (UTF-8 no-BOM, SnakeYAML).',
        zh: 'SkillToolset 加载内置技能与 .looma/skills/defense-brief/SKILL.md（SnakeYAML 解析）。',
      },
      tone: 'blue',
    },
    {
      num: '02',
      tool: 'search_notes',
      text: {
        en: 'Locates LOOMA-DEFENSE-050 inside 日志/0.5.0 发版与答辩清单.md across Room index.',
        zh: '检索本地索引定位口令校验码 LOOMA-DEFENSE-050（日志/0.5.0 发版与答辩清单.md）。',
      },
      tone: 'blue',
    },
    {
      num: '03',
      tool: 'read_note × 17',
      text: {
        en: 'Cross-reads architecture, Safe Writes, and ADK notes; RoomSessionService & AppSearch persist memory.',
        zh: '交叉阅读架构、安全写入与 ADK 设计笔记，结合 Room 分库会话与 AppSearch 跨会话记忆。',
      },
      tone: 'green',
    },
    {
      num: '04',
      tool: 'read-only gate',
      text: {
        en: 'Zero write tools exposed — files save only when user taps "Save as note" via NoteStore.',
        zh: '只读工具安全边界：助手无法改写原文件，唯有用户主动点「另存为笔记」才经 NoteStore 落盘。',
      },
      tone: 'green',
    },
  ] as AgentStepItem[],
};

export const SYNC_STAGE = {
  scenarios: [
    {
      id: 'first',
      tab: { en: 'First Sync Preview', zh: '首次同步预览' },
      localLabel: { en: '15 local files (86.91 kB)', zh: '本地 15 文件 (86.91 kB)' },
      plannerLabel: { en: 'SyncPlanner · 0 deletes', zh: 'SyncPlanner · 零删除预览' },
      remoteLabel: { en: 'R2 / S3 Bucket', zh: 'R2 / S3 存储桶' },
      summary: {
        en: 'First sync previews counts and deletes nothing; WorkManager runs dataSync in the foreground.',
        zh: '首次同步必须先预览且绝不删除文件；确认后由 WorkManager 前台服务执行（已验证 15 上传，0 冲突）。',
      },
    },
    {
      id: 'trash',
      tab: { en: 'Remote Delete → Trash', zh: '远端删除进回收站' },
      localLabel: { en: 'Unchanged .md (SHA match)', zh: '本地未改（哈希匹配）' },
      plannerLabel: { en: 'NoteStore.trashIf()', zh: '互斥锁复核后软删除' },
      remoteLabel: { en: 'Remote 404 (Deleted)', zh: '远端对象已删除' },
      summary: {
        en: 'Under VaultWriteCoordinator Mutex, unchanged notes move to .looma/trash/ so you can always restore.',
        zh: '在路径 Mutex 锁下复核本地未改后安全移入 .looma/trash/，区别于直接硬删的镜像工具，随时可还原。',
      },
    },
    {
      id: 'conflict',
      tab: { en: 'Divergent Conflict', zh: '双端并发冲突副本' },
      localLabel: { en: 'Edited offline (New SHA)', zh: '手机离线已修改' },
      plannerLabel: { en: 'Keep both versions', zh: '保留双方 · 拒绝覆写' },
      remoteLabel: { en: 'New ETag (W/ stripped)', zh: '远端已更新 (弱 ETag 剥离)' },
      summary: {
        en: 'Saves local edits as "(conflicted copy yyyy-MM-dd HHmmss).md" and pulls remote cleanly.',
        zh: '本地版本另存为带时间戳的 conflicted copy 副本并拉取远端；HEAD/DELETE 携带 Accept-Encoding: identity。',
      },
    },
  ] as SyncFlowScenario[],
};

export const CRAFT_COPY = {
  tabRaw: { en: 'Raw .md Source', zh: 'Markdown 源码' },
  tabPolished: { en: 'Reading + Weave', zh: '阅读视图 + 织链' },
  labelRaw: { en: 'Editing in sora-editor · 2s debounced autosave', zh: 'sora-editor 源码编辑 · 2 秒防抖安全落盘' },
  labelPolished: {
    en: 'core/markdown (Pure JVM) + RaTeX + Weave',
    zh: 'core/markdown 纯 Kotlin 渲染 + RaTeX + Weave',
  },
  chip: { en: '100% plain .md on disk', zh: '磁盘保留 100% 纯 .md' },
  metaSyntax: { en: 'delimiters hidden', zh: '已隐藏源码符号' },
  metaLinks: { en: 'links & tags active', zh: '已激活双链与标签' },
  metaChars: { en: 'tokens displayed', zh: '展示词元' },
  tokensEn: [
    { raw: '##', kind: 'drop' },
    { raw: 'Semantic Search', kind: 'keep' },
    { raw: '- [x]', polished: '✓', kind: 'swap' },
    { raw: 'split', kind: 'keep' },
    { raw: '**H1–H3**', polished: 'H1–H3', kind: 'swap' },
    { raw: 'passages,', kind: 'keep' },
    { raw: 'cite', kind: 'keep' },
    { raw: 'eval', polished: '[[研究/端侧向量检索评测记录]]', kind: 'vocab' },
    { raw: '#rag', kind: 'drop' },
    { polished: '· Backlinks live', kind: 'add' },
  ] as CraftToken[],
  tokensZh: [
    { raw: '##', kind: 'drop' },
    { raw: '端侧语义检索', kind: 'keep' },
    { raw: '- [x]', polished: '✓', kind: 'swap' },
    { raw: '按', kind: 'keep' },
    { raw: '**H1–H3**', polished: 'H1–H3', kind: 'swap' },
    { raw: '标题分段，', kind: 'keep' },
    { raw: '关联', kind: 'keep' },
    { raw: '评测记录', polished: '[[研究/端侧向量检索评测记录]]', kind: 'vocab' },
    { raw: '#rag', kind: 'drop' },
    { polished: '· 反向链接已就绪', kind: 'add' },
  ] as CraftToken[],
};

export const VIDEO_REELS: VideoReel[] = [
  {
    id: 'vault-arch',
    tab: { en: '01 Vault & Safe Writes', zh: '01 架构与安全写' },
    badge: { en: 'Recording 01 · 24.3s · Real Device', zh: '真机实录 01 · 24.3 秒' },
    title: { en: 'Architecture notes, outline & Safe Writes', zh: '架构总览、大纲导航与安全写入' },
    src: 'assets/videos/01-vault-arch.mp4',
    poster: 'assets/videos/01-poster.jpg',
    chapters: [
      { time: 0, label: { en: '00:00 Home', zh: '00:00 首页' } },
      { time: 5, label: { en: '00:05 Layers', zh: '00:05 架构表' } },
      { time: 12, label: { en: '00:12 Outline', zh: '00:12 大纲' } },
      { time: 16, label: { en: '00:16 Safe Writes', zh: '00:16 安全写' } },
      { time: 20, label: { en: '00:20 Backlinks', zh: '00:20 反链' } },
    ],
  },
  {
    id: 'semantic-weave',
    tab: { en: '02 Semantic & Weave', zh: '02 语义与织链' },
    badge: { en: 'Recording 02 · 27.4s · Offline CPU', zh: '真机实录 02 · 27.4 秒' },
    title: { en: 'Zero keyword hits to cross-lingual Weave', zh: '零字面命中到跨语言 Weave 织链' },
    src: 'assets/videos/02-semantic-weave.mp4',
    poster: 'assets/videos/02-poster.jpg',
    chapters: [
      { time: 0, label: { en: '00:00 Keyword 0', zh: '00:00 零命中' } },
      { time: 6, label: { en: '00:06 Semantic ON', zh: '00:06 开语义' } },
      { time: 12, label: { en: '00:12 RaTeX', zh: '00:12 公式' } },
      { time: 17, label: { en: '00:17 Weave', zh: '00:17 推荐' } },
      { time: 19, label: { en: '00:19 Insert Link', zh: '00:19 插双链' } },
    ],
  },
  {
    id: 'adk-agent',
    tab: { en: '03 ADK Agent', zh: '03 ADK 助手' },
    badge: { en: 'Recording 03 · 33.2s · ADK 2.2.0', zh: '真机实录 03 · 33.2 秒' },
    title: { en: 'defense-brief skill & 19 read-only calls', zh: '自定义答辩技能与 19 次工具调用' },
    src: 'assets/videos/03-adk-agent.mp4',
    poster: 'assets/videos/03-poster.jpg',
    chapters: [
      { time: 0, label: { en: '00:00 Agent', zh: '00:00 助手' } },
      { time: 6, label: { en: '00:06 Skills', zh: '00:06 技能' } },
      { time: 10, label: { en: '00:10 History', zh: '00:10 历史' } },
      { time: 17, label: { en: '00:17 19 Calls', zh: '00:17 19次调用' } },
      { time: 29, label: { en: '00:29 Models', zh: '00:29 模型' } },
    ],
  },
];

export const SHOT_GROUPS: ShotGroup[] = [
  {
    id: 'core',
    tab: { en: 'Vault & Editor', zh: '笔记与公式' },
    shots: [
      { src: 'assets/screenshots/home.png', alt: { en: 'Vault Home', zh: '笔记库首页' }, label: { en: 'Vault Home', zh: '笔记库首页' } },
      { src: 'assets/screenshots/note-read.png', alt: { en: 'RaTeX Math', zh: '阅读与 RaTeX 公式' }, label: { en: 'RaTeX Math', zh: '阅读与公式' } },
      { src: 'assets/screenshots/note-edit.png', alt: { en: 'Sora Editor', zh: 'Sora 源码编辑器' }, label: { en: 'Sora Editor', zh: '源码编辑器' } },
    ],
  },
  {
    id: 'ai',
    tab: { en: 'ADK & Models', zh: '助手与模型' },
    shots: [
      { src: 'assets/screenshots/agent.png', alt: { en: 'ADK Agent', zh: 'ADK 助手 19 次调用' }, label: { en: 'ADK Agent (19 calls)', zh: 'ADK 助手（19 次调用）' } },
      { src: 'assets/screenshots/skills.png', alt: { en: 'Skills', zh: '内置与自定义技能' }, label: { en: 'Skills Switcher', zh: '内置与自定义技能' } },
      { src: 'assets/screenshots/models.png', alt: { en: 'Models', zh: 'Gemma 4 与 DeepSeek' }, label: { en: 'Gemma 4 & Cloud API', zh: 'Gemma 4 与云端模型' } },
    ],
  },
  {
    id: 'sync-theme',
    tab: { en: 'Sync & Dark Mode', zh: '同步与深色' },
    shots: [
      { src: 'assets/screenshots/sync-preview.png', alt: { en: 'First Sync Preview', zh: 'R2 首次同步预览' }, label: { en: 'First Sync Preview', zh: '首次同步预览' } },
      { src: 'assets/screenshots/sync.png', alt: { en: 'Sync Ready', zh: '同步完成状态' }, label: { en: 'Sync Ready (15 files)', zh: '同步完成（15 文件）' } },
      { src: 'assets/screenshots/dark-read.png', alt: { en: 'Dark Mode RaTeX', zh: '深色公式阅读' }, label: { en: 'Dark Mode RaTeX', zh: '深色公式阅读' } },
    ],
  },
];

export const SHOWCASE_COPY = {
  slides: [
    {
      id: 'arch',
      kind: 'arch',
      title: { en: 'Layered Architecture & Gates', zh: '四层单向依赖架构与自动化门禁' },
      desc: {
        en: '251 Kotlin files cleanly separated into navigation/, feature/* (api/ contracts only), core/*, and 7 isolated stores.',
        zh: '点击各层节点可查看依赖流向；Gradle verifyFeatureBoundaries 与 verifyTypography 在每次 check 时强制守护模块边界。',
      },
    },
    {
      id: 'agent',
      kind: 'agent',
      title: { en: 'Google ADK 2.2.0 Agent', zh: 'Google ADK 2.2.0 只读智能体与双模推理' },
      desc: {
        en: 'Runs Gemma 4 E2B/E4B locally via LiteRT-LM or cloud APIs with read-only tools, Room history, AppSearch memory, and SkillToolset.',
        zh: '基于 Google ADK 2.2.0 重建，统一接入端侧 Gemma 4 与云端三大协议，内置分库历史、跨会话记忆与自定义技能。',
      },
    },
    {
      id: 'sync',
      kind: 'sync',
      title: { en: 'Safe Writes & R2/S3 Sync', zh: '三层 Safe Writes 与 R2/S3 三向同步状态机' },
      desc: {
        en: 'Path Mutex, SHA-256 optimistic checks, crash-safe rename journals, first-sync preview, and weak ETag normalization.',
        zh: '兼容 Obsidian Remotely Save 未加密布局，通过首次预览、回收站软删除与冲突副本守护每一篇纯文本笔记。',
      },
    },
    {
      id: 'morph',
      kind: 'morph',
      title: { en: 'Source ↔ Reading + Weave', zh: 'Markdown 源码与阅读视图流转' },
      desc: {
        en: 'Edit plain Markdown in sora-editor with 2s debounced autosave, then switch straight to RaTeX math and live backlinks.',
        zh: '在 sora-editor 书写纯文本源码，轻触即切入包含分式 RaTeX 公式与实时反向链接的阅读视图。',
      },
    },
    {
      id: 'video',
      kind: 'video',
      title: { en: 'Real Device Recordings', zh: 'Android 真机实录（支持章节跳转与倍速）' },
      desc: {
        en: 'Captured directly from Looma v0.5.0 running the 14-note Chinese defense vault and 2 custom skills.',
        zh: '采集自运行 Looma v0.5.0 中文答辩演示库的真机录屏，可一键切换三段核心流程演示。',
      },
    },
    {
      id: 'shots',
      kind: 'shots',
      title: { en: 'v0.5.0 Screen Gallery', zh: 'v0.5.0 真机界面巡礼' },
      desc: {
        en: 'Switch across Vault & Editor, ADK & Models, or R2 Sync & Dark Mode captures; click any phone screen to enlarge.',
        zh: '切换浏览核心读写、ADK 助手与 R2 同步三大界面组，点击任意手机画面可放大检视细节。',
      },
    },
  ] as ShowcaseSlide[],
};

export const EXPLORE_COPY = {
  title: { en: 'Built around your\nreal vault', zh: '围绕你的真实目录，\n打磨四项核心支柱' },
  sub: {
    en: 'Rebuilt on a strict core/feature architecture after v0.4.0, restoring full ADK Agent and R2/S3 Sync parity with automated CI gates.',
    zh: '在 v0.4.0 模块化重构基础上全面恢复端云助手与双向同步，所有核心能力均保持低耦合与磁盘开放可迁移。',
  },
  cards: [
    {
      id: 'plain',
      icon: 'i-file',
      title: { en: 'Plain .md & Safe Writes', zh: '纯文本真源与三层安全写' },
      desc: { en: 'Obsidian-ready UTF-8 files guarded by path Mutex, SHA-256 revisions, and .looma/operations/ recovery.', zh: '与 Obsidian 共用文件夹，互斥锁、哈希校验与崩溃日志防止静默覆写。' },
      meta: { en: 'java.io.File · core/note', zh: '251 .kt · 零数据库锁定' },
      href: '#showcase',
      slideIndex: 2,
    },
    {
      id: 'agent',
      icon: 'i-bot',
      title: { en: 'Google ADK 2.2.0 Agent', zh: 'Google ADK 2.2.0 助手' },
      desc: { en: 'Read-only tools + SkillToolset, Gemma 4 E2B/E4B offline or cloud APIs, Room sessions & AppSearch memory.', zh: '端侧 Gemma 4 与云端 3 协议统一编排，支持分库记忆与自定义技能。' },
      meta: { en: 'LiteRT-LM · Keystore AES', zh: '纯只读工具边界' },
      href: '#showcase',
      slideIndex: 1,
    },
    {
      id: 'sync',
      icon: 'i-sync',
      title: { en: 'Two-Way R2 / S3 Sync', zh: 'R2 / S3 双向同步与图床' },
      desc: { en: 'First-sync preview with zero deletes, Remotely Save layout, weak ETag fix, and optional SigV4 image bed.', zh: '先预览后执行，兼容 Remotely Save，支持共用桶错位前缀与 S3 图床。' },
      meta: { en: 'SyncPlanner · WorkManager', zh: '独立 Keystore 硬件加密' },
      href: '#showcase',
      slideIndex: 2,
    },
    {
      id: 'gates',
      icon: 'i-layers',
      title: { en: 'v0.3 → v0.5 CI Gates', zh: '三代演进与 CI 质量门禁' },
      desc: { en: 'Consolidated from 5 modules to 2 (:app + :baselineprofile) with 398 passing unit tests and 0 Lint errors.', zh: '从 5 模块收束为双模块，398 项单测全过、0 Lint 错误、2 项源码门禁。' },
      meta: { en: '37.93 MiB Release APK', zh: '40,601 行基线规则' },
      href: '#showcase',
      slideIndex: 0,
    },
  ] as ExploreCard[],
};

export const HIGHLIGHTS_COPY = [
  {
    quote: {
      en: '“251 Kotlin files, 398 passing unit tests across 60 suites, and 0 Lint errors enforced on every build.”',
      zh: '“251 个 Kotlin 源文件，60 套共 398 项单元测试全部通过，Lint 零错误。”',
    },
    source: {
      en: 'v0.5.0 CI Gates · verifyFeatureBoundaries & verifyTypography',
      zh: 'v0.5.0 CI 门禁实测 · verifyFeatureBoundaries & verifyTypography',
    },
    href: '#get',
  },
  {
    quote: {
      en: '“Diagnosed on device: stripped Cloudflare R2 weak ETags and enforced Accept-Encoding: identity on deletes.”',
      zh: '“真机闭环修复 Cloudflare R2 弱 ETag（W/）导致的条件删除误判与空 ETag 防护。”',
    },
    source: {
      en: 'Commit 1e4724b · S3Client & S3XmlParser',
      zh: 'Commit 1e4724b · S3Client 与 S3XmlParser 修复',
    },
    href: '#showcase',
  },
  {
    quote: {
      en: '“Fixed R8 release minification breaking SKILL.md frontmatter parsing by keeping SnakeYAML class names.”',
      zh: '“真机验收定位 R8 混淆破坏 SKILL.md 解析，精准保留 SnakeYAML 类名。”',
    },
    source: {
      en: 'Commit 0506731 · proguard-rules.pro',
      zh: 'Commit 0506731 · proguard-rules.pro 规则加固',
    },
    href: '#showcase',
  },
  {
    quote: {
      en: '“Consolidated 5 modules into :app + :baselineprofile while restoring full ADK 2.2.0 Agent and R2 Sync parity.”',
      zh: '“从 v0.3.0 五模块收束至双模块，完整回归 ADK 2.2.0 助手与 R2 双向同步（APK 37.93 MiB）。”',
    },
    source: {
      en: 'v0.3.0 → v0.4.0 → v0.5.0 Architecture Evolution',
      zh: 'v0.3.0 → v0.4.0 → v0.5.0 架构演进',
    },
    href: '#showcase',
  },
] as HighlightItem[];

export const GEMMA_COPY = {
  badge: { en: 'LiteRT-LM 0.19.1 · EmbeddingGemma 2 (270M)', zh: 'LiteRT-LM 0.19.1 · EmbeddingGemma 2 (270M)' },
  titleA: { en: 'Keyword search hits zero.', zh: '字面关键词搜不到时，' },
  titleB: { en: 'Meaning connects everything.', zh: '语义向量依然直达答案。' },
  desc: {
    en: '<strong>EmbeddingGemma 2</strong> (157 MiB / 164.6 MB, SHA-256 verified) runs purely on <code>Backend.CPU()</code> to embed heading-aware Markdown passages into 768-dim FloatArrays directly on your phone.',
    zh: '<strong>EmbeddingGemma 2</strong>（157 MiB / 164.6 MB，SHA-256 校验）纯 CPU 运行，按标题切分段落并编码为 768 维单位向量。即使中英文跨语言提问，也能在断网环境下按含义精准召回。',
  },
  legend: [
    { cls: 'lg--en', label: { en: 'English .md', zh: '英文笔记/提问' } },
    { cls: 'lg--zh', label: { en: '中文笔记', zh: '中文笔记' } },
    { cls: 'lg--code', label: { en: 'Math & Code', zh: '公式与代码' } },
    { cls: 'lg--links', label: { en: '[[Wiki Links]]', zh: '[[双向链接]]' } },
  ],
  note: {
    en: 'Conceptual 3D visualization reflecting cosine clustering in PassageVectorStore (768 dims).',
    zh: '概念示意图：展示 PassageVectorStore 中 768 维向量按语义主题聚拢的余弦检索原理。',
  },
  probeTitle: { en: 'Compare Keyword vs. On-Device Semantic Search', zh: '实地对比：关键词搜索 vs 端侧 EmbeddingGemma 2' },
  keywordCol: { en: 'Keyword Match Only', zh: '传统关键词匹配' },
  semanticCol: { en: 'EmbeddingGemma 2 + Weave', zh: 'EmbeddingGemma 2 端侧语义' },
  emptyKeyword: {
    en: '0 exact keyword hits — matches real capture keyword-search.png.',
    zh: '返回 0 条结果——笔记原文字面上没有出现你输入的关键字。',
  },
  probes: [
    {
      id: 'drink',
      query: 'drink to make at home',
      keywordHits: 0,
      explanation: {
        en: 'Verified in recording 02: "冷萃咖啡.md" has zero literal matches for "drink" or "home", yet cross-lingual semantic search ranks it #1.',
        zh: '真机实录 02 验证：《冷萃咖啡.md》没有任何英文词匹配 “drink” 或 “home”，但跨语言语义检索将其排在首位。',
      },
      semanticHits: [
        { path: '冷萃咖啡.md', score: 'Rank #1', reason: { en: '1. 将粗磨咖啡粉倒入玻璃冷萃瓶，缓缓注入冷水…', zh: '冷萃咖啡制作步骤与冷藏萃取配方' } },
        { path: '欢迎使用 Looma.md', score: 'Related', reason: { en: 'Demo vault overview & wiki links', zh: '演示库总览与双链引导内容' } },
      ],
    },
    {
      id: 'memory',
      query: 'avoid OOM running two models on phone',
      keywordHits: 0,
      explanation: {
        en: 'Surfaces the memory-tuning note explaining LocalModelSession.leaseGeneration mutual exclusion on <6 GB RAM phones.',
        zh: '无需输入类名即可命中讨论 <6 GB 设备互斥租约（leaseGeneration）的端侧大模型调优笔记。',
      },
      semanticHits: [
        { path: '研究/端侧大模型内存与推理调优.md', score: 'Rank #1', reason: { en: 'leaseGeneration mutex & GPU→CPU fallback', zh: '低内存互斥租约、CPU 回退与空闲释放' } },
        { path: '研究/端侧语义检索架构.md', score: 'Related', reason: { en: 'Pure Backend.CPU() & PassageVectorStore isolation', zh: '纯 CPU 向量推理选型与独立向量库设计' } },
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
        en: 'Beyond exact "卡片" matching, semantic search connects Chinese card-note queries with the curated technical reading list.',
        zh: '在字面匹配“卡片”之外，语义搜索还将中文阅读思考问题关联到《技术阅读书单》与《本地优先软件七大原则》。',
      },
      semanticHits: [
        { path: '阅读/Zettelkasten 与卡片盒笔记法.md', score: 'Rank #1', reason: { en: 'Bottom-up knowledge graph via atomic cards', zh: '自底向上生长的原子卡片双链网络' } },
        { path: '阅读/技术阅读书单.md', score: 'Related', reason: { en: 'Linked reading notes & local-first references', zh: '双向链接《本地优先软件七大原则》与核心书目' } },
      ],
    },
  ] as SemanticProbe[],
  cards: [
    {
      kicker: { en: 'Runtime · Pure CPU & Smart Lease', zh: '推理策略 · 纯 CPU 与低内存协同' },
      title: { en: 'Zero GPU lock-in, coordinated with Gemma 4', zh: '不挑芯片驱动，与大模型协同防 OOM' },
      body: {
        en: 'Consolidating EmbeddingGemma 2 on Backend.CPU() avoids fragmented vendor NPU SDKs. LocalModelSession coordinates memory with Gemma 4 and unloads weights automatically on onTrimMemory.',
        zh: '统一收敛至 Backend.CPU() 避免多家 NPU 驱动碎片化与包体膨胀；LocalModelSession 在低内存设备上与 Gemma 4 互斥并响应 onTrimMemory 及时释放权重。',
      },
    },
    {
      kicker: { en: 'Storage · PassageVectorStore', zh: '隔离存储 · 独立向量库' },
      title: { en: 'Incremental WorkManager indexing', zh: 'WorkManager 增量构建与实时取消' },
      body: {
        en: 'Changed notes trigger background passage re-embedding with accurate queued, running, partial, and canceled states without touching Room databases.',
        zh: '变更笔记触发后台增量重算，精准上报排队、运行、部分失败与取消状态；独立于 Room 的向量表让后续切换模型互不污染。',
      },
    },
  ],
};

export const PRIVACY_COPY = {
  title: {
    en: 'We value your privacy. Your notes stay local and encrypted by hardware keystore.',
    zh: '笔记始终留在你的设备上，默认零字节外发至云端',
  },
  sub: {
    en: 'No account wall, no telemetry SDK, no server index. Markdown files, 768-dim vectors, and Gemma 4 run strictly locally—and optional R2/S3 or LLM keys stay AES-256-GCM encrypted in Android Keystore.',
    zh: '不设账号门槛、不接遥测 SDK。Markdown 原文、768 维向量与 Gemma 4 默认完全离线；即便可选启用 R2/S3 同步或云端大模型，所有密钥均经 Android Keystore 硬件加密。',
  },
  link: { en: 'Inspect the open-source code', zh: '查看开源代码与安全实现' },
  chips: [
    { label: { en: 'Plain .md', zh: '纯文本 .md' }, icon: 'i-file' },
    { label: { en: 'Offline AI', zh: '离线大模型' }, icon: 'i-cloud-off' },
    { label: { en: 'Keystore AES', zh: '硬件加密' }, icon: 'i-shield' },
  ],
};

export const FAQ_COPY = {
  title: { en: 'Want to learn more?', zh: '常见问题与答辩说明' },
  sub: {
    en: 'Verified architectural details for Looma v0.5.0 aligned with bilingual docs and Kotlin source.',
    zh: '以下说明均严格核对自 Looma v0.5.0 中英双语文档与 Android 源码实现。',
  },
  items: [
    {
      q: { en: 'Will Looma alter my existing Obsidian vault structure?', zh: 'Looma 会破坏我现有的 Obsidian 仓库结构吗？' },
      a: {
        en: 'No. Disk <code>.md</code> files remain the sole source of truth via <code>java.io.File</code>. Derived indexes stay inside app-private Room databases and trash moves into <code>.looma/trash/</code>. Single note limit is <code>2 MiB</code>, image <code>12 MiB</code>, filename <code>72</code> chars, and sync filter <code>100 MiB</code>.',
        zh: '不会。磁盘上的 <code>.md</code> 文件始终是唯一真源，支持子目录、YAML、<code>[[双链]]</code>、嵌套标签与 <code>![[图片.png|300]]</code>；派生索引存在私有数据库，软删除移入 <code>.looma/trash/</code>。源码上限：单篇笔记 <code>2 MiB</code>、插入图片 <code>12 MiB</code>、文件名 <code>72</code> 字符、同步过滤 <code>100 MiB</code>。',
      },
    },
    {
      q: { en: 'How is v0.5.0 Agent different from v0.3.0 Ask, and can it edit notes?', zh: 'v0.5.0 的 ADK 助手与早期 Ask 有何区别？会私自修改笔记吗？' },
      a: {
        en: 'v0.5.0 removes Firebase AI Logic and rebuilds on <strong>Google ADK 2.2.0</strong> uniting on-device Gemma 4 E2B/E4B (or imported <code>.litertlm</code>) with OpenAI/Anthropic/Gemini cloud APIs, Room vault-isolated history, sliding-window compaction, AppSearch memory, and <code>SkillToolset</code>. Tools are strictly <strong>read-only</strong>; files write only when you tap <strong>Save as note</strong>.',
        zh: 'v0.5.0 彻底移除 Firebase 依赖，基于 <strong>Google ADK 2.2.0</strong> 重建，统一承接端侧 Gemma 4（及本地 <code>.litertlm</code> 导入）与三大云端协议，并引入分库 Room 会话、滑动压缩、AppSearch 记忆与 <code>SkillToolset</code>（自定义 <code>SKILL.md</code> 须为无 BOM UTF-8）。工具集严格<strong>只读</strong>，唯有手动点击<strong>另存为笔记</strong>才会落盘。',
      },
    },
    {
      q: { en: 'How do Gemma 4 and EmbeddingGemma 2 avoid OOM on phones?', zh: '端侧同时运行大模型与向量模型会导致 OOM 吗？' },
      a: {
        en: 'On devices below 6 GB RAM, <code>LocalModelSession.leaseGeneration</code> pauses semantic indexing/search while Gemma 4 generates and falls back gracefully to keyword search. Idle engines unload automatically on backgrounding or <code>onTrimMemory</code>.',
        zh: '在低于 6 GB 内存的设备上，<code>LocalModelSession.leaseGeneration</code> 会在 Gemma 4 作答期间暂停向量推理，助手自动降级为关键词检索；退后台或收到 <code>onTrimMemory</code> 时及时卸载模型权重。',
      },
    },
    {
      q: { en: 'How does R2/S3 sync work with Obsidian Remotely Save and prevent overwrites?', zh: 'R2/S3 双向同步如何与 Obsidian 互通并防止冲突丢稿？' },
      a: {
        en: 'Match the same endpoint, bucket, prefix, and keys in Obsidian Remotely Save (unencrypted mode). First sync previews counts with <strong>0 deletions</strong>; concurrent edits create a timestamped <code>(conflicted copy)</code> beside the note; remote deletes move unchanged notes to <code>.looma/trash/</code>. Sync and S3 Image Bed can share one bucket via separate prefixes with separate Keystore AES-256-GCM keys.',
        zh: '在电脑端 Obsidian 安装 Remotely Save（关闭加密）并填同一存储桶与前缀即可互通。首次同步先预览且零删除；双端并发修改自动生成带时间戳的 <code>conflicted copy</code> 副本，远端删除则将本地未改笔记移入回收站。同步与 S3 图床可共用同一存储桶并分别硬件加密凭据。',
      },
    },
    {
      q: { en: 'What devices are supported and how do I build and run CI checks?', zh: '支持哪些设备？如何从源码构建并运行工程门禁？' },
      a: {
        en: 'Signed Release APKs target <code>arm64-v8a</code> Android 9.0–16 (API 28–37); build <code>devRelease</code> or <code>debug</code> for x86 emulators (the Windows client in this repo is paused). Build with JDK 25 and Android SDK 37 using <code>./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:verifyTypography :app:verifyFeatureBoundaries</code>.',
        zh: '正式版 Release APK 面向 <code>arm64-v8a</code> Android 9.0–16（API 28–37），x86 模拟器请编译 <code>devRelease</code> / <code>debug</code>（仓库内 Windows 客户端当前暂停开发）。源码构建需 JDK 25 与 Android SDK 37，支持一键执行单测、Lint、字体与依赖边界全套门禁。',
      },
    },
  ] as FaqItem[],
};

export const GET_COPY = {
  title: { en: 'Get Looma v0.5.0', zh: '获取与源码构建 · v0.5.0' },
  specs: {
    en: 'Signed Release APK · Android 9.0–16 (API 28–37) · arm64-v8a · 37.93 MiB · 398 Unit Tests',
    zh: 'V3 签名 Release APK · Android 9.0–16 · arm64-v8a · 37.93 MiB · 398 项单测全过',
  },
  btnPrimary: { en: 'Download Release APK', zh: '获取 Release APK' },
  btnSecondary: { en: 'View on GitHub', zh: '浏览 GitHub 源码' },
  buildCommand: 'cd android && ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:verifyTypography :app:verifyFeatureBoundaries',
  copyLabel: { en: 'Copy command', zh: '复制 CI 命令' },
  copiedLabel: { en: 'Copied!', zh: '已复制' },
};

export const FOOTER_COPY = {
  brandNote: { en: 'Looma · Weave your thoughts. · GPLv3', zh: 'Looma · Weave your thoughts. · GPLv3' },
  links: [
    { label: { en: 'Architecture', zh: '架构文档' }, href: `${DOCS_URL}/architecture.zh-CN.md`, external: true },
    { label: { en: 'Agent Guide', zh: '助手指南' }, href: `${DOCS_URL}/guides/agent.zh-CN.md`, external: true },
    { label: { en: 'Sync Guide', zh: '同步指南' }, href: `${DOCS_URL}/guides/sync.zh-CN.md`, external: true },
    { label: { en: 'GitHub', zh: 'GitHub' }, href: GITHUB_URL, external: true },
    { label: { en: 'Releases', zh: '发布页' }, href: RELEASES_URL, external: true },
  ],
};
