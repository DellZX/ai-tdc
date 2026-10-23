-- =====================================================================
-- ai_td_tool_registry 工具描述语义修正 (PG ai_tdc 库执行)
-- 背景: 工具注册表 id 511-612 共 102 行 (copyright-kpi / dmh-access /
--       douyin-monitor / ssp / showstart / task-center / tme-compare 等
--       16 个模块) 经逐条审查,其中 8 条描述语义不清晰,需修正:
--   #511  生造词「点图」→「点播」(接口返回 CopyrightCenterKpiOwnerPointVo,
--         实为权益人维度点播明细,已经 CopyrightCenterKpiController 核实)
--   #531  「帮你定位下滑的原因」夸大——接口只返回汇总统计,不能归因
--   #553  「按第三方编码」含糊 → 明确为「网易歌曲ID(third_code)」
--   #557  第一人称「我在做…帮我判断」视角混乱 → 统一为「想知道…用这个接口」句式
--   #569  「TSID(网易侧曲目唯一标识)」语义错误——代码核实 checkTsid 走
--         albumTrackService.getByAssetId(tsid) 且要求 status=1,
--         TSID 实为曲库曲目资产ID(asset_id)
--   #577  末尾缝合痕迹「。。本接口专用于查询…all-user」双句号+冗余重复 → 删除
--   #581  第一人称「我想把…」视角混乱 → 统一句式
--   #606  「标记年度下滑口径」含糊 → 对齐真实参数 year_decline / parent_task_id
-- 定位: WHERE id + tool_name 双条件(防 id 漂移),幂等可重跑;
--       source=manual 的行自动同步不会覆盖,改完即持久
-- 重嵌: 每条 UPDATE 同步置 embedding = NULL,
--       ai-tdc 启动/补嵌任务(listEnabledMissingEmbedding)会自动重建向量;
--       执行后重启测试 ai-tdc(或触发工具同步)一次即可
-- 依据: ToolRegistryStore.updateEditable 同款模式(description 改写必清 embedding)
-- =====================================================================

-- #511 版权KPI 权益人点播明细 (原「点图」为生造词)
UPDATE ai_td_tool_registry
SET description = '查询版权KPI中心按权益人（owner）维度拆分的点播明细，可看某位版权方或权益人名下歌曲在各平台的点播表现。支持按起止月份、业务线、内容来源、发行年份筛选，并可通过 CP、子 CP、权益人 ID 定位，帮版权运营与商务判断谁家曲库表现好、该给谁多分预算。',
    embedding = NULL, updated_at = CURRENT_TIMESTAMP
WHERE id = 511 AND tool_name = 'tdc_get_center_data_backend_copyright_kpi_center_kpi_detail_owner_points';

-- #531 抖音监控统计 (接口只返回统计,不能"定位原因",改为"发现异常波动")
UPDATE ai_td_tool_registry
SET description = '想知道本周抖音重点监控的歌曲、达人和话题大盘是不是掉量了？这个接口拉取抖音监控的发布量、互动量、播放量总量及环比涨跌，帮你快速发现互动量或播放量的异常波动，复盘抖音投放与推广效果，判断监控覆盖是否到位。',
    embedding = NULL, updated_at = CURRENT_TIMESTAMP
WHERE id = 531 AND tool_name = 'tdc_get_center_data_backend_douyin_monitor_statistics';

-- #553 网易爬虫趋势指数 (「第三方编码」→ 明确 third_code 含义)
UPDATE ai_td_tool_registry
SET description = '想知道网易云音乐上某首歌最近的热度是涨还是跌时用这个接口，传入网易歌曲ID（third_code）即可拉取爬虫采集的趋势指数序列，帮你判断歌曲在网易云的热度走势、做榜单监控、对比不同歌曲的上升势头，并复盘宣发投放后的效果变化。',
    embedding = NULL, updated_at = CURRENT_TIMESTAMP
WHERE id = 553 AND tool_name = 'tdc_post_center_data_backend_netease_crawler_trend_index';

-- #557 网易外部榜单 (第一人称视角混乱 → 统一句式)
UPDATE ai_td_tool_registry
SET description = '想知道某首歌在网易外部榜单（如飙升榜、热歌榜等）上的排名与上榜表现时用这个接口：按歌曲 ID 拉取爬虫采集到的外部榜单信息，判断这首歌的榜单热度、排名变化和传播势头，辅助选歌与推广决策。',
    embedding = NULL, updated_at = CURRENT_TIMESTAMP
WHERE id = 557 AND tool_name = 'tdc_get_center_data_backend_netease_crawler_song_toplist_outer';

-- #569 TSID 校验 (原「网易侧曲目唯一标识」错误,代码核实为曲库 asset_id + 状态有效)
UPDATE ai_td_tool_registry
SET description = '在做曲目比对前校验某个 TSID（曲库曲目资产ID asset_id）是否真实有效：传入 TSID，接口返回其是否存在于曲库且状态有效，避免因 TSID 无效导致比对结果缺失或错配。常用于网易云音乐与抖音/TME 曲目比对前的前置校验，帮助分析师和运营快速排查脏数据、定位比对失败的曲目。',
    embedding = NULL, updated_at = CURRENT_TIMESTAMP
WHERE id = 569 AND tool_name = 'tdc_get_center_data_backend_lab_dmh_data_netease_check_tsid';

-- #577 SSP 合同用户全量 (删除末尾双句号+冗余缝合句)
UPDATE ai_td_tool_registry
SET description = '当需要盘点 SSP 业务里已建立合同关系的用户范围时，可调用本接口一次性拉取全部有合同关联的用户名单，用于合同覆盖率统计、签约用户分层与活跃度分析，也便于与版权、结算或 DMH 侧名单交叉比对，快速定位未签约或合同缺失的用户，为商务跟进和合同补录提供底表。',
    embedding = NULL, updated_at = CURRENT_TIMESTAMP
WHERE id = 577 AND tool_name = 'tdc_get_center_data_backend_lab_ssp_data_all_user';

-- #581 SSP 专辑详情导出 (第一人称视角混乱 → 统一句式)
UPDATE ai_td_tool_registry
SET description = '导出秀动核心歌曲的专辑详情明细用于复盘：按 UPC、数据来源和起止日期拉取专辑名称、艺人、制作成本、曲目数，以及该时间段内的播放量和播放天数，用来评估专辑投放效果、核算成本回收与流量表现，支持落表后做专辑维度的播放趋势和 ROI 对比分析。',
    embedding = NULL, updated_at = CURRENT_TIMESTAMP
WHERE id = 581 AND tool_name = 'tdc_get_center_data_backend_lab_ssp_data_export_album_detail';

-- #606 任务中心新建任务 (对齐真实参数 type/file/year_decline/parent_task_id)
UPDATE ai_td_tool_registry
SET description = '在任务中心新建一条后台任务：提交任务名称和任务类型（type），可选上传任务附件、指定父任务（parent_task_id）或标记年度下滑统计口径（year_decline）；常用于创建榜单/传播分析任务并获取任务 ID，方便后续查看任务进度与结果。',
    embedding = NULL, updated_at = CURRENT_TIMESTAMP
WHERE id = 606 AND tool_name = 'tdc_post_center_data_backend_task_center_add';

-- ---------- 执行后核验 ----------
-- 应返回 8 行且 updated_at 为本次执行时间
-- SELECT id, tool_name, updated_at FROM ai_td_tool_registry WHERE id IN (511,531,553,557,569,577,581,606);
-- 补嵌完成后 embedding 应全部非空:
-- SELECT id FROM ai_td_tool_registry WHERE id IN (511,531,553,557,569,577,581,606) AND embedding IS NULL;
