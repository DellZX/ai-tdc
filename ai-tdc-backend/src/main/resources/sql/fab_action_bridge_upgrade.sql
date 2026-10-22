-- 三期内置功能点：找产品 / 找研发（human_bridge，目标人先配 mayifang，admin 可在管理抽屉改）
INSERT INTO ai_td_fab_action (action_key, name, icon, color, action_type, action_config, sort_order, enabled)
VALUES
    ('find-product', '找产品', 'CustomerServiceOutlined', '#1677ff', 'human_bridge',
     '{"openingMessage":"你好，我是咨询协调助手。想找产品同事聊聊？请先说说你想咨询什么，我帮你把问题整理成清单，确认后直接建群拉产品同事进来解答。","targetUserEmails":["mayifang@taihe.com"]}'::jsonb,
     3, 1),
    ('find-dev', '找研发', 'CodeOutlined', '#52c41a', 'human_bridge',
     '{"openingMessage":"你好，我是咨询协调助手。想找研发同事排查问题？请先说说遇到的情况和想问的问题，我帮你整理成清单，确认后直接建群拉研发同事进来解答。","targetUserEmails":["mayifang@taihe.com"]}'::jsonb,
     4, 1)
ON CONFLICT (action_key) WHERE is_deleted = 0 DO NOTHING;
