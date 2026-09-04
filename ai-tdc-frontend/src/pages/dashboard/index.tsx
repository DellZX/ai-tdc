import { useState, useEffect } from 'react'
import {
  Card,
  Button,
  Typography,
  Space,
  Modal,
  Select,
  DatePicker,
  Spin,
  Tag,
  message,
} from 'antd'
import {
  CustomerServiceOutlined,
  FileTextOutlined,
  UserAddOutlined,
  TrophyOutlined,
  ThunderboltOutlined,
  RocketOutlined,
  CommentOutlined,
  BookOutlined,
  DatabaseOutlined,
  TeamOutlined,
  MessageOutlined,
  BellOutlined,
  AimOutlined,
  ApartmentOutlined,
} from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import dayjs, { type Dayjs } from 'dayjs'
import { getMorningBrief, generateWeeklyReport, getOnboardingGuide } from '../../services/innovation'
import { searchSkills } from '../../services/skill'
import type { SkillItem } from '../../services/skill.data'
import { getErrorMessage } from '../../utils/error'
import { MiniMarkdown } from '../../components/MiniMarkdown'
import './dashboard.css'

const { Title, Paragraph } = Typography
const { RangePicker } = DatePicker

function DashboardPage() {
  const navigate = useNavigate()
  const [morningOpen, setMorningOpen] = useState(false)
  const [morningContent, setMorningContent] = useState('')
  const [morningLoading, setMorningLoading] = useState(false)
  const [morningDate, setMorningDate] = useState('')

  const [weeklyOpen, setWeeklyOpen] = useState(false)
  const [weeklyContent, setWeeklyContent] = useState('')
  const [weeklyLoading, setWeeklyLoading] = useState(false)
  const [dateRange, setDateRange] = useState<[Dayjs, Dayjs]>([dayjs().subtract(7, 'day'), dayjs()])

  const [guideOpen, setGuideOpen] = useState(false)
  const [guideContent, setGuideContent] = useState('')
  const [guideLabel, setGuideLabel] = useState('')
  const [guideLoading, setGuideLoading] = useState(false)
  const [selectedTopic, setSelectedTopic] = useState('ai-tdc')

  const [leaderboard, setLeaderboard] = useState<SkillItem[]>([])
  const [leaderboardLoading, setLeaderboardLoading] = useState(false)

  useEffect(() => {
    setLeaderboardLoading(true)
    searchSkills('')
      .then((skills) => setLeaderboard(skills.slice(0, 10)))
      .catch(() => {})
      .finally(() => setLeaderboardLoading(false))
  }, [])

  const handleGetMorning = async () => {
    setMorningLoading(true)
    setMorningOpen(true)
    try {
      const data = await getMorningBrief()
      setMorningContent(data.content)
      setMorningDate(data.date)
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '生成失败'))
      setMorningOpen(false)
    } finally {
      setMorningLoading(false)
    }
  }

  const handleGenerateWeekly = async () => {
    if (!dateRange || dateRange.length !== 2) {
      message.warning('请选择日期范围')
      return
    }
    setWeeklyLoading(true)
    setWeeklyOpen(true)
    setWeeklyContent('')
    try {
      // 后端周报接口仅接受 topic,把选中的区间拼成主题传入,避免未知字段 400
      const data = await generateWeeklyReport(
        `${dateRange[0].format('YYYY-MM-DD')} 至 ${dateRange[1].format('YYYY-MM-DD')}`
      )
      setWeeklyContent(data.content)
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '生成失败'))
      setWeeklyOpen(false)
    } finally {
      setWeeklyLoading(false)
    }
  }

  const handleGetGuide = async () => {
    setGuideLoading(true)
    setGuideOpen(true)
    setGuideContent('')
    try {
      const data = await getOnboardingGuide(selectedTopic)
      setGuideContent(data.content)
      setGuideLabel(data.topicLabel)
    } catch (e: unknown) {
      message.error(getErrorMessage(e, '获取失败'))
      setGuideOpen(false)
    } finally {
      setGuideLoading(false)
    }
  }

  const quickEntries = [
    { icon: <BookOutlined />, label: '知识库', path: '/knowledge' },
    { icon: <TeamOutlined />, label: 'Skill市场', path: '/skills' },
    { icon: <DatabaseOutlined />, label: '数据沙箱', path: '/workspace' },
    { icon: <MessageOutlined />, label: '新建对话', path: '/chat' },
  ]

  const comingSoon = [
    { name: '协作批注', icon: <CommentOutlined /> },
    { name: '个人驾驶舱', icon: <AimOutlined /> },
    { name: '数据告警', icon: <BellOutlined /> },
    { name: 'Skill编排', icon: <ApartmentOutlined /> },
  ]

  return (
    <div className="dashboard-page">
      <div className="dashboard-header">
        <Title level={3}>工作台</Title>
        <Paragraph type="secondary">AI-TDC 智能工作台，一站式音乐行业AI服务</Paragraph>
      </div>

      <div className="dashboard-grid">
        <Card
          className="dashboard-card"
          title={<span><CustomerServiceOutlined className="card-icon morning" />音乐早报</span>}
        >
          <div className="card-desc">
            每天想快速了解行业发生了什么？点击后 AI 自动汇总昨日热歌榜、抖音热门BGM、
            行业大事，生成一份 5 分钟可读完的早报。
          </div>
          <div className="card-action">
            <Button type="primary" onClick={handleGetMorning}>生成今日早报</Button>
          </div>
        </Card>

        <Card
          className="dashboard-card"
          title={<span><FileTextOutlined className="card-icon weekly" />AI周报</span>}
        >
          <div className="card-desc">
            不知道周报写什么？选好日期范围，AI 汇总你这段时间用过的 AI 工具和数据查询记录，
            自动生成一份工作周报初稿，可直接复制使用。
          </div>
          <Space direction="vertical" style={{ width: '100%' }}>
            <RangePicker value={dateRange} onChange={(dates) => dates && setDateRange(dates as [Dayjs, Dayjs])} style={{ width: '100%' }} />
            <Button type="primary" onClick={handleGenerateWeekly} loading={weeklyLoading}>生成周报</Button>
          </Space>
        </Card>

        <Card
          className="dashboard-card"
          title={<span><UserAddOutlined className="card-icon onboarding" />新人导师</span>}
        >
          <div className="card-desc">
            刚入职不知道从哪下手？选一个主题，AI 导师为你整理该业务的入门指南、
            常用功能和上手路径。
          </div>
          <Space direction="vertical" style={{ width: '100%' }}>
            <Select
              value={selectedTopic}
              onChange={setSelectedTopic}
              options={[
                { label: 'AI-TDC智能助手', value: 'ai-tdc' },
                { label: 'TDC系统使用', value: 'tdc' },
                { label: '版权业务流程', value: 'copyright' },
                { label: '营销推广', value: 'marketing' },
              ]}
              style={{ width: '100%' }}
            />
            <Button type="primary" onClick={handleGetGuide} loading={guideLoading}>获取指引</Button>
          </Space>
        </Card>

        <Card
          className="dashboard-card"
          title={<span><TrophyOutlined className="card-icon leaderboard" />Skill贡献榜</span>}
        >
          <div className="card-desc">社区最受欢迎的Skill技能Top10</div>
          {leaderboardLoading ? (
            <div style={{ textAlign: 'center', padding: 24 }}><Spin /></div>
          ) : (
            <div className="leaderboard-list">
              {leaderboard.slice(0, 5).map((skill, idx) => (
                <div key={skill.id} className="leaderboard-item">
                  <div className={`leaderboard-rank ${idx < 3 ? `top${idx + 1}` : ''}`}>{idx + 1}</div>
                  <div className="leaderboard-info">
                    <div className="leaderboard-name">{skill.name}</div>
                    <div className="leaderboard-author">{skill.author}</div>
                  </div>
                  <div className="leaderboard-downloads">{skill.downloads} 下载</div>
                </div>
              ))}
            </div>
          )}
        </Card>

        <Card
          className="dashboard-card"
          title={<span><ThunderboltOutlined className="card-icon quick" />快捷入口</span>}
        >
          <div className="card-desc">快速跳转到常用功能模块</div>
          <div className="quick-entry-grid">
            {quickEntries.map((entry) => (
              <div key={entry.path} className="quick-entry-item" onClick={() => navigate(entry.path)}>
                {entry.icon}
                <span>{entry.label}</span>
              </div>
            ))}
          </div>
        </Card>

        <Card
          className="dashboard-card"
          title={<span><RocketOutlined className="card-icon coming" />更多功能</span>}
        >
          <div className="card-desc">更多创新功能开发中，敬请期待</div>
          <div className="coming-soon-list">
            {comingSoon.map((item) => (
              <div key={item.name} className="coming-soon-item">
                <Space>{item.icon}<span>{item.name}</span></Space>
                <Tag color="default">敬请期待</Tag>
              </div>
            ))}
          </div>
        </Card>
      </div>

      <Modal
        title={`音乐早报 - ${morningDate}`}
        open={morningOpen}
        onCancel={() => setMorningOpen(false)}
        footer={null}
        width={700}
      >
        {morningLoading ? (
          <div style={{ textAlign: 'center', padding: 48 }}><Spin tip="生成中..." /></div>
        ) : (
          <MiniMarkdown source={morningContent} />
        )}
      </Modal>

      <Modal
        title="AI周报"
        open={weeklyOpen}
        onCancel={() => setWeeklyOpen(false)}
        footer={null}
        width={700}
      >
        {weeklyLoading && !weeklyContent ? (
          <div style={{ textAlign: 'center', padding: 48 }}><Spin tip="生成中..." /></div>
        ) : (
          <MiniMarkdown source={weeklyContent} />
        )}
      </Modal>

      <Modal
        title={`新人导师 - ${guideLabel}`}
        open={guideOpen}
        onCancel={() => setGuideOpen(false)}
        footer={null}
        width={700}
      >
        {guideLoading && !guideContent ? (
          <div style={{ textAlign: 'center', padding: 48 }}><Spin tip="生成中..." /></div>
        ) : (
          <MiniMarkdown source={guideContent} />
        )}
      </Modal>
    </div>
  )
}

export default DashboardPage
