import { useState } from 'react'
import { Layout, Menu } from 'antd'
import { Outlet, useLocation, useNavigate } from 'react-router-dom'
import {
  CustomerServiceOutlined,
  MessageOutlined,
  RobotOutlined,
  ApiOutlined,
  FileSearchOutlined,
  TeamOutlined,
} from '@ant-design/icons'
import './BasicLayout.css'

const { Sider, Content } = Layout

const menuItems = [
  { key: '/chat', icon: <MessageOutlined />, label: '对话' },
  { key: '/agent', icon: <RobotOutlined />, label: '智能体' },
  { key: '/music', icon: <CustomerServiceOutlined />, label: 'AI 音乐' },
  { key: '/knowledge', icon: <FileSearchOutlined />, label: '知识库' },
  { key: '/capabilities', icon: <ApiOutlined />, label: 'TDC 能力' },
  { key: '/skills', icon: <TeamOutlined />, label: 'Skill 社区' },
]

function BasicLayout() {
  const location = useLocation()
  const navigate = useNavigate()
  const [collapsed, setCollapsed] = useState(false)

  const firstSegment = location.pathname.split('/')[1] || 'chat'
  const selectedKey = `/${firstSegment}`

  return (
    <Layout className="app-layout" hasSider>
      <Sider
        width={220}
        breakpoint="lg"
        collapsedWidth="0"
        collapsible
        collapsed={collapsed}
        onCollapse={(value) => setCollapsed(value)}
        theme="dark"
        className="app-sider"
        trigger={null}
      >
        <div className="sider-inner">
          <div className="sider-header">
            <div className="logo">
              <span className="logo-mark" aria-hidden="true" />
              <span className="logo-text">AI-TDC</span>
            </div>
          </div>

          <nav className="sider-nav" aria-label="主导航">
            <Menu
              theme="dark"
              mode="inline"
              selectedKeys={[selectedKey]}
              items={menuItems}
              onClick={({ key }) => navigate(key)}
              className="sider-menu"
            />
          </nav>

          <div className="sider-footer">
            <button
              type="button"
              className="user-row press"
              onClick={() => navigate('/chat')}
            >
              <span className="user-avatar" aria-hidden="true">U</span>
              <span className="user-info">
                <span className="user-name">当前用户</span>
                <span className="user-role">Free</span>
              </span>
            </button>
          </div>
        </div>
      </Sider>

      <Layout className="app-main">
        <Content className="app-content">
          <div className="page-wrapper anim-fade-in">
            <Outlet />
          </div>
        </Content>
      </Layout>
    </Layout>
  )
}

export default BasicLayout
