import { useState } from 'react'
import {
  BulbOutlined,
  DownOutlined,
  UpOutlined,
} from '@ant-design/icons'

interface ThinkingBlockProps {
  /** 思考过程原始文本（<thinking> 包裹的内容） */
  content: string
}

/**
 * AI 思考过程折叠块。
 *
 * 后端约束模型把"思考独白"写入 <thinking>...</thinking> 标记；前端识别后用本组件
 * 展示为可折叠块——默认收起，只显示一行摘要（与工具调用链 ToolCallChain 的交互一致），
 * 用户点击可展开查看完整思考过程，正文只留有结论。
 */
export function ThinkingBlock({ content }: ThinkingBlockProps) {
  const [expanded, setExpanded] = useState(false)

  return (
    <div className={`thinking-block ${expanded ? 'expanded' : ''}`}>
      <button
        type="button"
        className="thinking-block-header"
        onClick={() => setExpanded((v) => !v)}
      >
        <BulbOutlined className="thinking-block-icon" />
        <span className="thinking-block-title">
          {expanded ? '思考过程' : '已展示思考过程，点击展开'}
        </span>
        <span className={`thinking-block-arrow ${expanded ? 'open' : ''}`}>
          {expanded ? <UpOutlined /> : <DownOutlined />}
        </span>
      </button>
      {expanded && (
        <div className="thinking-block-body">
          <pre className="thinking-block-pre">{content}</pre>
        </div>
      )}
    </div>
  )
}

export default ThinkingBlock