import { useCallback, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import {
  Button,
  Collapse,
  Drawer,
  Empty,
  InputNumber,
  Modal,
  Popconfirm,
  Space,
  Spin,
  Tag,
  Tooltip,
  Typography,
  message,
} from 'antd'
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  ForkOutlined,
  LoadingOutlined,
  RedoOutlined,
  ReloadOutlined,
  ToolOutlined,
} from '@ant-design/icons'
import { fetchTrace, replayTurn, forkSession } from '../../services/chat'
import type { TraceEvent, TraceToolCallRecord, TurnReplayResult } from '../../services/chat.data'
import { formatToolName } from './trace-utils'

const { Paragraph, Text } = Typography

/** 事件类型 -> 标签颜色（与 Harness 事件流语义对应） */
const EVENT_META: Record<string, { color: string; label: string }> = {
  turn_started: { color: 'blue', label: 'Turn 开始' },
  message_user: { color: 'cyan', label: '用户消息' },
  rag_retrieval: { color: 'purple', label: 'RAG 检索' },
  tool_call: { color: 'orange', label: '工具调用' },
  tool_result: { color: 'geekblue', label: '工具结果' },
  assistant_message: { color: 'green', label: 'AI 回复' },
  turn_finished: { color: 'default', label: 'Turn 结束' },
  history_compaction: { color: 'gold', label: '历史压缩' },
}

/** 单条工具调用链节点的状态图标 */
function traceToolStatusIcon(status?: string): ReactNode {
  if (status === 'success') return <CheckCircleOutlined style={{ color: '#52c41a' }} />
  if (status === 'error') return <CloseCircleOutlined style={{ color: '#ff4d4f' }} />
  return <LoadingOutlined />
}

/** 渲染 assistant_message 事件内嵌的工具调用链（多模态事件流） */
function TraceToolChain({ records }: { records: TraceToolCallRecord[] }) {
  if (!records || records.length === 0) return null
  return (
    <div className="trace-tool-chain">
      <Text type="secondary" className="trace-tool-chain-title">
        <ToolOutlined /> 工具调用链（{records.length}）
      </Text>
      <div className="trace-tool-chain-list">
        {records.map((r, idx) => (
          <Tooltip
            key={idx}
            placement="topLeft"
            title={
              <div className="tool-tip-content">
                {r.result ? `结果: ${r.result}` : r.args ? `入参: ${r.args}` : '无详情'}
              </div>
            }
          >
            <span className={`trace-tool-chip ${r.status ?? ''}`}>
              {traceToolStatusIcon(r.status)}
              <span className="trace-tool-chip-name">{formatToolName(r.name ?? '')}</span>
              {r.durationMs != null && <span className="trace-tool-chip-ms">{r.durationMs}ms</span>}
            </span>
          </Tooltip>
        ))}
      </div>
    </div>
  )
}

/** 渲染单条事件的 payload 摘要（折叠展开 JSON） */
function EventPayload({ event }: { event: TraceEvent }) {
  const payload = event.eventPayload
  if (!payload || Object.keys(payload).length === 0) return null
  return (
    <Paragraph
      className="trace-payload"
      ellipsis={{ rows: 2, expandable: true, symbol: '展开' }}
    >
      <pre className="trace-payload-json">{JSON.stringify(payload, null, 2)}</pre>
    </Paragraph>
  )
}

interface ChatDebugPanelProps {
  open: boolean
  onClose: () => void
  sessionId: string | null
  /** 分叉成功后回调，父组件把新会话加入列表并切换 */
  onForked: (newSessionId: string) => void
}

interface TurnGroup {
  turnId: string
  events: TraceEvent[]
}

/**
 * 事件轨迹调试面板（P0-3 可视化）。
 *
 * 三大能力：
 * 1. 轨迹查看：按 turn 分组展示会话全量事件流，assistant_message 内嵌工具调用链
 * 2. 回放对比：按 turnId 重放，展示新旧回答差异
 * 3. 分叉操作：从当前会话复制最新 N 条历史生成新会话
 */
function ChatDebugPanel({ open, onClose, sessionId, onForked }: ChatDebugPanelProps) {
  const [events, setEvents] = useState<TraceEvent[]>([])
  const [loading, setLoading] = useState(false)
  const [replaying, setReplaying] = useState(false)
  const [replayResult, setReplayResult] = useState<TurnReplayResult | null>(null)
  const [forkCount, setForkCount] = useState(10)

  const loadTrace = useCallback(async () => {
    if (!sessionId) return
    setLoading(true)
    try {
      const list = await fetchTrace(sessionId, 200)
      setEvents(list)
    } catch (e) {
      message.error(e instanceof Error ? e.message : '加载事件轨迹失败')
    } finally {
      setLoading(false)
    }
  }, [sessionId])

  useEffect(() => {
    if (open && sessionId) {
      loadTrace()
    }
  }, [open, sessionId, loadTrace])

  // 按 turnId 分组（保持事件先后顺序）
  const turns = useMemo<TurnGroup[]>(() => {
    const map = new Map<string, TraceEvent[]>()
    for (const ev of events) {
      const list = map.get(ev.turnId)
      if (list) {
        list.push(ev)
      } else {
        map.set(ev.turnId, [ev])
      }
    }
    return Array.from(map.entries()).map(([turnId, list]) => ({ turnId, events: list }))
  }, [events])

  const handleReplay = async (turnId: string) => {
    setReplaying(true)
    setReplayResult(null)
    try {
      const result = await replayTurn(turnId)
      setReplayResult(result)
    } catch (e) {
      message.error(e instanceof Error ? e.message : '回放失败')
    } finally {
      setReplaying(false)
    }
  }

  const handleFork = async () => {
    if (!sessionId) return
    try {
      const result = await forkSession(sessionId, forkCount)
      message.success(`分叉成功，已复制 ${result.forkedCount} 条历史`)
      onForked(result.targetSessionId)
      onClose()
    } catch (e) {
      message.error(e instanceof Error ? e.message : '分叉失败')
    }
  }

  const renderTurnHeader = (group: TurnGroup, index: number) => {
    const userMsg = group.events.find((e) => e.eventType === 'message_user')
    const preview = (userMsg?.eventPayload?.message as string) ?? group.turnId
    const short = preview.length > 24 ? `${preview.slice(0, 24)}…` : preview
    const toolCount = group.events.filter((e) => e.eventType === 'tool_call').length
    return (
      <Space size={8} wrap>
        <Text strong>Turn {index + 1}</Text>
        <Text type="secondary" className="trace-turn-preview">{short}</Text>
        {toolCount > 0 && <Tag color="orange">{toolCount} 次工具</Tag>}
      </Space>
    )
  }

  return (
    <Drawer
      title={
        <Space size={12}>
          <span>事件轨迹调试</span>
          <Text type="secondary" style={{ fontSize: 12 }}>
            {sessionId ? `${turns.length} turns / ${events.length} events` : ''}
          </Text>
        </Space>
      }
      placement="right"
      open={open}
      onClose={onClose}
      // 侧边抽屉宽度全局固定为 400，与历史对话抽屉保持一致
      width={400}
      className="chat-trace-drawer"
      rootClassName="chat-trace-drawer-root"
      extra={
        <Space>
          <Popconfirm
            title="会话分叉"
            description={
              <div style={{ marginTop: 8 }}>
                <div style={{ marginBottom: 8 }}>保留最新 N 条历史：</div>
                <InputNumber
                  min={1}
                  max={100}
                  value={forkCount}
                  onChange={(v) => setForkCount(v ?? 10)}
                />
              </div>
            }
            onConfirm={handleFork}
            okText="分叉"
            cancelText="取消"
          >
            <Button size="small" icon={<ForkOutlined />}>分叉会话</Button>
          </Popconfirm>
          <Button
            size="small"
            icon={<ReloadOutlined />}
            onClick={loadTrace}
            loading={loading}
          >
            刷新
          </Button>
        </Space>
      }
    >
      {loading && events.length === 0 ? (
        <div className="trace-loading">
          <Spin indicator={<LoadingOutlined style={{ fontSize: 28 }} spin />} />
          <Paragraph type="secondary" style={{ marginTop: 12 }}>加载事件轨迹...</Paragraph>
        </div>
      ) : turns.length === 0 ? (
        <Empty description="当前会话暂无事件轨迹" image={Empty.PRESENTED_IMAGE_SIMPLE} />
      ) : (
        <Collapse
          className="trace-turns"
          items={turns.map((group, idx) => ({
            key: group.turnId,
            label: renderTurnHeader(group, idx),
            extra: (
              <Button
                size="small"
                type="text"
                icon={<RedoOutlined />}
                loading={replaying && replayResult === null}
                onClick={(e) => {
                  e.stopPropagation()
                  handleReplay(group.turnId)
                }}
              >
                回放
              </Button>
            ),
            children: (
              <div className="trace-turn-body">
                {group.events.map((ev) => {
                  const meta = EVENT_META[ev.eventType] ?? { color: 'default', label: ev.eventType }
                  // assistant_message 事件的 payload 内嵌 toolCallRecords，单独渲染调用链
                  const toolRecords = ev.eventType === 'assistant_message'
                    ? (ev.eventPayload?.toolCallRecords as TraceToolCallRecord[] | undefined)
                    : undefined
                  return (
                    <div key={ev.id} className="trace-event">
                      <div className="trace-event-head">
                        <Tag color={meta.color} bordered={false}>{meta.label}</Tag>
                        {ev.createdAt && (
                          <Text type="secondary" style={{ fontSize: 11 }}>
                            {ev.createdAt.replace('T', ' ').slice(0, 19)}
                          </Text>
                        )}
                      </div>
                      {toolRecords && <TraceToolChain records={toolRecords} />}
                      <EventPayload event={ev} />
                    </div>
                  )
                })}
              </div>
            ),
          }))}
        />
      )}

      {/* 回放对比弹窗 */}
      <Modal
        title={`回放对比${replayResult ? ` · ${replayResult.identical ? '输出一致' : '输出存在差异'}` : ''}`}
        open={replayResult !== null || replaying}
        onCancel={() => {
          setReplayResult(null)
        }}
        footer={[
          <Button key="close" onClick={() => setReplayResult(null)}>关闭</Button>,
        ]}
        width={680}
      >
        {replaying && !replayResult ? (
          <div className="trace-loading">
            <Spin indicator={<LoadingOutlined style={{ fontSize: 24 }} spin />} />
            <Paragraph type="secondary" style={{ marginTop: 12 }}>
              正在重放，会真实调用一次模型，请稍候...
            </Paragraph>
          </div>
        ) : replayResult ? (
          <div className="trace-replay-body">
            <div className="trace-replay-row">
              <Tag color={replayResult.identical ? 'success' : 'warning'} bordered={false}>
                {replayResult.identical ? '新旧回答一致' : '新旧回答不一致'}
              </Tag>
              {replayResult.latencyMs != null && (
                <Text type="secondary">耗时 {replayResult.latencyMs}ms</Text>
              )}
              {replayResult.presetUsed && (
                <Text type="secondary">preset: {replayResult.presetUsed}</Text>
              )}
            </div>
            {replayResult.diffSummary && (
              <Paragraph className="trace-replay-diff" type="secondary">
                {replayResult.diffSummary}
              </Paragraph>
            )}
            <div className="trace-replay-block">
              <Text strong>原回答</Text>
              <Paragraph className="trace-replay-text">
                {replayResult.originalAnswer || '（空）'}
              </Paragraph>
            </div>
            <div className="trace-replay-block">
              <Text strong>重放回答</Text>
              <Paragraph className="trace-replay-text">
                {replayResult.replayedAnswer || '（空）'}
              </Paragraph>
            </div>
          </div>
        ) : null}
      </Modal>
    </Drawer>
  )
}

export default ChatDebugPanel
