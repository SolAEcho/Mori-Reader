// 由 design/tokens.json 生成 CSS 与 Kotlin 两份颜色，避免两边各写一份。
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../..')
const tokens = JSON.parse(readFileSync(resolve(root, 'design/tokens.json'), 'utf8'))
const kebab = (s) => s.replace(/[A-Z]/g, (c) => '-' + c.toLowerCase())
const note = '由 design/tokens.json 生成，请勿手改。'

const css = Object.entries(tokens)
  .map(([theme, colors]) => {
    const vars = Object.entries(colors).map(([k, v]) => `  --${kebab(k)}: ${v};`)
    return `[data-theme='${theme}'] {\n  color-scheme: ${theme === 'dark' ? 'dark' : 'light'};\n${vars.join('\n')}\n}`
  })
  .join('\n\n')
writeFileSync(resolve(root, 'reader-web/src/tokens.css'), `/* ${note} */\n${css}\n`)

const names = Object.keys(Object.values(tokens)[0])
const kt = Object.entries(tokens)
  .map(([theme, colors]) => {
    const args = names.map((n) => `    ${n} = Color(0xFF${colors[n].slice(1)}),`)
    return `val ${theme[0].toUpperCase() + theme.slice(1)}Colors = MoriColors(\n${args.join('\n')}\n)`
  })
  .join('\n\n')
const out = resolve(root, 'app/src/main/java/com/mori/reader/ui/theme/Tokens.kt')
mkdirSync(dirname(out), { recursive: true })
writeFileSync(
  out,
  `// ${note}\npackage com.mori.reader.ui.theme\n\nimport androidx.compose.runtime.Immutable\nimport androidx.compose.ui.graphics.Color\n\n@Immutable\ndata class MoriColors(\n${names.map((n) => `    val ${n}: Color,`).join('\n')}\n)\n\n${kt}\n`,
)
