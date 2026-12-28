import { readFile, writeFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import path from 'node:path'
import { sections } from './pages.mjs'

const repo = fileURLToPath(new URL('../../', import.meta.url))
const github = 'https://github.com/GaBoron/SPW-Hook-Helper/blob/main'
const raw = 'https://raw.githubusercontent.com/GaBoron/SPW-Hook-Helper/main'
const live = 'https://gaboron.github.io/SPW-Hook-Helper'

// Generate plain-text exports in the same order as the VitePress sidebar.
// The Markdown pages themselves are rendered directly by VitePress.
async function documents() {
  const overview = [
    '# SPW Hook Helper',
    '',
    '> JVM Hook 辅助库：面向 Salt Player for Windows 插件开发，集中维护宿主内部接口的定位、校验与缓存。先阅读接入指南和第一次 Hook，再按需求选择专题接口。',
    '',
    '- [完整纯文本文档](' + live + '/llms-full.txt)',
    '- [在线文档站](' + live + '/)',
    '- [源代码仓库](https://github.com/GaBoron/SPW-Hook-Helper)',
    '',
  ]
  const full = [
    '# SPW Hook Helper 完整开发文档',
    '',
    '以下按文档站阅读顺序汇总；文档由仓库中的 VitePress Markdown 原文生成。',
    '',
  ]
  for (const section of sections) {
    overview.push('## ' + section.text, '')
    for (const item of section.items) {
      const source = item.link.slice(1) + '.md'
      overview.push('- [' + item.text + '](' + raw + '/' + source + ')')
      const markdown = await readFile(path.join(repo, source), 'utf8')
      // Resolve relative links for readers of the combined text file.
      const content = markdown.trim().replace(/\]\(([^)\s]+)\)/g, (match, link) => {
        if (/^[a-z][a-z\d+.-]*:/i.test(link)) return match
        if (link.startsWith('/')) return '](' + live + link + ')'
        return '](' + new URL(link, github + '/' + source).href + ')'
      })
      full.push('---\n\n来源：' + github + '/' + source + '\n\n' + content)
    }
    overview.push('')
  }
  return {
    'llms.txt': overview.join('\n') + '\n',
    'llms-full.txt': full.join('\n\n') + '\n',
  }
}

export async function writeMachineDocs(outDir) {
  for (const [name, body] of Object.entries(await documents())) {
    await writeFile(path.join(outDir, name), body)
  }
}

export function machineDocsDevPlugin() {
  return {
    name: 'helper-docs-text',
    configureServer(server) {
      server.middlewares.use(async (req, res, next) => {
        const name = req.url?.split('?')[0].split('/').at(-1)
        if (name !== 'llms.txt' && name !== 'llms-full.txt') return next()
        try {
          const data = await documents()
          res.setHeader('Content-Type', 'text/plain; charset=utf-8')
          res.end(data[name])
        } catch (error) {
          next(error)
        }
      })
    },
  }
}
