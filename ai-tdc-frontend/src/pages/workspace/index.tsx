import { useState, useEffect } from 'react'
import {
  Card,
  Button,
  Typography,
  Space,
  Tabs,
  Table,
  Input,
  message,
  Spin,
  Alert,
  Empty,
  Modal,
  Popconfirm,
} from 'antd'
import {
  DatabaseOutlined,
  CloudDownloadOutlined,
  CodeOutlined,
  RobotOutlined,
  TableOutlined,
  DeleteOutlined,
  EyeOutlined,
  PlayCircleOutlined,
  CheckCircleOutlined,
} from '@ant-design/icons'
import {
  initWorkspace,
  listTables,
  importTdc,
  executeQuery,
  aiQuery,
  deleteTable,
} from '../../services/workspace'
import type { QueryResult } from '../../services/workspace.data'
import { getErrorMessage } from '../../utils/error'
import './workspace.css'

const { Title, Text, Paragraph } = Typography
const { TextArea } = Input

function WorkspacePage() {
  const [initialized, setInitialized] = useState(false)
  const [loading, setLoading] = useState(false)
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

  const handleInit = async () => {
    setLoading(true)
    try {
      await initWorkspace()
      message.success('数据沙箱初始化成功')
      await refreshTables()
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '初始化失败'))
    } finally {
      setLoading(false)
    }
  }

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

  const buildColumns = (cols: string[]) =>
    cols.map((c) => ({
      title: c,
      dataIndex: c,
      key: c,
      ellipsis: true,
    }))

  if (!initialized) {
    return (
      <div className="workspace-page">
        <Card className="workspace-init-card">
          <DatabaseOutlined />
          <Title level={4}>我的数据沙箱</Title>
          <Paragraph type="secondary">
            为你创建独立的 PostgreSQL Schema，可以导入 TDC 数据、执行 SQL 查询、用自然语言问数
          </Paragraph>
          <Button type="primary" size="large" onClick={handleInit} loading={loading}>
            初始化数据沙箱
          </Button>
        </Card>
      </div>
    )
  }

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
