import { useState, useEffect } from 'react'
import { Alert, Button, Form, Input, Typography, Segmented } from 'antd'
import { MailOutlined, SafetyCertificateOutlined, LockOutlined } from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import { login, sendCaptcha, localLogin } from '../../services/auth'
import './login.css'

const { Title, Text } = Typography

type LoginMode = 'password' | 'captcha'

function LoginPage() {
  const navigate = useNavigate()
  const [form] = Form.useForm()
  const [loading, setLoading] = useState(false)
  const [captchaLoading, setCaptchaLoading] = useState(false)
  const [loginError, setLoginError] = useState('')
  const [countdown, setCountdown] = useState(0)
  const [mode, setMode] = useState<LoginMode>('password')

  useEffect(() => {
    let timer: ReturnType<typeof setInterval>
    if (countdown > 0) {
      timer = setInterval(() => {
        setCountdown((c) => c - 1)
      }, 1000)
    }
    return () => {
      if (timer) clearInterval(timer)
    }
  }, [countdown])

  const handleSendCaptcha = async () => {
    let email = form.getFieldValue('email')
    if (!email) {
      form.setFields([{ name: 'email', errors: ['请输入邮箱'] }])
      return
    }
    email = email.trim()
    if (!email.includes('@')) {
      email += '@taihe.com'
    }
    setCaptchaLoading(true)
    try {
      await sendCaptcha(email)
      setCountdown(60)
    } catch (err) {
      const errData = (err as { response?: { data?: { message?: string } } })?.response?.data
      setLoginError(errData?.message || '验证码发送失败')
    } finally {
      setCaptchaLoading(false)
    }
  }

  const handleSubmit = async (values: { email: string; captcha?: string; password?: string }) => {
    let email = values.email.trim()
    if (!email.includes('@')) {
      email += '@taihe.com'
    }
    setLoading(true)
    setLoginError('')
    try {
      let result
      if (mode === 'password') {
        result = await localLogin(email, values.password || '')
      } else {
        result = await login(email, values.captcha || '')
      }
      localStorage.setItem('token', result.accessToken)
      navigate('/')
    } catch (err) {
      const errData = (err as { response?: { data?: { message?: string } } })?.response?.data
      setLoginError(errData?.message || '登录失败')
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

        <Segmented
          block
          value={mode}
          onChange={(v) => setMode(v as LoginMode)}
          options={[
            { label: '密码登录', value: 'password' },
            { label: '验证码登录', value: 'captcha' },
          ]}
          style={{ marginBottom: 24 }}
        />

        <Form
          form={form}
          onFinish={handleSubmit}
          className="login-form"
          size="large"
          initialValues={{ email: 'fanzongxuan@taihe.com' }}
        >
          <Form.Item
            name="email"
            rules={[
              { required: true, message: '请输入邮箱' },
              {
                validator: (_, value) => {
                  if (!value) return Promise.resolve()
                  const email = value.trim()
                  if (email.includes('@') && !email.endsWith('@taihe.com')) {
                    return Promise.reject(new Error('邮箱后缀必须是 @taihe.com'))
                  }
                  return Promise.resolve()
                },
              },
            ]}
          >
            <Input
              prefix={<MailOutlined className="login-input-icon" />}
              placeholder="邮箱地址（可省略 @taihe.com）"
              autoComplete="email"
              className="login-input"
            />
          </Form.Item>

          {mode === 'password' ? (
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
          ) : (
            <Form.Item
              name="captcha"
              rules={[{ required: true, message: '请输入验证码' }]}
            >
              <div style={{ display: 'flex', gap: 8 }}>
                <Input
                  prefix={<SafetyCertificateOutlined className="login-input-icon" />}
                  placeholder="验证码"
                  className="login-input"
                  style={{ flex: 1 }}
                />
                <Button
                  onClick={handleSendCaptcha}
                  disabled={countdown > 0}
                  loading={captchaLoading}
                  style={{ minWidth: 120 }}
                >
                  {countdown > 0 ? `${countdown}s 后重发` : '获取验证码'}
                </Button>
              </div>
            </Form.Item>
          )}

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
          <Text>{mode === 'password' ? '本地密码登录 · 无需验证码' : '邮箱验证码登录 · 与 TDC 平台账号一致'}</Text>
        </div>
      </div>
    </div>
  )
}

export default LoginPage
