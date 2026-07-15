import { useState } from 'react'
import { Alert, Button, Form, Input, Typography } from 'antd'
import { UserOutlined, LockOutlined } from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import { login } from '../../services/auth'
import './login.css'

const { Title, Text } = Typography

function LoginPage() {
  const navigate = useNavigate()
  const [form] = Form.useForm()
  const [loading, setLoading] = useState(false)
  const [loginError, setLoginError] = useState('')

  const handleSubmit = async (values: { username: string; password: string }) => {
    setLoading(true)
    setLoginError('')
    try {
      const result = await login(values.username, values.password)
      localStorage.setItem('token', result.accessToken)
      navigate('/')
    } catch (err) {
      const errData = (err as { response?: { data?: { message?: string } } })?.response?.data
      setLoginError(errData?.message || '登录失败,请检查用户名或密码')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="login-page">
      <div className="login-content">
        <div className="login-header">
          <img src="/logo-small-red.png" alt="AI-TDC" className="login-logo" />
          <Title level={4} className="login-title">AI-TDC</Title>
          <Text className="login-subtitle">智能数据助手</Text>
        </div>

        {loginError && (
          <Alert
            message={loginError}
            type="error"
            showIcon
            closable
            onClose={() => setLoginError('')}
            style={{ marginBottom: 16, textAlign: 'left' }}
          />
        )}

        <Form
          form={form}
          onFinish={handleSubmit}
          className="login-form"
          size="large"
          initialValues={{ username: 'fanzongxuan', password: 'REDACTED_LOCAL_PASSWORD' }}
        >
          <Form.Item
            name="username"
            rules={[{ required: true, message: '请输入用户名' }]}
          >
            <Input
              prefix={<UserOutlined className="login-input-icon" />}
              placeholder="用户名（邮箱前缀或完整邮箱）"
              autoComplete="username"
              className="login-input"
            />
          </Form.Item>

          <Form.Item
            name="password"
            rules={[{ required: true, message: '请输入密码' }]}
          >
            <Input.Password
              prefix={<LockOutlined className="login-input-icon" />}
              placeholder="密码"
              autoComplete="current-password"
              className="login-input"
            />
          </Form.Item>

          <Button
            type="primary"
            htmlType="submit"
            size="large"
            loading={loading}
            block
            className="login-submit-btn"
          >
            登录
          </Button>
        </Form>

        <div className="login-footer">
          <Text>开发环境本地登录 · 用户名 fanzongxuan · 密码 REDACTED_LOCAL_PASSWORD</Text>
        </div>
      </div>
    </div>
  )
}

export default LoginPage
