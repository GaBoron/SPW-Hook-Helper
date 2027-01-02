import { defineConfig } from 'vitepress'
import { withMermaid } from 'vitepress-plugin-mermaid'
import { fileURLToPath } from 'node:url'
import { sidebar, rewrites, legacyRoutes } from './pages.mjs'
import { writeRouteRedirects } from './redirects.mjs'
import { machineDocsDevPlugin, writeMachineDocs } from './llms.mjs'

const repo = 'https://github.com/GaBoron/SPW-ModKit'
const base = '/SPW-ModKit/'

export default withMermaid(defineConfig({
  lang: 'zh-CN',
  title: 'SPW ModKit',
  description: '面向 Salt Player for Windows 插件开发者的工具集',
  base,
  srcDir: '..',
  srcExclude: ['HOOKS.md', 'README.md', '**/README.md', 'docs/.vitepress/**', 'docs/.site-content/**', '**/build/**', '**/src/**', '**/test/**', '.gradle/**', 'gradle/**'],
  rewrites,
  vite: {
    publicDir: fileURLToPath(new URL('../public', import.meta.url)),
    plugins: [machineDocsDevPlugin()],
    resolve: {
      alias: [
        { find: /^vue\/server-renderer$/, replacement: fileURLToPath(import.meta.resolve('vue/server-renderer')) },
        { find: /^vue$/, replacement: fileURLToPath(import.meta.resolve('vue/dist/vue.runtime.esm-bundler.js')) },
      ],
    },
  },
  async buildEnd(config) {
    await writeMachineDocs(config.outDir)
    await writeRouteRedirects(config.outDir, base, { ...rewrites, ...legacyRoutes })
  },
  cleanUrls: true,
  lastUpdated: false,
  head: [
    ['link', { rel: 'icon', type: 'image/svg+xml', href: base + 'assets/spw-hook-helper-logo.svg' }],
    ['meta', { name: 'theme-color', content: '#526aca' }],
  ],
  markdown: { lineNumbers: true },
  themeConfig: {
    nav: [
      { text: 'Hook Helper', link: '/hook-helper/' },
      { text: 'Hot Reload', link: '/hot-reload/' },
      { text: '项目开发', link: '/development' },
      { text: '发行版本', link: repo + '/releases' },
    ],
    sidebar,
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
