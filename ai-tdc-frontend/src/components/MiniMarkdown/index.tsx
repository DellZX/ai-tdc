import { type ReactNode } from 'react'
import './MiniMarkdown.css'

interface MiniMarkdownProps {
  source: string
}

/**
 * 轻量级 Markdown 渲染组件。
 *
 * 仅覆盖本项目 dashboard / skills 页面用到的语法子集:
 *  - 代码块 ``` fenced code ```
 *  - 标题 # / ## / ###
 *  - 引用 >
 *  - 无序列表 - item
 *  - 有序列表 1. item
 *  - 行内代码 `code`
 *  - 加粗 **text**
 *
 * 不引入 react-markdown 等完整解析器,以保持包体积与样式可控。
 */
export function MiniMarkdown({ source }: MiniMarkdownProps) {
  const lines = source.split('\n')
  const blocks: ReactNode[] = []
  let i = 0
  let key = 0

  while (i < lines.length) {
    const line = lines[i]

    // 围栏代码块:``` ... ```
    if (line.trim().startsWith('```')) {
      const codeLines: string[] = []
      i++
      while (i < lines.length && !lines[i].trim().startsWith('```')) {
        codeLines.push(lines[i])
        i++
      }
      i++
      blocks.push(
        <pre className="md-code-block" key={key++}>
          <code>{codeLines.join('\n')}</code>
        </pre>,
      )
      continue
    }

    // 空行:跳过(列表/段落之间靠空行分隔已在循环中天然处理)
    if (line.trim() === '') {
      i++
      continue
    }

    // 一级标题
    if (line.startsWith('# ')) {
      blocks.push(
        <h3 className="md-h1" key={key++}>
          {renderInline(line.slice(2))}
        </h3>,
      )
      i++
      continue
    }

    // 二级标题
    if (line.startsWith('## ')) {
      blocks.push(
        <h4 className="md-h2" key={key++}>
          {renderInline(line.slice(3))}
        </h4>,
      )
      i++
      continue
    }

    // 三级标题:复用 h2 样式,字号略小
    if (line.startsWith('### ')) {
      blocks.push(
        <h5 className="md-h2" key={key++} style={{ fontSize: 13 }}>
          {renderInline(line.slice(4))}
        </h5>,
      )
      i++
      continue
    }

    // 引用
    if (line.startsWith('> ')) {
      blocks.push(
        <blockquote className="md-quote" key={key++}>
          {renderInline(line.slice(2))}
        </blockquote>,
      )
      i++
      continue
    }

    // 无序列表
    if (line.startsWith('- ') || line.startsWith('* ')) {
      const items: ReactNode[] = []
      while (i < lines.length && (lines[i].startsWith('- ') || lines[i].startsWith('* '))) {
        items.push(<li key={items.length}>{renderInline(lines[i].slice(2))}</li>)
        i++
      }
      blocks.push(<ul className="md-ul" key={key++}>{items}</ul>)
      continue
    }

    // 有序列表
    const orderedMatch = line.match(/^(\d+)\.\s(.*)/)
    if (orderedMatch) {
      const items: ReactNode[] = []
      while (i < lines.length) {
        const m = lines[i].match(/^(\d+)\.\s(.*)/)
        if (!m) break
        items.push(<li key={items.length}>{renderInline(m[2])}</li>)
        i++
      }
      blocks.push(<ol className="md-ol" key={key++}>{items}</ol>)
      continue
    }

    // 普通段落
    blocks.push(
      <p className="md-p" key={key++}>
        {renderInline(line)}
      </p>,
    )
    i++
  }

  return <div className="md-body">{blocks}</div>
}

/**
 * 行内 Markdown 渲染:仅处理 `code` 和 **bold** 两种语法。
 * 其余文本按字面输出。
 */
function renderInline(text: string): ReactNode[] {
  const nodes: ReactNode[] = []
  const regex = /(\*\*[^*]+\*\*|`[^`]+`)/g
  let lastIndex = 0
  let match: RegExpExecArray | null
  let key = 0
  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      nodes.push(text.slice(lastIndex, match.index))
    }
    const token = match[0]
    if (token.startsWith('**')) {
      nodes.push(<strong key={key++}>{token.slice(2, -2)}</strong>)
    } else if (token.startsWith('`')) {
      nodes.push(<code className="md-inline-code" key={key++}>{token.slice(1, -1)}</code>)
    }
    lastIndex = match.index + token.length
  }
  if (lastIndex < text.length) {
    nodes.push(text.slice(lastIndex))
  }
  return nodes
}

export default MiniMarkdown
