import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  App,
  Button,
  Card,
  Form,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Select,
  Space,
  Table,
  Tabs,
  Tag,
  TimePicker,
  Typography,
} from 'antd'
import { ClockCircleOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import dayjs, { type Dayjs } from 'dayjs'
import {
  createTask,
  deleteTask,
  disableTask,
  enableTask,
  listTasks,
} from '../../services/scheduler'
import type { ScheduledTaskItem } from '../../services/scheduler.data'
import './scheduler.css'

const { Title, Paragraph, Text } = Typography

/** 常用 cron 预设（Spring 6 段：秒 分 时 日 月 周） */
const CRON_PRESETS: { label: string; cron: string }[] = [
  { label: '每小时', cron: '0 0 * * * *' },
  { label: '每天 08:00', cron: '0 0 8 * * *' },
  { label: '每天 20:00', cron: '0 0 20 * * *' },
  { label: '每周一 09:00', cron: '0 0 9 * * MON' },
  { label: '每月1号 09:00', cron: '0 0 9 1 * *' },
]

/** 周几（Spring 支持英文缩写） */
const WEEK_DAYS = [
  { label: '周一', value: 'MON' },
  { label: '周二', value: 'TUE' },
  { label: '周三', value: 'WED' },
  { label: '周四', value: 'THU' },
  { label: '周五', value: 'FRI' },
  { label: '周六', value: 'SAT' },
  { label: '周日', value: 'SUN' },
]

/** 校验 cron：Spring 认 5 或 6 段，每段为 * 或逗号分隔的合法数字 */
function isValidCron(cron: string): boolean {
  if (!cron || !cron.trim()) return false
  const parts = cron.trim().split(/\s+/)
  if (parts.length !== 5 && parts.length !== 6) return false
  return parts.every((part) => {
    if (part === '*') return true
    if (part.includes(',')) return part.split(',').every((s) => /^\d+$/.test(s))
    return /^(\*|\d+|\d+-\d+|\*\/\d+)$/.test(part)
  })
}

/**
 * cron 录入面板：预设 / 自定义 / 高级 三层，最终归一为一个 cron 字符串。
 * 由外层以受控方式提供 cronValue/onChange。
 */
function CronPanel({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  // 自定义层所需子状态
  const [freq, setFreq] = useState<string>('daily')
  const [hourInterval, setHourInterval] = useState<number>(1)
  const [weekDay, setWeekDay] = useState('MON')
  const [dayOfMonth, setDayOfMonth] = useState<number>(1)
  const [time, setTime] = useState<Dayjs | null>(dayjs('08:00', 'HH:mm'))

  /** 由自定义层各控件生成 cron */
  const applyCustom = useCallback(() => {
    const hm = time ? `${time.minute()} ${time.hour()}` : '0 8'
    const second = '0'
    let cron = ''
    if (freq === 'hourly') {
      cron = `${second} 0 */${Math.max(1, hourInterval)} * * *`
    } else if (freq === 'daily') {
      cron = `${second} ${hm} * * *`
    } else if (freq === 'weekly') {
      cron = `${second} ${hm} * * ${weekDay}`
    } else {
      cron = `${second} ${hm} ${Math.min(28, Math.max(1, dayOfMonth))} * *`
    }
    onChange(cron)
  }, [freq, hourInterval, time, weekDay, dayOfMonth, onChange])

  const previewValid = isValidCron(value)

  const presetTab = (
    <Select
      style={{ width: '100%' }}
      placeholder="选择常用时间"
      options={CRON_PRESETS.map((p) => ({ label: p.label, value: p.cron }))}
      value={value || undefined}
      onChange={onChange}
    />
  )

  const customTab = (
    <Space direction="vertical" style={{ width: '100%' }} size={8}>
      <Space wrap>
        <Select
          style={{ width: 120 }}
          value={freq}
          onChange={setFreq}
          options={[
            { label: '每小时', value: 'hourly' },
            { label: '每天', value: 'daily' },
            { label: '每周', value: 'weekly' },
            { label: '每月', value: 'monthly' },
          ]}
        />
        {freq === 'hourly' && (
          <InputNumber
            min={1}
            max={23}
            value={hourInterval}
            onChange={(v) => setHourInterval(v ?? 1)}
            addonAfter="小时"
          />
        )}
        {freq === 'daily' && (
          <TimePicker format="HH:mm" value={time} onChange={setTime} allowClear={false} />
        )}
        {freq === 'weekly' && (
          <>
            <Select
              style={{ width: 100 }}
              value={weekDay}
              onChange={setWeekDay}
              options={WEEK_DAYS}
            />
            <TimePicker format="HH:mm" value={time} onChange={setTime} allowClear={false} />
          </>
        )}
        {freq === 'monthly' && (
          <>
            <InputNumber
              min={1}
              max={28}
              value={dayOfMonth}
              onChange={(v) => setDayOfMonth(v ?? 1)}
              addonAfter="号"
            />
            <TimePicker format="HH:mm" value={time} onChange={setTime} allowClear={false} />
          </>
        )}
      </Space>
      <Button type="primary" size="small" onClick={applyCustom}>
        应用生成 cron
      </Button>
    </Space>
  )

  const advancedTab = (
    <Input
      placeholder="示例：0 0 9 * * MON（秒 分 时 日 月 周）"
      value={value}
      onChange={(e) => onChange(e.target.value)}
    />
  )

  return (
    <div className="cron-panel">
      <Tabs
        size="small"
        items={[
          { key: 'preset', label: '常用预设', children: presetTab },
          { key: 'custom', label: '自定义', children: customTab },
          { key: 'advanced', label: '高级', children: advancedTab },
        ]}
      />
      <div className={`cron-preview${previewValid ? '' : ' error'}`}>
        cron：{value || '（未设置）'}
      </div>
    </div>
  )
}

function SchedulerPage() {
  const { message } = App.useApp()
  const [tasks, setTasks] = useState<ScheduledTaskItem[]>([])
  const [loading, setLoading] = useState(false)
  const [modalOpen, setModalOpen] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [cron, setCron] = useState('')
  const [form] = Form.useForm()

  /** 拉取当前用户任务列表 */
  const load = useCallback(async () => {
    setLoading(true)
    try {
      setTasks((await listTasks()) ?? [])
    } catch (e) {
      message.error((e as Error).message || '获取任务列表失败')
    } finally {
      setLoading(false)
    }
  }, [message])

  useEffect(() => {
    load()
  }, [load])

  /** 打开新建弹窗，重置 cron 与表单 */
  const openCreate = () => {
    form.resetFields()
    setCron('')
    setModalOpen(true)
  }

  /** 提交新建 */
  const handleCreate = async () => {
    const values = await form.validateFields()
    if (!isValidCron(cron)) {
      message.warning('请先设置一个有效的 cron 表达式')
      return
    }
    setSubmitting(true)
    try {
      await createTask({
        name: values.name,
        cron,
        targetUrl: values.targetUrl,
        targetDatasetId: values.targetDatasetId,
        remark: values.remark,
      })
      message.success('任务创建成功')
      setModalOpen(false)
      load()
    } catch (e) {
      message.error((e as Error).message || '创建失败')
    } finally {
      setSubmitting(false)
    }
  }

  /** 切换任务启用/停用状态 */
  const toggle = async (item: ScheduledTaskItem) => {
    try {
      if (item.status === 'enabled') {
        await disableTask(item.id)
        message.success(`已停用「${item.name}」`)
      } else {
        await enableTask(item.id)
        message.success(`已启用「${item.name}」`)
      }
      load()
    } catch (e) {
      message.error((e as Error).message || '操作失败')
    }
  }

  /** 删除任务 */
  const remove = async (item: ScheduledTaskItem) => {
    try {
      await deleteTask(item.id)
      message.success(`已删除「${item.name}」`)
      load()
    } catch (e) {
      message.error((e as Error).message || '删除失败')
    }
  }

  const columns = useMemo(
    () => [
      { title: '任务名称', dataIndex: 'name', width: 160 },
      { title: 'cron 表达式', dataIndex: 'cron', width: 160, render: (v: string) => <code>{v}</code> },
      {
        title: '目标 URL',
        dataIndex: 'targetUrl',
        ellipsis: true,
        render: (v: string) => v || '-',
      },
      {
        title: '入库数据集 ID',
        dataIndex: 'targetDatasetId',
        width: 120,
        render: (v: number) => v ?? '-',
      },
      {
        title: '状态',
        dataIndex: 'status',
        width: 100,
        render: (v: string) =>
          v === 'enabled' ? <Tag color="green">已启用</Tag> : <Tag>已停用</Tag>,
      },
      { title: '最近执行', dataIndex: 'lastRunAt', width: 170, render: (v: string) => v || '-' },
      { title: '创建时间', dataIndex: 'createdAt', width: 170, render: (v: string) => v || '-' },
      {
        title: '操作',
        key: 'action',
        width: 140,
        render: (_: unknown, record: ScheduledTaskItem) => (
          <Space size="small">
            <Button size="small" onClick={() => toggle(record)}>
              {record.status === 'enabled' ? '停用' : '启用'}
            </Button>
            <Popconfirm title="确定删除该任务？" onConfirm={() => remove(record)}>
              <Button size="small" danger>
                删除
              </Button>
            </Popconfirm>
          </Space>
        ),
      },
    ],
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [load],
  )

  return (
    <div className="scheduler-page">
      <Title level={4} className="page-title">
        定时任务
      </Title>
      <Paragraph type="secondary">管理当前用户的数据抓取定时任务，支持新建、启用/停用与删除。</Paragraph>

      <Card
        title={<span><ClockCircleOutlined style={{ marginRight: 6, color: '#6a5cff' }} /> 我的定时任务</span>}
        extra={
          <Space>
            <Button icon={<ReloadOutlined />} onClick={load} loading={loading}>
              刷新
            </Button>
            <Button type="primary" icon={<PlusOutlined />} onClick={openCreate}>
              新建任务
            </Button>
          </Space>
        }
      >
        <Table
          rowKey="id"
          loading={loading}
          columns={columns}
          dataSource={tasks}
          pagination={{ pageSize: 10, showSizeChanger: false }}
        />
      </Card>

      <Modal
        title="新建定时任务"
        open={modalOpen}
        onOk={handleCreate}
        onCancel={() => setModalOpen(false)}
        confirmLoading={submitting}
        okText="创建"
        destroyOnClose
        width={600}
      >
        <Form form={form} layout="vertical" preserve={false}>
          <Form.Item
            name="name"
            label="任务名称"
            required
            rules={[
              { required: true, message: '请输入任务名称' },
              { max: 100, message: '最长 100 字符' },
            ]}
          >
            <Input placeholder="如：每周抓取销量榜单" maxLength={100} />
          </Form.Item>
          <Form.Item
            name="targetUrl"
            label="目标 URL"
            rules={[
              {
                type: 'url',
                message: '请输入以 http(s) 开头的合法 URL',
              },
            ]}
          >
            <Input placeholder="https://...（将周期性抓取该页面数据）" maxLength={500} />
          </Form.Item>
          <Form.Item name="targetDatasetId" label="入库数据集 ID">
            <InputNumber min={1} style={{ width: '100%' }} placeholder="可选，指定导入数据沙箱的哪个数据集" />
          </Form.Item>
          <Form.Item label="执行计划">
            <CronPanel value={cron} onChange={setCron} />
            <Text type="secondary" style={{ fontSize: 12 }}>
              支持 5 段或 6 段 cron：秒 分 时 日 月 周
            </Text>
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input.TextArea rows={2} maxLength={255} placeholder="可选" />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  )
}

export default SchedulerPage