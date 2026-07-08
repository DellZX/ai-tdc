import { useState } from 'react'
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
  message,
} from 'antd'
import {
  SearchOutlined,
  DownloadOutlined,
  UploadOutlined,
  GlobalOutlined,
  UserOutlined,
  StarOutlined,
  TeamOutlined,
} from '@ant-design/icons'
import './skills.css'

const { Title, Text, Paragraph } = Typography
const { TabPane } = Tabs
const { Search } = Input

interface SkillItem {
  id: string
  name: string
  description: string
  author: string
  downloads: number
  tags: string[]
  isPublic: boolean
  installed?: boolean
}

const MOCK_SKILLS: SkillItem[] = [
  {
    id: '1',
    name: 'algorithmic-art',
    description: '用 p5.js 创建算法艺术、流场和粒子系统。',
    author: 'community',
    downloads: 1280,
    tags: ['艺术', '生成'],
    isPublic: true,
  },
  {
    id: '2',
    name: 'chart-visualization',
    description: '根据数据自动选择最合适的图表类型并生成可视化图片。',
    author: 'aitdc',
    downloads: 3420,
    tags: ['数据', '图表'],
    isPublic: true,
    installed: true,
  },
  {
    id: '3',
    name: 'web-design-guidelines',
    description: '检查 UI 代码是否符合 Vercel Web Interface Guidelines。',
    author: 'vercel-labs',
    downloads: 890,
    tags: ['UI', '规范'],
    isPublic: true,
    installed: true,
  },
  {
    id: '4',
    name: 'emil-design-eng',
    description: 'Emil Kowalski 的 UI 动效与细节设计哲学。',
    author: 'emilkowalski',
    downloads: 2100,
    tags: ['动效', 'UI'],
    isPublic: true,
    installed: true,
  },
]

function SkillCard({ skill, onInstall }: { skill: SkillItem; onInstall: (s: SkillItem) => void }) {
  return (
    <Card className="skill-card anim-fade-in" size="small">
      <div className="skill-card-header">
        <Avatar icon={<GlobalOutlined />} className="skill-avatar" />
        <div className="skill-title-area">
          <Text strong className="skill-name">{skill.name}</Text>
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
      <div className="skill-actions">
        <Button
          type={skill.installed ? 'default' : 'primary'}
          size="small"
          icon={skill.installed ? <StarOutlined /> : <DownloadOutlined />}
          onClick={() => onInstall(skill)}
          className="press"
          disabled={skill.installed}
        >
          {skill.installed ? '已安装' : '安装'}
        </Button>
      </div>
    </Card>
  )
}

function SkillsPage() {
  const [skills, setSkills] = useState<SkillItem[]>(MOCK_SKILLS)
  const [activeTab, setActiveTab] = useState('community')
  const [searchText, setSearchText] = useState('')

  const handleInstall = (skill: SkillItem) => {
    setSkills((prev) =>
      prev.map((s) => (s.id === skill.id ? { ...s, installed: true } : s)),
    )
    message.success(`已安装 ${skill.name}`)
  }

  const filteredSkills = skills.filter(
    (s) =>
      s.name.toLowerCase().includes(searchText.toLowerCase()) ||
      s.description.toLowerCase().includes(searchText.toLowerCase()),
  )

  const communitySkills = filteredSkills.filter((s) => s.isPublic)
  const mySkills = filteredSkills.filter((s) => s.author === 'current-user')
  const installedSkills = filteredSkills.filter((s) => s.installed)

  return (
    <div className="skills-page">
      <Card className="skills-hero-card anim-fade-in">
        <div className="skills-hero-content">
          <div className="skills-hero-icon">
            <TeamOutlined />
          </div>
          <div>
            <Title level={4} className="skills-hero-title">Skill 社区</Title>
            <Paragraph className="skills-hero-desc">
              发现并安装社区 Skill,也可以上传自己的 Skill 供他人使用。
            </Paragraph>
          </div>
        </div>
      </Card>

      <Card className="skills-main-card anim-fade-in">
        <div className="skills-toolbar">
          <Search
            placeholder="搜索 Skill 名称或描述"
            allowClear
            onSearch={setSearchText}
            onChange={(e) => setSearchText(e.target.value)}
            className="skills-search"
            prefix={<SearchOutlined />}
          />
          <Button type="primary" icon={<UploadOutlined />} className="press">
            上传 Skill
          </Button>
        </div>

        <Tabs activeKey={activeTab} onChange={setActiveTab} className="skills-tabs">
          <TabPane tab={<span><GlobalOutlined /> 社区</span>} key="community">
            <List
              grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
              dataSource={communitySkills}
              renderItem={(skill) => (
                <List.Item>
                  <SkillCard skill={skill} onInstall={handleInstall} />
                </List.Item>
              )}
              locale={{ emptyText: '暂无匹配 Skill' }}
            />
          </TabPane>
          <TabPane tab={<span><StarOutlined /> 已安装</span>} key="installed">
            <List
              grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
              dataSource={installedSkills}
              renderItem={(skill) => (
                <List.Item>
                  <SkillCard skill={skill} onInstall={handleInstall} />
                </List.Item>
              )}
              locale={{ emptyText: '尚未安装任何 Skill' }}
            />
          </TabPane>
          <TabPane tab={<span><UserOutlined /> 我的</span>} key="mine">
            <List
              grid={{ gutter: 16, xs: 1, sm: 1, md: 2, lg: 2, xl: 3 }}
              dataSource={mySkills}
              renderItem={(skill) => (
                <List.Item>
                  <SkillCard skill={skill} onInstall={handleInstall} />
                </List.Item>
              )}
              locale={{ emptyText: '你还没有发布 Skill' }}
            />
          </TabPane>
        </Tabs>
      </Card>
    </div>
  )
}

export default SkillsPage
