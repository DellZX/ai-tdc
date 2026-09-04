import { useCallback, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import {
  ReactFlow,
  Background,
  Controls,
  MarkerType,
  Handle,
  Position,
  type Edge,
  type Node,
  type NodeProps,
} from '@xyflow/react'
import '@xyflow/react/dist/style.css'
import { Alert, Button, Input, Select, Space, Tag, Typography, Empty } from 'antd'
import {
  AudioOutlined,
  CheckCircleOutlined,
  CloseCircleOutlined,
  EditOutlined,
  LoadingOutlined,
  PlayCircleOutlined,
  SoundOutlined,
  SyncOutlined,
} from '@ant-design/icons'
import {
  createMusicWorkflowRun,
  getMusicWorkflowDefinition,
  runMusicWorkflow,
  stepMusicWorkflow,
} from '../../services/musicWorkflow'
import type {
  WorkflowDefinition,
  WorkflowRunSnapshot,
} from '../../services/musicWorkflow.data'
import './ai-music.css'
import './ai-music-flow.css'

const { Text, Title } = Typography

/** 生成运行 id（与聊天会话一致，使用 UUID） */
function genRunId(): string {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID()
  }
  return `run-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

/** 各节点类型的基础信息：图标 + 主题色 */
const NODE_META: Record<string, { icon: ReactNode; color: string }> = {
  input: { icon: <PlayCircleOutlined />, color: '#1677ff' },
  'llm-lyrics': { icon: <EditOutlined />, color: '#52c41a' },
  'generate-music': { icon: <AudioOutlined />, color: '#722ed1' },
  'poll-status': { icon: <SyncOutlined />, color: '#fa8c16' },
  output: { icon: <SoundOutlined />, color: '#eb2f96' },
}

type NodeStatus = 'idle' | 'running' | 'success' | 'error'

/** React Flow 自定义节点：显示节点名称与执行状态 */
function FlowNodeCard({ data }: NodeProps) {
  const meta = NODE_META[data.type as string] ?? { icon: <AudioOutlined />, color: '#1677ff' }
  const status = (data.status || 'idle') as NodeStatus
  const cls = `ai-flow-node ai-flow-node--${status}`
  return (
    <div className={cls} style={{ borderColor: meta.color }}>
      <Handle type="target" position={Position.Left} className="ai-flow-handle" />
      <div className="ai-flow-node-icon" style={{ color: meta.color }}>
        {status === 'running' ? <LoadingOutlined spin /> : meta.icon}
      </div>
      <div className="ai-flow-node-label">{data.label as string}</div>
      <div className="ai-flow-node-status">
        {status === 'success' && <CheckCircleOutlined style={{ color: '#52c41a' }} />}
        {status === 'error' && <CloseCircleOutlined style={{ color: '#ff4d4f' }} />}
        {status === 'running' && <Text type="secondary" style={{ fontSize: 12 }}>执行中</Text>}
        {status === 'idle' && <Text type="secondary" style={{ fontSize: 12 }}>待执行</Text>}
      </div>
      <Handle type="source" position={Position.Right} className="ai-flow-handle" />
    </div>
  )
}

const nodeTypes = { flowNode: FlowNodeCard }

/** 统计某节点数量 */
function nodeStatusOf(nodeId: string, snapshot: WorkflowRunSnapshot | null, currentNodeId?: string): NodeStatus {
  if (!snapshot) return 'idle'
  const log = snapshot.logs?.find((l) => l.nodeId === nodeId)
  if (log) {
    return log.error ? 'error' : 'success'
  }
  if (nodeId === currentNodeId) {
    return 'running'
  }
  return 'idle'
}

function AiMusicPage() {
  const [definition, setDefinition] = useState<WorkflowDefinition | null>(null)
  const [runId, setRunId] = useState<string>(() => genRunId())
  const [prompt, setPrompt] = useState('')
  const [style, setStyle] = useState('pop')
  const [mode, setMode] = useState<'auto' | 'custom'>('auto')
  const [lyrics, setLyrics] = useState('')
  const [snapshot, setSnapshot] = useState<WorkflowRunSnapshot | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    getMusicWorkflowDefinition()
      .then((def) => setDefinition(def))
      .catch((e: Error) => setError(e.message))
  }, [])

  /** 定义 → React Flow 节点（按顺序横向排布） */
  const flowNodes: Node[] = useMemo(() => {
    if (!definition) return []
    return definition.nodes.map((n, i) => {
      const status = nodeStatusOf(n.id, snapshot, snapshot?.currentNodeId)
      return {
        id: n.id,
        type: 'flowNode',
        position: { x: i * 210, y: 0 },
        data: { label: n.label, type: n.type, status },
      }
    })
  }, [definition, snapshot])

  const flowEdges: Edge[] = useMemo(() => {
    if (!definition) return []
    return definition.edges.map((e) => ({
      id: e.id,
      source: e.source,
      target: e.target,
      type: 'smoothstep',
      markerEnd: { type: MarkerType.ArrowClosed },
      style: { stroke: '#bfbfbf', strokeWidth: 1.5 },
    }))
  }, [definition])

  const applySnapshot = useCallback((snap: WorkflowRunSnapshot) => {
    setSnapshot(snap)
    setError(null)
  }, [])

  /** 创建/重置运行实例（不执行节点） */
  const handleReset = useCallback(() => {
    setRunId(genRunId())
    setSnapshot(null)
    setError(null)
  }, [])

  /** 建立运行实例：把输入参数提交给后端 */
  const ensureRun = useCallback(async () => {
    if (!prompt.trim()) {
      setError('请先输入音乐描述')
      return null
    }
    setBusy(true)
    try {
      const snap = await createMusicWorkflowRun({
        runId,
        prompt: prompt.trim(),
        style,
        mode,
        lyrics: mode === 'custom' ? lyrics : undefined,
      })
      applySnapshot(snap)
      return runId
    } catch (e) {
      setError((e as Error).message)
      return null
    } finally {
      setBusy(false)
    }
  }, [runId, prompt, style, mode, lyrics, applySnapshot])

  /** 单步执行 */
  const handleStep = useCallback(async () => {
    if (busy) return
    const id = snapshot ? runId : await ensureRun()
    if (!id) return
    setBusy(true)
    try {
      applySnapshot(await stepMusicWorkflow(id))
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }, [busy, snapshot, runId, ensureRun, applySnapshot])

  /** 一键全流程 */
  const handleRunAll = useCallback(async () => {
    if (busy) return
    const id = snapshot ? runId : await ensureRun()
    if (!id) return
    setBusy(true)
    try {
      applySnapshot(await runMusicWorkflow(id))
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }, [busy, snapshot, runId, ensureRun, applySnapshot])

  const finished = snapshot?.finished
  const state = (snapshot?.state ?? {}) as Record<string, unknown>
  const audioUrl = (state.audio_url as string | undefined) || (state.audioUrl as string | undefined)
  const outputLog = snapshot?.logs?.find((l) => l.nodeType === 'output')

  return (
    <div className="ai-music-page">
      <header className="ai-music-header">
        <div>
          <Title level={4} style={{ margin: 0 }}>AI 音乐工作流</Title>
          <Text type="secondary">像搭积木一样编排流程：AI 写词 → 生成歌曲 → 状态轮询 → 输出结果，支持单步调试或一键全流程。</Text>
        </div>
        <Space>
          <Button size="small" onClick={handleReset}>重置</Button>
          <Button size="small" onClick={handleStep} loading={busy} disabled={!!finished}>
            单步执行
          </Button>
          <Button type="primary" size="small" onClick={handleRunAll} loading={busy}>
            {snapshot && !finished ? '继续全流程' : '一键全流程'}
          </Button>
        </Space>
      </header>

      {error && (
        <Alert type="error" showIcon message={error} closable onClose={() => setError(null)} className="ai-music-alert" />
      )}

      <div className="ai-music-body">
        {/* 左：流程画布 */}
        <section className="ai-music-canvas">
          {definition && flowNodes.length > 0 ? (
            <ReactFlow
              nodes={flowNodes}
              edges={flowEdges}
              nodeTypes={nodeTypes}
              fitView
              fitViewOptions={{ padding: 0.3 }}
              nodesDraggable={false}
              nodesConnectable={false}
              elementsSelectable={false}
              proOptions={{ hideAttribution: true }}
            >
              <Background gap={16} size={1} />
              <Controls showInteractive={false} />
            </ReactFlow>
          ) : (
            <Empty description="加载流程定义中..." style={{ marginTop: 120 }} />
          )}
        </section>

        {/* 右：输入 + 日志 */}
        <aside className="ai-music-side">
          <section className="ai-music-panel">
            <div className="ai-music-panel-title">输入参数</div>
            <Input.TextArea
              value={prompt}
              onChange={(e) => setPrompt(e.target.value)}
              placeholder="描述你想要的音乐，如：一首轻快的夏日流行歌曲"
              autoSize={{ minRows: 2, maxRows: 4 }}
              className="ai-music-input"
            />
            <div className="ai-music-form-row">
              <span className="ai-music-label">风格</span>
              <Select
                value={style}
                onChange={setStyle}
                options={[
                  { label: '流行', value: 'pop' },
                  { label: '摇滚', value: 'rock' },
                  { label: '电子', value: 'electronic' },
                  { label: '古典', value: 'classical' },
                  { label: '民谣', value: 'folk' },
                  { label: '嘻哈', value: 'hiphop' },
                ]}
                className="ai-music-select"
              />
              <span className="ai-music-label">歌词模式</span>
              <Select
                value={mode}
                onChange={setMode}
                options={[
                  { label: 'AI 生成歌词', value: 'auto' },
                  { label: '自定义歌词', value: 'custom' },
                ]}
                className="ai-music-select"
              />
            </div>
            {mode === 'custom' && (
              <Input.TextArea
                value={lyrics}
                onChange={(e) => setLyrics(e.target.value)}
                placeholder="输入歌词内容（可选）"
                autoSize={{ minRows: 3, maxRows: 6 }}
                className="ai-music-input"
              />
            )}
          </section>

          <section className="ai-music-panel ai-music-log">
            <div className="ai-music-panel-title">
              执行日志
              {snapshot && (
                <Tag color={finished ? 'success' : 'processing'} className="ai-music-progress">
                  {snapshot.executedCount}/{snapshot.totalNodes}
                </Tag>
              )}
            </div>
            {snapshot && snapshot.logs.length > 0 ? (
              <div className="ai-music-log-list">
                {snapshot && snapshot.logs?.map((log) => (
                  <div key={log.nodeId} className={`ai-music-log-item ${log.error ? 'error' : ''}`}>
                    <div className="ai-music-log-head">
                      {log.error
                        ? <CloseCircleOutlined className="ai-music-log-ic error" />
                        : <CheckCircleOutlined className="ai-music-log-ic success" />}
                      <Text strong>{log.nodeLabel || log.nodeType}</Text>
                      <Text type="secondary" style={{ marginLeft: 8, fontSize: 12 }}>{log.nodeType}</Text>
                    </div>
                    <pre className="ai-music-log-body">{log.error || log.output}</pre>
                  </div>
                ))}
              </div>
            ) : (
              <Empty
                image={Empty.PRESENTED_IMAGE_SIMPLE}
                description="暂无执行记录，点击「单步执行」或「一键全流程」开始"
                style={{ paddingTop: 20 }}
              />
            )}
          </section>

          {finished && audioUrl && (
            <section className="ai-music-panel ai-music-result">
              <div className="ai-music-panel-title">生成结果</div>
              {outputLog && (
                <div className="ai-music-result-lyrics">{(outputLog.output || '').replace(/<[^>]+>/g, '')}</div>
              )}
              <audio controls src={audioUrl} className="ai-music-audio" />
            </section>
          )}
        </aside>
      </div>
    </div>
  )
}

export default AiMusicPage