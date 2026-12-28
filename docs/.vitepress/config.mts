import { defineConfig } from 'vitepress'
import { withMermaid } from 'vitepress-plugin-mermaid'

const repo = 'https://github.com/GaBoron/SPW-Hook-Helper'

export default withMermaid(defineConfig({
  lang: 'zh-CN',
  title: 'SPW Hook Helper',
  description: 'SPW 宿主点位解析、校验与缓存的开发者文档',
  base: '/SPW-Hook-Helper/',
  srcDir: '.site-content',
  cleanUrls: false,
  lastUpdated: false,
  head: [
    ['meta', { name: 'theme-color', content: '#526aca' }],
  ],
  markdown: { lineNumbers: true },
  themeConfig: {
    nav: [
      { text: '指南', link: '/docs/getting-started' },
      { text: 'API 参考', link: '/HOOKS' },
      { text: '发行版本', link: repo + '/releases' },
    ],
    sidebar: [
      {
        text: '入门',
        items: [
          { text: '接入指南', link: '/docs/getting-started' },
          { text: '第一次 Hook', link: '/docs/first-hook' },
          { text: '定位原理与兼容性', link: '/docs/resolution' },
          { text: '缓存与批量扫描', link: '/docs/cache' },
        ],
      },
      {
        text: 'API 参考',
        items: [
          { text: '接口索引', link: '/HOOKS' },
          { text: '播放与媒体状态', link: '/docs/api-playback' },
          { text: '队列与曲库', link: '/docs/api-library' },
          { text: '歌词与音频', link: '/docs/api-lyrics-audio' },
          { text: '导航与 Compose 界面', link: '/docs/api-navigation-ui' },
        ],
      },
      {
        text: '维护',
        items: [
          { text: '开发与验证', link: '/docs/development' },
          { text: '常见问题', link: '/docs/troubleshooting' },
          { text: '第三方声明', link: '/THIRD_PARTY_NOTICES' },
        ],
      },
    ],
    outline: { level: [2, 3], label: '本页目录' },
    search: {
      provider: 'local',
      options: {
        detailedView: true,
        miniSearch: {
          options: {
            // Match Chinese phrases inside continuous prose, not just at word starts.
            tokenize(text: string, fieldName?: string) {
              const tokens: string[] = []
              for (const word of text.match(/\p{Script=Han}+|[a-zA-Z0-9_]+/gu) ?? []) {
                if (/^\p{Script=Han}/u.test(word)) {
                  const chars = Array.from(word)
                  if (fieldName || chars.length === 1) tokens.push(...chars)
                  for (let i = 0; i + 1 < chars.length; i++) {
                    tokens.push(chars[i] + chars[i + 1])
                  }
                } else {
                  tokens.push(word)
                  if (fieldName) {
                    tokens.push(...word.split(/_|(?<=[a-z0-9])(?=[A-Z])/).filter(part => part && part !== word))
                  }
                }
              }
              return tokens
            },
          },
          searchOptions: { combineWith: 'AND', fuzzy: 0, prefix: true },
        },
        locales: {
          root: {
            translations: {
              button: { buttonText: '搜索文档', buttonAriaLabel: '搜索文档' },
              modal: {
                noResultsText: '未找到结果',
                resetButtonTitle: '清除查询',
                footer: { selectText: '选择', navigateText: '切换', closeText: '关闭' },
              },
            },
          },
        },
      },
    },
    socialLinks: [{ icon: 'github', link: repo }],
    docFooter: { prev: '上一篇', next: '下一篇' },
    darkModeSwitchLabel: '外观',
    sidebarMenuLabel: '文档菜单',
    returnToTopLabel: '返回顶部',
    footer: { message: 'GNU GPL v3.0 only', copyright: 'Copyright © 2026 GaBoron' },
  },
  mermaid: { securityLevel: 'strict' },
}))
