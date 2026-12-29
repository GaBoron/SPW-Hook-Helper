import { mkdir, writeFile } from 'node:fs/promises'
import path from 'node:path'

// Generate aliases from the same route map, without adding duplicate Markdown pages.
export async function writeRouteRedirects(outDir, base, rewrites) {
  for (const [source, destination] of Object.entries(rewrites)) {
    const output = path.join(outDir, source.replace(/\.md$/, '.html'))
    const target = base + destination.replace(/(^|\/)index\.md$/, '$1').replace(/\.md$/, '')
    await mkdir(path.dirname(output), { recursive: true })
    await writeFile(output, `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<link rel="canonical" href="${target}">
<meta http-equiv="refresh" content="0;url=${target}">
<script>location.replace(${JSON.stringify(target)} + location.search + location.hash)</script>
</head><body><a href="${target}">前往新地址</a></body></html>
`)
  }
}
