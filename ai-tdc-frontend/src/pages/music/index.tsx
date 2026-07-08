import { useState, useEffect, useCallback } from 'react'
import {
  Card,
  Form,
  Input,
  Select,
  Radio,
  Button,
  Table,
  Tag,
  Space,
  Typography,
  message,
  Spin,
} from 'antd'
import {
  PlayCircleOutlined,
  ReloadOutlined,
  CustomerServiceOutlined,
  SoundOutlined,
  AudioOutlined,
} from '@ant-design/icons'
import type { ColumnsType } from 'antd/es/table'
import {
  generateMusic,
  getMusicHistory,
  getMusicStatus,
  type MusicHistoryItem,
} from '../../services/music'
import './music.css'

const { TextArea } = Input
const { Title, Text } = Typography

const STYLES = [
  { label: '流行 Pop', value: 'pop' },
  { label: '摇滚 Rock', value: 'rock' },
  { label: '电子 Electronic', value: 'electronic' },
  { label: '古典 Classical', value: 'classical' },
  { label: '爵士 Jazz', value: 'jazz' },
  { label: '民谣 Folk', value: 'folk' },
]

export default function MusicPage() {
  const [form] = Form.useForm()
  const [generating, setGenerating] = useState(false)
  const [history, setHistory] = useState<MusicHistoryItem[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(false)
  const [pageNum, setPageNum] = useState(1)
  const [pageSize, setPageSize] = useState(10)
  const [playingUrl, setPlayingUrl] = useState<string | null>(null)

  const fetchHistory = useCallback(async (page: number, size: number) => {
    setLoading(true)
    try {
      const res = await getMusicHistory(page, size)
      setHistory(res.list || [])
      setTotal(res.total || 0)
    } catch {
      message.error('获取历史记录失败')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    fetchHistory(pageNum, pageSize)
  }, [fetchHistory, pageNum, pageSize])

  const handleGenerate = async () => {
    try {
      const values = await form.validateFields()
      setGenerating(true)
      await generateMusic({
        prompt: values.prompt,
        lyrics: values.lyrics,
        title: values.title,
        style: values.style,
        mode: values.mode || 'auto',
      })
      message.success('音乐生成任务已提交')
      form.resetFields()
      fetchHistory(pageNum, pageSize)
    } catch {
      message.error('生成失败,请检查输入')
    } finally {
      setGenerating(false)
    }
  }

  const handleCheckStatus = async (taskId: string) => {
    try {
      await getMusicStatus(taskId)
      message.success('状态已更新')
      fetchHistory(pageNum, pageSize)
    } catch {
      message.error('查询状态失败')
    }
  }

  const columns: ColumnsType<MusicHistoryItem> = [
    {
      title: '标题',
      dataIndex: 'title',
      key: 'title',
      ellipsis: true,
      render: (text: string) => text || '-',
    },
    {
      title: '风格',
      dataIndex: 'style',
      key: 'style',
      width: 120,
      render: (text: string) =>
        text ? <Tag className="music-style-tag">{text}</Tag> : '-',
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 110,
      render: (status: string) => {
        const statusClass =
          status === 'completed'
            ? 'status-completed'
            : status === 'failed'
              ? 'status-failed'
              : status === 'processing'
                ? 'status-processing'
                : 'status-default'
        return <Tag className={`music-status-tag ${statusClass}`}>{status}</Tag>
      },
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 180,
    },
    {
      title: '操作',
      key: 'action',
      width: 160,
      render: (_: unknown, record: MusicHistoryItem) => (
        <Space>
          {record.audioUrl && (
            <Button
              type="link"
              size="small"
              icon={<PlayCircleOutlined />}
              onClick={() => setPlayingUrl(record.audioUrl)}
              className="music-action-btn"
            >
              播放
            </Button>
          )}
          {record.taskId && record.status !== 'completed' && (
            <Button
              type="link"
              size="small"
              icon={<ReloadOutlined />}
              onClick={() => handleCheckStatus(record.taskId)}
              className="music-action-btn"
            >
              刷新
            </Button>
          )}
        </Space>
      ),
    },
  ]

  return (
    <div className="music-page">
      <Card className="music-create-card" title={<Title level={5}>创作音乐</Title>}>
        <div className="music-create-header">
          <div className="music-create-icon">
            <CustomerServiceOutlined />
          </div>
          <div>
            <Title level={5} className="music-create-title">用 AI 生成你的下一首歌</Title>
            <Text className="music-create-subtitle">基于 MiniMax 音乐大模型,支持自定义歌词与风格</Text>
          </div>
        </div>

        <Form form={form} layout="vertical" initialValues={{ mode: 'auto' }} className="music-form">
          <Form.Item
            name="prompt"
            label="提示词"
            rules={[{ required: true, message: '请输入提示词' }]}
          >
            <TextArea
              rows={3}
              placeholder="描述你想要的音乐,如:一首轻快的夏日流行歌曲"
              maxLength={500}
              className="music-textarea"
            />
          </Form.Item>

          <Form.Item name="title" label="标题">
            <Input placeholder="歌曲标题" maxLength={100} className="music-input" />
          </Form.Item>

          <div className="music-form-row">
            <Form.Item name="style" label="风格" className="music-form-col">
              <Select options={STYLES} placeholder="选择音乐风格" className="music-select" />
            </Form.Item>
            <Form.Item name="mode" label="歌词模式" className="music-form-col">
              <Radio.Group className="music-radio-group">
                <Radio.Button value="auto" className="music-radio-btn">
                  <SoundOutlined /> AI 生成歌词
                </Radio.Button>
                <Radio.Button value="custom" className="music-radio-btn">
                  <AudioOutlined /> 自定义歌词
                </Radio.Button>
              </Radio.Group>
            </Form.Item>
          </div>

          <Form.Item
            noStyle
            shouldUpdate={(prev, cur) => prev.mode !== cur.mode}
          >
            {({ getFieldValue }) =>
              getFieldValue('mode') === 'custom' ? (
                <Form.Item name="lyrics" label="歌词" className="anim-fade-in">
                  <TextArea rows={5} placeholder="输入歌词内容" maxLength={2000} className="music-textarea" />
                </Form.Item>
              ) : null
            }
          </Form.Item>

          <Form.Item>
            <Button
              type="primary"
              onClick={handleGenerate}
              loading={generating}
              block
              size="large"
              className="music-generate-btn press"
            >
              {generating ? '生成中...' : '生成音乐'}
            </Button>
          </Form.Item>
        </Form>
      </Card>

      <Card
        className="music-history-card"
        title={<Title level={5}>历史记录</Title>}
        extra={
          <Button
            icon={<ReloadOutlined />}
            onClick={() => fetchHistory(pageNum, pageSize)}
            loading={loading}
            className="press"
          >
            刷新
          </Button>
        }
      >
        <Spin spinning={loading}>
          <Table
            columns={columns}
            dataSource={history}
            rowKey="id"
            size="small"
            className="music-table"
            pagination={{
              current: pageNum,
              pageSize,
              total,
              showSizeChanger: true,
              onChange: (page, size) => {
                setPageNum(page)
                setPageSize(size)
              },
            }}
          />
        </Spin>
      </Card>

      {playingUrl && (
        <Card
          title="音频播放"
          size="small"
          className="music-player anim-slide-right"
          extra={<Button type="link" size="small" onClick={() => setPlayingUrl(null)}>关闭</Button>}
        >
          <audio src={playingUrl} controls autoPlay style={{ width: '100%' }} />
        </Card>
      )}
    </div>
  )
}
