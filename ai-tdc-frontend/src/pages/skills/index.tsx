import { useState, useEffect, useCallback, type ReactNode } from 'react'
import {
  Card,
  Input,
  Button,
  Typography,
  Space,
  Tag,
  Avatar,
  Tabs,
  List,
  Drawer,
  Tooltip,
  Alert,
  Spin,
  Modal,
  Form,
  message,
  Select,
  Upload,
  Segmented,
} from 'antd'
import {
  SearchOutlined,
  DownloadOutlined,
  UploadOutlined,
  GlobalOutlined,
  UserOutlined,
  StarOutlined,
  TeamOutlined,
  ExperimentOutlined,
  BellOutlined,
  ReloadOutlined,
  DeleteOutlined,
  InboxOutlined,
  FileZipOutlined,
  EditOutlined,
} from '@ant-design/icons'
import { sendFeishuNotification } from '../../services/feishu'
import {
  listSkills,
  listInstalledSkills,
  installSkill,
  uninstallSkill,
  createSkill,
  searchSkills,
  uploadSkillPackage,
  parseSkillPackage,
  downloadSkillPackage,
} from '../../services/skill'
import type { CreateSkillParams, SkillItem } from '../../services/skill.data'
import './skills.css'

const { Title, Text, Paragraph } = Typography
const { TabPane } = Tabs
const { Search } = Input
const { TextArea } = Input

function MiniMarkdown({ source }: { source: string }) {
  const lines = source.split('\n')
  const blocks: ReactNode[] = []
  let i = 0
  let key = 0

  while (i < lines.length) {
    const line = lines[i]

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

    if (line.trim() === '') {
      i++
      continue
    }

    if (line.startsWith('# ')) {
      blocks.push(
        <h3 className="md-h1" key={key++}>
          {renderInline(line.slice(2))}
        </h3>,
      )
      i++
      continue
    }
    if (line.startsWith('## ')) {
      blocks.push(
        <h4 className="md-h2" key={key++}>
          {renderInline(line.slice(3))}
        </h4>,
      )
      i++
      continue
    }

    if (line.startsWith('> ')) {
      blocks.push(
        <blockquote className="md-quote" key={key++}>
          {renderInline(line.slice(2))}
        </blockquote>,
      )
      i++
      continue
    }

    if (line.startsWith('- ')) {
      const items: ReactNode[] = []
      while (i < lines.length && lines[i].startsWith('- ')) {
        items.push(
          <li key={items.length}>{renderInline(lines[i].slice(2))}</li>,
        )
        i++
      }
      blocks.push(<ul className="md-ul" key={key++}>{items}</ul>)
      continue
    }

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

    blocks.push(
      <p className="md-p" key={key++}>
        {renderInline(line)}
      </p>,
    )
    i++
  }

  return <div className="md-body">{blocks}</div>
}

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

function SkillCard({
  skill,
  installed,
  onInstall,
  onUninstall,
  onOpen,
}: {
  skill: SkillItem
  installed: boolean
  onInstall: (s: SkillItem) => void
  onUninstall: (s: SkillItem) => void
  onOpen: (s: SkillItem) => void
}) {
  return (
    <Card
      className="skill-card anim-fade-in"
      size="small"
      hoverable
      onClick={() => onOpen(skill)}
    >
      <div className="skill-card-header">
        <Avatar icon={<GlobalOutlined />} className="skill-avatar" />
        <div className="skill-title-area">
          <Space size={6}>
            <Text strong className="skill-name">{skill.name}</Text>
            {installed && <Tag color="green">已安装</Tag>}
            {skill.feishuEnabled && (
              <Tooltip title="支持飞书推送">
                <BellOutlined className="skill-feishu-icon" />
              </Tooltip>
            )}
          </Space>
          <Space size={4}>
            <Text className="skill-author"><UserOutlined /> {skill.author}</Text>
            <Text className="skill-downloads"><DownloadOutlined /> {skill.downloads}</Text>
          </Space>
        </div>
      </div>
      <Paragraph className="skill-desc">{skill.description}</Paragraph>
      <div className="skill-tags">
        {skill.tags.map((tag) => (
          <Tag key={tag} className="skill-tag">{tag}</Tag>
        ))}
      </div>
      <div className="skill-actions" onClick={(e) => e.stopPropagation()}>
        {installed ? (
          <Button
            type="default"
            size="small"
            icon={<DeleteOutlined />}
            onClick={() => onUninstall(skill)}
            className="press"
          >
            卸载
          </Button>
        ) : (
          <Button
            type="primary"
            size="small"
            icon={<DownloadOutlined />}
            onClick={() => onInstall(skill)}
            className="press"
          >
            安装
          </Button>
        )}
      </div>
    </Card>
  )
}

function SkillsPage() {
  const [skills, setSkills] = useState<SkillItem[]>([])
  const [installedIds, setInstalledIds] = useState<Set<number>>(new Set())
  const [activeTab, setActiveTab] = useState('community')
  const [searchText, setSearchText] = useState('')
  const [detailSkill, setDetailSkill] = useState<SkillItem | null>(null)
  const [feishuLoading, setFeishuLoading] = useState(false)
  const [installingId, setInstallingId] = useState<number | null>(null)
  const [loading, setLoading] = useState(false)
  const [notice, setNotice] = useState<{ type: 'success' | 'error'; msg: string } | null>(null)
  const [uploadModalOpen, setUploadModalOpen] = useState(false)
  const [uploadMode, setUploadMode] = useState<'package' | 'manual'>('package')
  const [uploadForm] = Form.useForm<CreateSkillParams>()
  const [uploading, setUploading] = useState(false)
  const [tagInput, setTagInput] = useState<string[]>([])
  // ZIP 上传相关状态
  const [packageFile, setPackageFile] = useState<File | null>(null)
  const [packageParsing, setPackageParsing] = useState(false)
  const [packagePreview, setPackagePreview] = useState<{
    name: string
    description: string
    author: string
    tags: string[]
    overview: string
    content: string
    version?: string
    fileCount?: number
    sizeBytes?: number
    skillType?: string
  } | null>(null)
  const [downloadingId, setDownloadingId] = useState<number | null>(null)

  const showNotice = (type: 'success' | 'error', msg: string) => {
    setNotice({ type, msg })
    setTimeout(() => setNotice(null), 3000)
  }

  const loadSkills = useCallback(async (keyword?: string) => {
    setLoading(true)
    try {
      const [all, installed] = await Promise.all([
        keyword ? searchSkills(keyword) : listSkills(),
        listInstalledSkills(),
      ])
      setSkills(all)
      setInstalledIds(new Set(installed.map((s) => s.id)))
    } catch {
      showNotice('error', '加载 Skill 列表失败，请检查后端服务')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    loadSkills()
  }, [loadSkills])

  const handleSearch = (value: string) => {
    setSearchText(value)
    loadSkills(value)
  }

  const handleInstall = async (skill: SkillItem) => {
    if (installedIds.has(skill.id)) return
    setInstallingId(skill.id)
    try {
      const msg = await installSkill(skill.id)
      setInstalledIds((prev) => new Set(prev).add(skill.id))
      const all = await listSkills()
      setSkills(all)
      message.success(msg || `已安装 ${skill.name}`)
      if (detailSkill && detailSkill.id === skill.id) {
        const updated = all.find((s) => s.id === skill.id)
        if (updated) setDetailSkill(updated)
      }
    } catch {
      message.error(`安装 ${skill.name} 失败`)
    } finally {
      setInstallingId(null)
    }
  }

  const handleUninstall = async (skill: SkillItem) => {
    setInstallingId(skill.id)
    try {
      const msg = await uninstallSkill(skill.id)
      setInstalledIds((prev) => {
        const next = new Set(prev)
        next.delete(skill.id)
        return next
      })
      const all = await listSkills()
      setSkills(all)
      message.success(msg || `已卸载 ${skill.name}`)
      if (detailSkill && detailSkill.id === skill.id) {
        const updated = all.find((s) => s.id === skill.id)
        if (updated) setDetailSkill(updated)
      }
    } catch {
      message.error(`卸载 ${skill.name} 失败`)
    } finally {
      setInstallingId(null)
    }
  }

  // 关闭上传弹窗时清空 ZIP 相关状态
  const closeUploadModal = () => {
    setUploadModalOpen(false)
    setPackageFile(null)
    setPackagePreview(null)
    setUploadMode('package')
    uploadForm.resetFields()
    setTagInput([])
  }

  // ZIP 文件选择回调:选择后立即预解析,展示元信息供用户确认
  const handlePackageSelect = async (file: File) => {
    setPackageFile(file)
    setPackagePreview(null)
    setPackageParsing(true)
    try {
      const parsed = await parseSkillPackage(file)
      setPackagePreview({
        name: parsed.name,
        description: parsed.description,
        author: parsed.author,
        tags: parsed.tags,
        overview: parsed.overview,
        content: parsed.content,
        version: parsed.version,
        fileCount: parsed.fileCount,
        sizeBytes: parsed.sizeBytes,
        skillType: parsed.skillType,
      })
    } catch (err: any) {
      const msg = err?.response?.data?.message || err?.message || '解析失败'
      message.error(`ZIP 解析失败: ${msg}`)
      setPackageFile(null)
    } finally {
      setPackageParsing(false)
    }
    return false // 阻止 antd Upload 自动上传
  }

  // 移除已选 ZIP
  const handlePackageRemove = () => {
    setPackageFile(null)
    setPackagePreview(null)
  }

  // 提交上传:根据模式走不同分支
  const handleUpload = async () => {
    try {
      if (uploadMode === 'package') {
        // 压缩包模式:必须有选中文件且预解析成功
        if (!packageFile) {
          message.warning('请先选择 ZIP 压缩包')
          return
        }
        if (!packagePreview) {
          message.warning('请等待 ZIP 解析完成')
          return
        }
        setUploading(true)
        await uploadSkillPackage(packageFile)
        message.success(`已上传 ${packagePreview.name}`)
        closeUploadModal()
        loadSkills(searchText)
      } else {
        // 手动模式:走原有 createSkill
        const values = await uploadForm.validateFields()
        setUploading(true)
        const tagsStr = tagInput.join(',')
        await createSkill({ ...values, tags: tagsStr })
        message.success('上传成功')
        closeUploadModal()
        loadSkills(searchText)
      }
    } catch (err: any) {
      if (err?.errorFields) return // 表单校验失败,antd 自动提示
      const msg = err?.response?.data?.message || err?.message || '上传失败'
      message.error(msg)
    } finally {
      setUploading(false)
    }
  }

  // 下载 Skill 压缩包
  const handleDownload = async (skill: SkillItem) => {
    setDownloadingId(skill.id)
    try {
      await downloadSkillPackage(skill.id, skill.name, skill.version)
      message.success(`已开始下载 ${skill.name}`)
    } catch (err: any) {
      const msg = err?.response?.data?.message || err?.message || '下载失败'
      message.error(msg)
    } finally {
      setDownloadingId(null)
    }
  }

  const filteredSkills = skills.filter(
    (s) =>
      !searchText ||
      s.name.toLowerCase().includes(searchText.toLowerCase()) ||
      s.description.toLowerCase().includes(searchText.toLowerCase()),
  )

  const communitySkills = filteredSkills
  const installedSkills = filteredSkills.filter((s) => installedIds.has(s.id))

  const isInstalled = (id: number) => installedIds.has(id)

  return (
    <div className="skills-page">
      {notice && (
        <Alert
          message={notice.msg}
          type={notice.type}
          showIcon
          closable
          onClose={() => setNotice(null)}
          className="anim-fade-in"
        />
      )}
      <Card className="skills-hero-card anim-fade-in">
        <div className="skills-hero-content">
          <div className="skills-hero-icon">
            <TeamOutlined />
          </div>
          <div>
            <Title level={4} className="skills-hero-title">Skill 社区</Title>
            <Paragraph className="skills-hero-desc">
              发现并安装社区 Skill，也可以上传自己的 Skill 供他人使用。
            </Paragraph>
          </div>
        </div>
      </Card>

      <Card className="skills-main-card anim-fade-in">
        <div className="skills-toolbar">
          <Search
            placeholder="搜索 Skill 名称、描述或标签"
            allowClear
            onSearch={handleSearch}
            onChange={(e) => {
              if (!e.target.value) handleSearch('')
            }}
            className="skills-search"
            prefix={<SearchOutlined />}
          />
          <Button icon={<ReloadOutlined />} onClick={() => loadSkills(searchText)} loading={loading} className="press">
            刷新
          </Button>
          <Button type="primary" icon={<UploadOutlined />} className="press" onClick={() => setUploadModalOpen(true)}>
            上传我的 Skill
          </Button>
        </div>

        <Spin spinning={loading}>
          <Tabs activeKey={activeTab} onChange={setActiveTab} className="skills-tabs">
            <TabPane tab={<span><GlobalOutlined /> 社区 ({communitySkills.length})</span>} key="community">
              <List
                grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
                dataSource={communitySkills}
                renderItem={(skill) => (
                  <List.Item>
                    <SkillCard
                      skill={skill}
                      installed={isInstalled(skill.id)}
                      onInstall={handleInstall}
                      onUninstall={handleUninstall}
                      onOpen={setDetailSkill}
                    />
                  </List.Item>
                )}
                locale={{ emptyText: '暂无匹配 Skill' }}
              />
            </TabPane>
            <TabPane tab={<span><StarOutlined /> 已安装 ({installedSkills.length})</span>} key="installed">
              <List
                grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
                dataSource={installedSkills}
                renderItem={(skill) => (
                  <List.Item>
                    <SkillCard
                      skill={skill}
                      installed={true}
                      onInstall={handleInstall}
                      onUninstall={handleUninstall}
                      onOpen={setDetailSkill}
                    />
                  </List.Item>
                )}
                locale={{ emptyText: '尚未安装任何 Skill' }}
              />
            </TabPane>
          </Tabs>
        </Spin>
      </Card>

      <Modal
        title="上传我的 Skill"
        open={uploadModalOpen}
        onOk={handleUpload}
        onCancel={closeUploadModal}
        confirmLoading={uploading}
        width={720}
        okText="上传"
        cancelText="取消"
        destroyOnClose
      >
        {/* 上传模式切换 */}
        <div className="upload-mode-switch">
          <Segmented
            value={uploadMode}
            onChange={(v) => setUploadMode(v as 'package' | 'manual')}
            options={[
              { label: 'ZIP 压缩包', value: 'package', icon: <FileZipOutlined /> },
              { label: '手动填写', value: 'manual', icon: <EditOutlined /> },
            ]}
          />
        </div>

        {uploadMode === 'package' ? (
          /* ZIP 压缩包上传模式 */
          <div className="upload-package-area">
            <Upload.Dragger
              accept=".zip"
              multiple={false}
              showUploadList={false}
              beforeUpload={(file) => {
                // 防御:只允许 zip
                const isZip = file.name.toLowerCase().endsWith('.zip') || file.type === 'application/zip'
                if (!isZip) {
                  message.error('只支持 ZIP 格式压缩包')
                  return Upload.LIST_IGNORE
                }
                // 限制大小 10MB
                if (file.size > 10 * 1024 * 1024) {
                  message.error('压缩包不能超过 10MB')
                  return Upload.LIST_IGNORE
                }
                handlePackageSelect(file as unknown as File)
                return false
              }}
            >
              {packageFile ? (
                <div className="upload-package-selected">
                  <FileZipOutlined className="upload-package-icon" />
                  <div className="upload-package-info">
                    <Text strong>{packageFile.name}</Text>
                    <Text type="secondary">{(packageFile.size / 1024).toFixed(1)} KB</Text>
                  </div>
                  <Button type="link" danger size="small" onClick={(e) => { e.stopPropagation(); handlePackageRemove() }}>
                    移除
                  </Button>
                </div>
              ) : (
                <>
                  <p className="ant-upload-drag-icon"><InboxOutlined /></p>
                  <p className="ant-upload-text">点击或拖拽 ZIP 压缩包到此区域上传</p>
                  <p className="ant-upload-hint">
                    压缩包必须包含 <code>SKILL.md</code>,可通过 YAML frontmatter 定义元信息
                  </p>
                  <p className="ant-upload-hint">
                    支持的文件类型: md / txt / json / yaml / yml / py / js / ts / sh
                  </p>
                  <p className="ant-upload-hint">单个压缩包 ≤ 10MB,解压后总大小 ≤ 50MB,文件数 ≤ 100</p>
                </>
              )}
            </Upload.Dragger>

            {/* 预解析中 */}
            {packageParsing && (
              <div className="upload-package-parsing">
                <Spin /> <Text type="secondary">正在解析 SKILL.md...</Text>
              </div>
            )}

            {/* 预解析结果 */}
            {packagePreview && (
              <div className="upload-package-preview">
                <Alert
                  type="success"
                  showIcon
                  message="解析成功"
                  description={
                    <Space direction="vertical" size={4}>
                      <Text><strong>名称:</strong> {packagePreview.name}</Text>
                      <Text><strong>描述:</strong> {packagePreview.description}</Text>
                      <Text><strong>作者:</strong> {packagePreview.author}</Text>
                      {packagePreview.tags.length > 0 && (
                        <Text><strong>标签:</strong> {packagePreview.tags.join(', ')}</Text>
                      )}
                      <Space size={12}>
                        {packagePreview.version && (
                          <Text type="secondary">版本: {packagePreview.version}</Text>
                        )}
                        {packagePreview.fileCount != null && (
                          <Text type="secondary">文件数: {packagePreview.fileCount}</Text>
                        )}
                        {packagePreview.sizeBytes != null && (
                          <Text type="secondary">解压大小: {(packagePreview.sizeBytes / 1024).toFixed(1)} KB</Text>
                        )}
                        {packagePreview.skillType && (
                          <Text type="secondary">类型: {packagePreview.skillType}</Text>
                        )}
                      </Space>
                    </Space>
                  }
                />
              </div>
            )}
          </div>
        ) : (
          /* 手动填写模式(原有逻辑) */
          <Form form={uploadForm} layout="vertical">
            <Form.Item name="name" label="技能名称" rules={[{ required: true, message: '请输入名称' }]}>
              <Input placeholder="例如：数据可视化助手" />
            </Form.Item>
            <Form.Item name="description" label="简短描述" rules={[{ required: true, message: '请输入描述' }]}>
              <Input placeholder="一句话说明这个 Skill 能做什么" />
            </Form.Item>
            <Form.Item label="标签" required>
              <Select
                mode="tags"
                placeholder="输入标签后回车"
                value={tagInput}
                onChange={setTagInput}
                style={{ width: '100%' }}
              />
            </Form.Item>
            <Form.Item name="systemPrompt" label="能力说明 (System Prompt)" rules={[{ required: true }]}>
              <TextArea
                rows={3}
                placeholder="告诉 AI 何时以及如何使用此 Skill，例如：当用户需要数据可视化时，自动调用此技能生成图表..."
              />
            </Form.Item>
            <Form.Item name="overview" label="能力简介">
              <TextArea rows={2} placeholder="简要介绍技能能力" />
            </Form.Item>
            <Form.Item name="content" label="详细说明 (Markdown)" rules={[{ required: true }]}>
              <TextArea rows={4} placeholder="详细文档，支持 Markdown 格式" />
            </Form.Item>
            <Form.Item name="example" label="使用示例">
              <TextArea rows={2} placeholder="例如：帮我把这份销售数据画成柱状图" />
            </Form.Item>
          </Form>
        )}
      </Modal>

      <Drawer
        title={detailSkill ? detailSkill.name : ''}
        placement="right"
        open={!!detailSkill}
        onClose={() => setDetailSkill(null)}
        width={640}
        className="skill-detail-drawer"
        destroyOnClose
      >
        {detailSkill && (
          <div className="skill-detail-body">
            <div className="skill-detail-meta">
              <Space size={8}>
                <Tag className="skill-detail-author"><UserOutlined /> {detailSkill.author}</Tag>
                <Tag className="skill-detail-downloads"><DownloadOutlined /> {detailSkill.downloads}</Tag>
                {isInstalled(detailSkill.id) && <Tag color="green"><StarOutlined /> 已安装</Tag>}
                {detailSkill.feishuEnabled && (
                  <Tag color="green"><BellOutlined /> 飞书推送</Tag>
                )}
              </Space>
            </div>

            {detailSkill.systemPrompt && (
              <div className="skill-detail-section">
                <Text strong className="skill-detail-section-title">能力说明</Text>
                <Paragraph className="skill-detail-overview">{detailSkill.systemPrompt}</Paragraph>
              </div>
            )}

            <div className="skill-detail-section">
              <Text strong className="skill-detail-section-title">简介</Text>
              <Paragraph className="skill-detail-overview">{detailSkill.overview}</Paragraph>
            </div>

            <div className="skill-detail-section">
              <Text strong className="skill-detail-section-title">目录</Text>
              <List
                size="small"
                dataSource={detailSkill.catalog}
                renderItem={(item, idx) => (
                  <List.Item className="skill-detail-toc-item">
                    <Space>
                      <Text className="skill-detail-toc-index">{idx + 1}</Text>
                      <div>
                        <Text strong className="skill-detail-toc-title">{item.title}</Text>
                        <div className="skill-detail-toc-desc">{item.description}</div>
                      </div>
                    </Space>
                  </List.Item>
                )}
              />
            </div>

            <div className="skill-detail-section">
              <Text strong className="skill-detail-section-title">文档</Text>
              <MiniMarkdown source={detailSkill.content} />
            </div>

            {detailSkill.example && (
              <div className="skill-detail-section">
                <Text strong className="skill-detail-section-title">
                  <ExperimentOutlined /> 使用示例
                </Text>
                <div className="skill-detail-example">
                  <Text className="skill-detail-example-text">{detailSkill.example}</Text>
                </div>
              </div>
            )}

            <div className="skill-detail-actions">
              {isInstalled(detailSkill.id) ? (
                <Button
                  icon={<DeleteOutlined />}
                  onClick={() => handleUninstall(detailSkill)}
                  loading={installingId === detailSkill.id}
                  className="press"
                >
                  卸载
                </Button>
              ) : (
                <Button
                  type="primary"
                  icon={<DownloadOutlined />}
                  onClick={() => handleInstall(detailSkill)}
                  loading={installingId === detailSkill.id}
                  className="press"
                >
                  安装
                </Button>
              )}
              {detailSkill.feishuEnabled && (
                <Button
                  icon={<BellOutlined />}
                  loading={feishuLoading}
                  onClick={async () => {
                    setFeishuLoading(true)
                    try {
                      const text = `【AI-TDC Skill 订阅】${detailSkill.name}\n\n${detailSkill.overview}\n\n请在 AI-TDC 平台查看详情并配置定时任务。`
                      const result = await sendFeishuNotification(text)
                      if (result.code === 0) {
                        message.success('已推送到飞书')
                      } else {
                        message.error(result.message || '推送失败')
                      }
                    } catch {
                      message.error('飞书推送失败')
                    } finally {
                      setFeishuLoading(false)
                    }
                  }}
                  className="press"
                >
                  推送到飞书
                </Button>
              )}
              {/* 下载压缩包按钮:仅对 ZIP 上传方式入库的 Skill 显示 */}
              {detailSkill.fileCount != null && detailSkill.fileCount > 0 && (
                <Button
                  icon={<DownloadOutlined />}
                  loading={downloadingId === detailSkill.id}
                  onClick={() => handleDownload(detailSkill)}
                  className="press"
                >
                  下载压缩包
                </Button>
              )}
            </div>
          </div>
        )}
      </Drawer>
    </div>
  )
}

export default SkillsPage
