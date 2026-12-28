import { readFile, readdir, mkdir, rm, writeFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import path from 'node:path'

const docs = fileURLToPath(new URL('../', import.meta.url))
const repo = path.dirname(docs)
const output = path.join(docs, '.site-content')
const github = 'https://github.com/GaBoron/SPW-Hook-Helper/blob/main'

await rm(output, { recursive: true, force: true })
await mkdir(path.join(output, 'docs'), { recursive: true })

// Publish the repository Markdown itself, adjusting only links that point
// outside the generated site. The generated directory is never committed.
function adapt(text, source) {
  return text.replace(/\]\(([^)\s]+)\)/g, (match, link) => {
    if (/^(?:[a-z][a-z\d+.-]*:|#|\/)/i.test(link)) return match
    const [target, fragment] = link.split('#')
    const normalized = path.posix.normalize(path.posix.join(path.posix.dirname(source), target))
    const suffix = fragment ? '#' + fragment : ''
    if (normalized === 'README.md') return '](/' + suffix + ')'
    if (normalized === 'LICENSE' || normalized === 'NOTICE' || normalized.startsWith('src/')) {
      return '](' + github + '/' + normalized + suffix + ')'
    }
    return match
  })
}

await writeFile(path.join(output, 'index.md'), await readFile(path.join(docs, '.vitepress', 'home.md')))
for (const name of ['HOOKS.md', 'THIRD_PARTY_NOTICES.md']) {
  await writeFile(path.join(output, name), adapt(await readFile(path.join(repo, name), 'utf8'), name))
}
for (const entry of await readdir(docs, { withFileTypes: true })) {
  if (!entry.isFile() || !entry.name.endsWith('.md')) continue
  const source = 'docs/' + entry.name
  await writeFile(path.join(output, source), adapt(await readFile(path.join(docs, entry.name), 'utf8'), source))
}
