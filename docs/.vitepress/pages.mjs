const modules = [
  {
    text: 'Hook Helper',
    directory: 'hook-helper',
    sections: [
      {
        text: '开始使用',
        items: [
          { text: '概览', file: 'index.md' },
          { text: '接入指南', file: 'getting-started.md' },
          { text: '第一次 Hook', file: 'first-hook.md' },
        ],
      },
      {
        text: '按功能接入',
        items: [
          { text: '接口索引', file: 'HOOKS.md' },
          { text: '播放与媒体状态', file: 'api-playback.md' },
          { text: '宿主命令与事件', file: 'api-events.md' },
          { text: '队列与曲库', file: 'api-library.md' },
          { text: '歌词与音频', file: 'api-lyrics-audio.md' },
          { text: '导航与 Compose 界面', file: 'api-navigation-ui.md' },
        ],
      },
      {
        text: '进阶',
        items: [
          { text: '定位原理与兼容性', file: 'resolution.md' },
          { text: '缓存与批量扫描', file: 'cache.md' },
          { text: '底层定位工具', file: 'api-discovery.md' },
        ],
      },
      {
        text: '验证与维护',
        items: [
          { text: '常见问题', file: 'troubleshooting.md' },
          { text: '开发与验证', file: 'development.md' },
        ],
      },
    ],
  },
  {
    text: 'Hot Reload',
    directory: 'hot-reload',
    sections: [
      {
        text: '开始使用',
        items: [
          { text: '概览', file: 'index.md' },
          { text: '安装与配置', file: 'getting-started.md' },
          { text: '日常开发', file: 'usage.md' },
        ],
      },
      {
        text: '原理与维护',
        items: [
          { text: '更新原理与边界', file: 'lifecycle.md' },
          { text: '故障排查', file: 'troubleshooting.md' },
        ],
      },
    ],
  },
]

function routeFor(source) {
  return '/' + source.replace(/^docs\//, '').replace(/(^|\/)index\.md$/, '$1').replace(/\.md$/, '')
}

function page(text, source) {
  return { text, source, link: routeFor(source) }
}

const moduleGroups = modules.map(module => ({
  text: module.text,
  directory: module.directory,
  sections: module.sections.map(section => ({
    text: section.text,
    items: section.items.map(item => page(item.text, 'docs/' + module.directory + '/' + item.file)),
  })),
}))

const project = {
  text: 'ModKit 项目',
  items: [
    page('项目开发', 'docs/development.md'),
    page('第三方声明', 'THIRD_PARTY_NOTICES.md'),
  ],
}

export const sidebar = [
  ...moduleGroups.map(module => ({ text: module.text, items: module.sections })),
  project,
]

export const sections = [
  ...moduleGroups.flatMap(module => module.sections.map(section => ({
    ...section,
    text: module.text + ' · ' + section.text,
  }))),
  project,
]

const sources = ['docs/index.md', ...sections.flatMap(section => section.items.map(item => item.source))]
export const rewrites = Object.fromEntries(
  sources.filter(source => source.startsWith('docs/')).map(source => [source, source.slice('docs/'.length)]),
)

// Keep routes published before the documentation was grouped by module.
const formerHelperPages = [
  'getting-started', 'first-hook', 'HOOKS', 'api-playback', 'api-events',
  'api-library', 'api-lyrics-audio', 'api-navigation-ui', 'resolution',
  'cache', 'api-discovery', 'troubleshooting',
]
export const legacyRoutes = Object.fromEntries(formerHelperPages.flatMap(name => [
  [name + '.md', 'hook-helper/' + name + '.md'],
  ['docs/' + name + '.md', 'hook-helper/' + name + '.md'],
]))
