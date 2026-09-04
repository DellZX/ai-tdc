import { useState, useEffect } from 'react'
import {
  Card,
  Button,
  Typography,
  Space,
  Tabs,
  Table,
  Input,
  InputNumber,
  Checkbox,
  Select,
  Tag,
  message,
  Spin,
  Alert,
  Empty,
  Modal,
  Popconfirm,
  Divider,
} from 'antd'
import {
  CloudDownloadOutlined,
  CodeOutlined,
  RobotOutlined,
  TableOutlined,
  DeleteOutlined,
  EyeOutlined,
  PlayCircleOutlined,
  CheckCircleOutlined,
  PlusOutlined,
  SafetyCertificateOutlined,
  StopOutlined,
} from '@ant-design/icons'
import {
  listTables,
  importTdc,
  executeQuery,
  aiQuery,
  deleteTable,
  createTable,
  applyDataPermission,
  listDataPermissions,
  cancelDataPermission,
} from '../../services/workspace'
import type { QueryResult, ColumnDef, DataPermissionItem } from '../../services/workspace.data'
import { getErrorMessage } from '../../utils/error'
import './workspace.css'

const { Title, Text, Paragraph } = Typography
const { TextArea } = Input

const COLUMN_TYPES = ['int', 'bigint', 'varchar', 'text', 'date', 'timestamp', 'decimal', 'boolean']

function WorkspacePage() {
  const [initialized, setInitialized] = useState(false)
  const [tables, setTables] = useState<string[]>([])
  const [activeTab, setActiveTab] = useState('import')

  const [importTdcUrl, setImportTdcUrl] = useState('/backend/chart/query?chart_type=hot')
  const [importTableName, setImportTableName] = useState('hot_songs')
  const [importing, setImporting] = useState(false)
  const [importResult, setImportResult] = useState<{ rowCount: number; columns: string[] } | null>(null)

  const [sqlText, setSqlText] = useState('SELECT * FROM hot_songs LIMIT 20')
  const [queryResult, setQueryResult] = useState<QueryResult | null>(null)
  const [querying, setQuerying] = useState(false)

  const [aiQuestion, setAiQuestion] = useState('')
  const [aiResult, setAiResult] = useState<QueryResult | null>(null)
  const [aiQuerying, setAiQuerying] = useState(false)

  const [previewData, setPreviewData] = useState<QueryResult | null>(null)
  const [previewVisible, setPreviewVisible] = useState(false)
  const [previewTable, setPreviewTable] = useState('')

  const refreshTables = async () => {
    try {
      const t = await listTables()
      setTables(t)
      setInitialized(true)
    } catch {
      setInitialized(false)
    }
  }

  useEffect(() => {
    refreshTables()
  }, [])

  const handleImport = async () => {
    if (!importTdcUrl || !importTableName) {
      message.warning('请填写接口路径和表名')
      return
    }
    setImporting(true)
    setImportResult(null)
    try {
      const res = await importTdc(importTdcUrl, importTableName)
      setImportResult(res)
      message.success(`导入成功，共 ${res.rowCount} 行`)
      await refreshTables()
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '导入失败'))
    } finally {
      setImporting(false)
    }
  }

  const handleQuery = async () => {
    if (!sqlText.trim()) {
      message.warning('请输入SQL')
      return
    }
    setQuerying(true)
    setQueryResult(null)
    try {
      const res = await executeQuery(sqlText)
      setQueryResult(res)
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '查询失败'))
    } finally {
      setQuerying(false)
    }
  }

  const handleAiQuery = async () => {
    if (!aiQuestion.trim()) {
      message.warning('请输入问题')
      return
    }
    setAiQuerying(true)
    setAiResult(null)
    try {
      const res = await aiQuery(aiQuestion)
      setAiResult(res)
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '查询失败'))
    } finally {
      setAiQuerying(false)
    }
  }

  const handlePreview = async (tableName: string) => {
    setPreviewTable(tableName)
    setPreviewVisible(true)
    try {
      const res = await executeQuery(`SELECT * FROM "${tableName}" LIMIT 100`)
      setPreviewData(res)
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '预览失败'))
    }
  }

  const handleDeleteTable = async (tableName: string) => {
    try {
      await deleteTable(tableName)
      message.success('删除成功')
      await refreshTables()
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '删除失败'))
    }
  }

  // ================= 自建表 =================
  const [createTableName, setCreateTableName] = useState('')
  const [columns, setColumns] = useState<ColumnDef[]>([{ name: '', type: 'varchar', length: 255, notNull: false, primaryKey: false }])
  const [creatingTable, setCreatingTable] = useState(false)

  const updateColumn = (index: number, patch: Partial<ColumnDef>) => {
    setColumns((prev) => prev.map((c, i) => (i === index ? { ...c, ...patch } : c)))
  }

  const addColumn = () => {
    setColumns((prev) => [...prev, { name: '', type: 'varchar', length: 255, notNull: false, primaryKey: false }])
  }

  const removeColumn = (index: number) => {
    setColumns((prev) => prev.filter((_, i) => i !== index))
  }

  const handleCreateTable = async () => {
    if (!/^user_[a-z0-9_]*$/.test(createTableName.trim())) {
      message.warning('表名必须以 user_ 开头，仅支持小写字母/数字/下划线')
      return
    }
    const validCols = columns.filter((c) => c.name.trim())
    if (validCols.length === 0) {
      message.warning('至少需要一列，且每列需填写列名')
      return
    }
    if (new Set(validCols.map((c) => c.name)).size !== validCols.length) {
      message.warning('列名不能重复')
      return
    }
    setCreatingTable(true)
    try {
      await createTable(
        createTableName.trim(),
        validCols.map((c) => ({ name: c.name.trim(), type: c.type, length: c.length, notNull: c.notNull, primaryKey: c.primaryKey })),
      )
      message.success('建表成功')
      setCreateTableName('')
      setColumns([{ name: '', type: 'varchar', length: 255, notNull: false, primaryKey: false }])
      await refreshTables()
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '建表失败'))
    } finally {
      setCreatingTable(false)
    }
  }

  // ================= 数据权限申请 =================
  const [permTableName, setPermTableName] = useState('')
  const [permPurpose, setPermPurpose] = useState('')
  const [permissions, setPermissions] = useState<DataPermissionItem[]>([])
  const [applyingPerm, setApplyingPerm] = useState(false)
  const [permLoading, setPermLoading] = useState(false)

  const refreshPermissions = async () => {
    setPermLoading(true)
    try {
      setPermissions(await listDataPermissions())
    } catch {
      setPermissions([])
    } finally {
      setPermLoading(false)
    }
  }

  useEffect(() => {
    if (initialized) refreshPermissions()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialized])

  const handleApplyPermission = async () => {
    if (!permTableName.trim()) {
      message.warning('请输入要申请的表名')
      return
    }
    setApplyingPerm(true)
    try {
      const status = await applyDataPermission(permTableName.trim(), permPurpose)
      if (status === 1) {
        message.success('该表已拥有只读权限，可直接查询')
      } else {
        message.success('申请已提交，等待管理员审批')
      }
      setPermTableName('')
      setPermPurpose('')
      await refreshPermissions()
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '申请失败'))
    } finally {
      setApplyingPerm(false)
    }
  }

  const handleCancelPermission = async (id: number) => {
    try {
      await cancelDataPermission(id)
      message.success('已撤销申请')
      await refreshPermissions()
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '撤销失败'))
    }
  }

  const permStatusTag = (status: number) => {
    if (status === 1) return <Tag color="green">已通过</Tag>
    if (status === 2) return <Tag color="red">已拒绝</Tag>
    return <Tag color="orange">待审批</Tag>
  }

  const buildColumns = (cols: string[]) =>
    cols.map((c) => ({
      title: c,
      dataIndex: c,
      key: c,
      ellipsis: true,
    }))

  return (
    <div className="workspace-page">
      <div className="workspace-header">
        <Title level={3}>我的数据沙箱</Title>
        <Paragraph type="secondary">
          独立的个人数据库空间，支持 TDC 数据导入、SQL 查询、AI 自然语言问数
        </Paragraph>
      </div>

      <Card className="workspace-tabs">
        <Tabs
          activeKey={activeTab}
          onChange={setActiveTab}
          items={[
            {
              key: 'import',
              label: (
                <span>
                  <CloudDownloadOutlined /> TDC数据导入
                </span>
              ),
              children: (
                <div className="import-panel">
                  <Alert
                    message="TDC接口路径必须以 /backend/ 开头"
                    type="info"
                    showIcon
                    style={{ marginBottom: 0 }}
                  />
                  <div className="form-row">
                    <Input
                      placeholder="TDC接口路径，例如：/backend/chart/query?chart_type=hot"
                      value={importTdcUrl}
                      onChange={(e) => setImportTdcUrl(e.target.value)}
                      prefix={<CodeOutlined />}
                    />
                  </div>
                  <div className="form-row">
                    <Input
                      placeholder="目标表名"
                      value={importTableName}
                      onChange={(e) => setImportTableName(e.target.value)}
                      prefix={<TableOutlined />}
                      style={{ maxWidth: 300 }}
                    />
                    <Button
                      type="primary"
                      icon={<CloudDownloadOutlined />}
                      onClick={handleImport}
                      loading={importing}
                    >
                      导入数据
                    </Button>
                  </div>
                  {importResult && (
                    <Alert
                      message="导入成功"
                      description={`共导入 ${importResult.rowCount} 行，字段：${importResult.columns.join(', ')}`}
                      type="success"
                      showIcon
                      icon={<CheckCircleOutlined />}
                    />
                  )}
                </div>
              ),
            },
            {
              key: 'query',
              label: (
                <span>
                  <CodeOutlined /> SQL查询
                </span>
              ),
              children: (
                <div className="query-panel">
                  <Alert message="仅支持 SELECT 查询，最多返回500行" type="warning" showIcon />
                  <TextArea
                    className="sql-editor"
                    value={sqlText}
                    onChange={(e) => setSqlText(e.target.value)}
                    rows={8}
                    placeholder="输入 SQL 查询语句"
                  />
                  <div>
                    <Button
                      type="primary"
                      icon={<PlayCircleOutlined />}
                      onClick={handleQuery}
                      loading={querying}
                    >
                      执行查询
                    </Button>
                  </div>
                  {queryResult && (
                    <div className="query-result">
                      <div className="query-result-header">
                        <Text strong>查询结果（{queryResult.rowCount} 行）</Text>
                      </div>
                      <Table
                        columns={buildColumns(queryResult.columns)}
                        dataSource={queryResult.rows.map((r, i) => ({ ...r, key: i }))}
                        scroll={{ x: 'max-content', y: 400 }}
                        size="small"
                        pagination={{ pageSize: 20 }}
                      />
                    </div>
                  )}
                </div>
              ),
            },
            {
              key: 'ai-query',
              label: (
                <span>
                  <RobotOutlined /> AI问数
                </span>
              ),
              children: (
                <div className="ai-query-panel">
                  <Alert message="用自然语言提问，AI自动生成SQL并执行" type="info" showIcon />
                  <TextArea
                    value={aiQuestion}
                    onChange={(e) => setAiQuestion(e.target.value)}
                    rows={3}
                    placeholder="例如：热歌榜里排名第一的是什么歌？"
                  />
                  <div>
                    <Button
                      type="primary"
                      icon={<RobotOutlined />}
                      onClick={handleAiQuery}
                      loading={aiQuerying}
                    >
                      AI查询
                    </Button>
                  </div>
                  {aiResult && (
                    <div className="query-result">
                      <div className="query-result-header">
                        <Text strong>生成的SQL</Text>
                      </div>
                      <div className="ai-sql-box">{aiResult.sql}</div>
                      {aiResult.error && (
                        <Alert message="SQL执行错误" description={aiResult.error} type="error" showIcon style={{ marginBottom: 12 }} />
                      )}
                      {aiResult.rowCount > 0 && (
                        <>
                          <div className="query-result-header">
                            <Text strong>查询结果（{aiResult.rowCount} 行）</Text>
                          </div>
                          <Table
                            columns={buildColumns(aiResult.columns)}
                            dataSource={aiResult.rows.map((r, i) => ({ ...r, key: i }))}
                            scroll={{ x: 'max-content', y: 400 }}
                            size="small"
                            pagination={{ pageSize: 20 }}
                          />
                        </>
                      )}
                    </div>
                  )}
                </div>
              ),
            },
            {
              key: 'tables',
              label: (
                <span>
                  <TableOutlined /> 我的表
                </span>
              ),
              children: (
                <div className="tables-panel">
                  {tables.length === 0 ? (
                    <Empty description="暂无数据表，请先在「TDC数据导入」面板导入数据" />
                  ) : (
                    <Table
                      dataSource={tables.map((t) => ({ name: t, key: t }))}
                      columns={[
                        { title: '表名', dataIndex: 'name', key: 'name' },
                        {
                          title: '操作',
                          key: 'actions',
                          width: 200,
                          render: (_, record) => (
                            <Space>
                              <Button
                                size="small"
                                icon={<EyeOutlined />}
                                onClick={() => handlePreview(record.name)}
                              >
                                查看数据
                              </Button>
                              <Popconfirm
                                title="确认删除该表？"
                                onConfirm={() => handleDeleteTable(record.name)}
                              >
                                <Button size="small" danger icon={<DeleteOutlined />}>
                                  删除
                                </Button>
                              </Popconfirm>
                            </Space>
                          ),
                        },
                      ]}
                      pagination={false}
                    />
                  )}
                </div>
              ),
            },
            {
              key: 'create',
              label: (
                <span>
                  <PlusOutlined /> 自建表
                </span>
              ),
              children: (
                <div className="create-table-panel">
                  <Alert message="在你的独立 schema 下新建表，表名必须以 user_ 开头；自建表只属于你，不影响系统原表" type="info" showIcon />
                  <div className="form-row block">
                    <div className="form-label">表名</div>
                    <Input
                      placeholder="user_xxx（仅小写字母/数字/下划线）"
                      value={createTableName}
                      onChange={(e) => setCreateTableName(e.target.value)}
                      style={{ maxWidth: 400 }}
                    />
                  </div>
                  <div className="form-row block">
                    <div className="form-label">列定义</div>
                    <div className="column-list">
                      {columns.map((col, index) => (
                        <div className="column-row" key={index}>
                          <Input
                            placeholder="列名"
                            value={col.name}
                            onChange={(e) => updateColumn(index, { name: e.target.value })}
                            style={{ width: 180 }}
                          />
                          <Select
                            value={col.type}
                            onChange={(v) => updateColumn(index, { type: v })}
                            style={{ width: 130 }}
                          >
                            {COLUMN_TYPES.map((t) => (
                              <Select.Option key={t} value={t}>{t}</Select.Option>
                            ))}
                          </Select>
                          <InputNumber
                            placeholder="长度"
                            value={col.length}
                            min={1}
                            max={2000}
                            onChange={(v) => updateColumn(index, { length: v ?? undefined })}
                            style={{ width: 100 }}
                            disabled={!['varchar', 'decimal', 'numeric'].includes(col.type)}
                          />
                          <Checkbox
                            checked={col.primaryKey}
                            onChange={(e) => updateColumn(index, { primaryKey: e.target.checked })}
                          >
                            主键
                          </Checkbox>
                          <Checkbox
                            checked={col.notNull}
                            onChange={(e) => updateColumn(index, { notNull: e.target.checked })}
                          >
                            非空
                          </Checkbox>
                          <Button
                            type="text"
                            danger
                            icon={<DeleteOutlined />}
                            disabled={columns.length <= 1}
                            onClick={() => removeColumn(index)}
                          />
                        </div>
                      ))}
                    </div>
                    <Button type="dashed" icon={<PlusOutlined />} onClick={addColumn} style={{ marginTop: 8 }}>
                      添加列
                    </Button>
                  </div>
                  <div className="form-row">
                    <Button type="primary" icon={<TableOutlined />} onClick={handleCreateTable} loading={creatingTable}>
                      创建表
                    </Button>
                  </div>
                </div>
              ),
            },
            {
              key: 'permission',
              label: (
                <span>
                  <SafetyCertificateOutlined /> 数据权限
                </span>
              ),
              children: (
                <div className="permission-panel">
                  <Alert
                    message="申请对系统原表的只读访问权限。审批通过后，你仅可 SELECT 查询，永远无法修改系统原表"
                    type="warning"
                    showIcon
                  />
                  <div className="form-row block">
                    <div className="form-label">原表名</div>
                    <Input
                      placeholder="要申请的表名，例如 hot_songs"
                      value={permTableName}
                      onChange={(e) => setPermTableName(e.target.value)}
                      style={{ maxWidth: 400 }}
                    />
                  </div>
                  <div className="form-row block">
                    <div className="form-label">申请用途</div>
                    <TextArea
                      rows={2}
                      placeholder="说明申请该表用于什么场景，便于管理员审批"
                      value={permPurpose}
                      onChange={(e) => setPermPurpose(e.target.value)}
                      style={{ maxWidth: 480 }}
                    />
                  </div>
                  <div className="form-row">
                    <Button
                      type="primary"
                      icon={<SafetyCertificateOutlined />}
                      onClick={handleApplyPermission}
                      loading={applyingPerm}
                    >
                      提交申请
                    </Button>
                  </div>

                  <Divider style={{ margin: '16px 0' }}>我的申请记录</Divider>
                  <Spin spinning={permLoading}>
                    {permissions.length === 0 ? (
                      <Empty description="暂无权限申请记录" />
                    ) : (
                      <Table
                        dataSource={permissions.map((p, i) => ({ ...p, key: i }))}
                        columns={[
                          { title: '表名', dataIndex: 'tableName', key: 'tableName' },
                          { title: '用途', dataIndex: 'purpose', key: 'purpose', ellipsis: true },
                          { title: '状态', key: 'status', width: 100, render: (_, r) => permStatusTag(r.status) },
                          {
                            title: '申请时间',
                            key: 'createdAt',
                            width: 180,
                            render: (_, r) => (r.createdAt ? new Date(r.createdAt).toLocaleString() : '-'),
                          },
                          {
                            title: '操作',
                            key: 'actions',
                            width: 100,
                            render: (_, r) =>
                              r.status === 0 ? (
                                <Popconfirm
                                  title="确认撤销该申请？"
                                  onConfirm={() => handleCancelPermission(r.id)}
                                >
                                  <Button size="small" danger icon={<StopOutlined />}>
                                    撤销
                                  </Button>
                                </Popconfirm>
                              ) : null,
                          },
                        ]}
                        pagination={false}
                      />
                    )}
                  </Spin>
                </div>
              ),
            },
          ]}
        />
      </Card>

      <Modal
        title={`表预览：${previewTable}`}
        open={previewVisible}
        onCancel={() => setPreviewVisible(false)}
        width={800}
        footer={null}
      >
        {previewData ? (
          <Table
            columns={buildColumns(previewData.columns)}
            dataSource={previewData.rows.map((r, i) => ({ ...r, key: i }))}
            scroll={{ x: 'max-content', y: 500 }}
            size="small"
            pagination={{ pageSize: 20 }}
          />
        ) : (
          <div style={{ textAlign: 'center', padding: 48 }}>
            <Spin />
          </div>
        )}
      </Modal>
    </div>
  )
}

export default WorkspacePage
