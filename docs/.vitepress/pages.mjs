const sourceSections = [
  {
    text: '开始使用',
    items: [
      { text: '接入指南', source: 'docs/getting-started.md' },
      { text: '第一次 Hook', source: 'docs/first-hook.md' },
    ],
  },
  {
    text: '按功能接入',
    items: [
      { text: '接口索引', source: 'HOOKS.md' },
      { text: '播放与媒体状态', source: 'docs/api-playback.md' },
      { text: '宿主命令与事件', source: 'docs/api-events.md' },
      { text: '队列与曲库', source: 'docs/api-library.md' },
      { text: '歌词与音频', source: 'docs/api-lyrics-audio.md' },
      { text: '导航与 Compose 界面', source: 'docs/api-navigation-ui.md' },
    ],
  },
  {
    text: '进阶',
    items: [
      { text: '定位原理与兼容性', source: 'docs/resolution.md' },
      { text: '缓存与批量扫描', source: 'docs/cache.md' },
      { text: '底层定位工具', source: 'docs/api-discovery.md' },
    ],
  },
  {
    text: '验证与维护',
    items: [
      { text: '常见问题', source: 'docs/troubleshooting.md' },
      { text: '开发与验证', source: 'docs/development.md' },
      { text: '第三方声明', source: 'THIRD_PARTY_NOTICES.md' },
    ],
  },
]

function routeFor(source) {
  return '/' + source.replace(/^docs\//, '').replace(/\.md$/, '')
}

export const sections = sourceSections.map(section => ({
  ...section,
  items: section.items.map(item => ({ ...item, link: routeFor(item.source) })),
}))

const sources = ['docs/index.md', ...sections.flatMap(section => section.items.map(item => item.source))]
export const rewrites = Object.fromEntries(
  sources.filter(source => source.startsWith('docs/')).map(source => [source, source.slice('docs/'.length)]),
)
