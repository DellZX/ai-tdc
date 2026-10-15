# -*- coding: utf-8 -*-
import json

P = '/center-data/backend/track-mkt-kpi'

PLAT_Q = '数据来源，前端『数据来源』下拉筛选项；本模块播放数据仅来自两个平台，可选值：0(全部平台，默认)、3(网易云)、43(TME雷达)，传 0 时汇总两个平台数据；必填，非负整数。'
PLAT_D = '数据来源，指定统计该歌曲在哪个平台的营销表现；可选值：0(全部平台，默认)、3(网易云)、43(TME雷达)，传 0 时汇总两个平台数据；必填，非负整数。'
PLAT_E = '数据来源，指定导出该歌曲在哪个平台的营销 KPI 明细；可选值：0(全部平台，默认)、3(网易云)、43(TME雷达)，传 0 时汇总两个平台数据；必填，非负整数。'
YEAR_Q = '营销年份，前端『年份』筛选项，按歌曲开启营销日期所属年份过滤记录；4 位年份数字（如 2024），前端默认当前年份且不可选未来年份；必填。'
YEAR_QE = '营销年份，前端『年份』筛选项，按歌曲开启营销日期所属年份过滤导出记录；4 位年份数字（如 2024），前端默认当前年份且不可选未来年份；必填。'
YEAR_QP = '营销年份，前端『年份』筛选项，按歌曲开启营销日期所属年份过滤统计范围；4 位年份数字（如 2024），前端默认当前年份且不可选未来年份；必填。'
YEAR_M = '营销年份，管理列表按歌曲开启营销日期所属年份过滤；4 位年份数字，如 2024，前端默认当前年份；必填。'
YEAR_D = '营销年份，查询该歌曲此年度在指定平台的营销 KPI 明细；4 位年份数字，如 2024；必填。'
YEAR_ED = '营销年份，导出该歌曲此年度的营销 KPI 明细；4 位年份数字，如 2024，前端默认当前年份且不可选未来年份；必填。'
YEAR_BY = '营销年份，返回该歌曲此年份的营销 KPI 记录（编辑表单回显数据源）；4 位年份数字，如 2024；必填。'
TRACK_Q = '歌曲名称关键字，前端『歌曲名』筛选项，忽略大小写的包含匹配（模糊），如『晴天』；可选，不传返回全部歌曲。'
TRACK_E = '歌曲名称关键字，前端『歌曲名』筛选项，忽略大小写的包含匹配（模糊），如『晴天』；可选，不传导出全部歌曲。'
DEPT = '部门 ID，前端『部门』下拉筛选项，按歌曲归属部门精确过滤；可选值通过 query-dept 接口获取（部门字典），另有 0 表示『其它』（未划分部门）；可选，不传则不过滤部门。'
IDX = '营销轮次序号，前端『第几次营销』下拉项，从 0 开始（0 表示第 1 次营销）；取值范围 0 至营销轮次数减 1（轮次数用 get-mkt-date-range-cnt 接口返回的 cnt 查询），默认 0；必填，非负整数。'

def tsid_detail(kind):
    return '歌曲资产 ID，即 TSID（前端列表『TSID』列），要' + kind + '；取值来自列表接口返回的 asset_id 字段；必填。'

def tsid_form(kind):
    return '歌曲资产 ID，即 TSID（前端表单『歌曲TSID』），要查询的' + kind + '；取值来自列表接口返回的 asset_id 字段；必填。'

D = []

def e(tid, path, pd, changed, notes):
    D.append({'id': tid, 'path': path, 'param_desc': pd, 'changed': changed, 'notes': notes})

e(444, P + '/new/remove-acct-detail', {'asset_id': '歌曲资产 ID，即 TSID（前端列表『TSID』列），要清空投放账号明细的新歌；取值来自列表接口返回的 asset_id 字段；必填。'}, True, '补充 TSID 语义与取值来源')
e(440, P + '/new/remove-by-asset-id-arr', {'asset_id_arr': '要删除的新歌营销 KPI 记录对应的歌曲资产 ID（TSID）数组，取值来自列表接口返回的 asset_id 字段（前端从列表勾选），如 ["A123456789","B987654321"]；至少 1 个，一次批量删除；必填。'}, True, '补充 TSID 语义、取值来源与最小数量约束')
e(464, P + '/old/remove-acct-detail', {'asset_id': '歌曲资产 ID，即 TSID（前端列表『TSID』列），要清空投放账号明细的老歌；取值来自列表接口返回的 asset_id 字段；必填。'}, True, '补充 TSID 语义与取值来源')
e(460, P + '/old/remove-by-asset-id-arr', {'asset_id_arr': '要删除的老歌营销 KPI 记录对应的歌曲资产 ID（TSID）数组，取值来自列表接口返回的 asset_id 字段（前端从列表勾选），如 ["A123456789","B987654321"]；至少 1 个，一次批量删除；必填。'}, True, '补充 TSID 语义、取值来源与最小数量约束')
e(431, P + '/new/export-data', {'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_E}, True, 'plat_id 由 43 平台通用对照修正为本模块实际可选值 0/3/43，dept_id 补字典来源、track_name 补模糊匹配语义')
e(436, P + '/new/export-detail', {'idx': IDX, 'plat_id': PLAT_E, 'asset_id': tsid_detail('导出明细的新歌')}, True, 'idx 由『指标序号』修正为营销轮次序号并说明取值上限来源，plat_id 修正为 0/3/43')
e(430, P + '/new/export-year-data', {'year': YEAR_QE, 'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_E}, True, 'year 由错误的 object 类型修正为 4 位年份数字，plat_id 修正为 0/3/43，其余补全语义')
e(435, P + '/new/export-year-detail', {'year': YEAR_ED, 'plat_id': PLAT_E, 'asset_id': tsid_detail('导出年度明细的新歌')}, True, 'year 修正为 4 位年份数字，plat_id 修正为 0/3/43，asset_id 补 TSID 语义')
e(438, P + '/new/get-by-asset-id', {'year': YEAR_BY, 'asset_id': tsid_form('新歌')}, True, 'year 由错误的 object 类型修正为 4 位年份数字，asset_id 补 TSID 语义与取值来源')
e(434, P + '/new/get-detail', {'idx': IDX, 'plat_id': PLAT_D, 'asset_id': tsid_detail('查询明细的新歌')}, True, 'idx 修正为营销轮次序号语义并说明取值范围来源，plat_id 修正为 0/3/43')
e(433, P + '/new/get-mkt-date-range-cnt', {'asset_id': tsid_detail('统计营销轮次数的新歌')}, True, '补充 TSID 语义与返回值用途（cnt 即营销轮次数，可作 idx 参数取值上限）')
e(439, P + '/new/get-track-mkt-by-asset-id', {'asset_id': '歌曲资产 ID，即 TSID（前端表单『歌曲TSID』），返回该新歌的营销基础信息（各平台曲目映射、营销日期列表）；新增/编辑表单回显数据源；必填。'}, True, '补充 TSID 语义与接口用途（表单回显）')
e(432, P + '/new/get-year-detail', {'year': YEAR_D, 'plat_id': PLAT_D, 'asset_id': tsid_detail('查询年度明细的新歌')}, True, 'year 修正为 4 位年份数字，plat_id 修正为 0/3/43，asset_id 补 TSID 语义')
e(445, P + '/new/query-acct-detail', {'asset_id': '歌曲资产 ID，即 TSID（前端列表『TSID』列），返回该新歌的营销投放账号明细列表（参与类型、账号昵称、视频链接、报价、DOU+、账号类型）；必填。'}, True, '补充 TSID 语义与返回明细字段说明')
e(427, P + '/new/query-data', {'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'plat_id 修正为 0/3/43，dept_id 补字典来源，track_name 补模糊匹配语义')
e(437, P + '/new/query-mgt', {'year': YEAR_M, 'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'year 由错误的 object 类型修正为 4 位年份数字，plat_id 修正为 0/3/43')
e(429, P + '/new/query-prog', {'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'plat_id 修正为 0/3/43，dept_id 补字典来源，track_name 补模糊匹配语义')
e(426, P + '/new/query-year-data', {'year': YEAR_Q, 'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'year 由错误的 object 类型修正为 4 位年份数字，plat_id 修正为 0/3/43')
e(428, P + '/new/query-year-prog', {'year': YEAR_QP, 'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'year 由错误的 object 类型修正为 4 位年份数字，plat_id 修正为 0/3/43')
e(451, P + '/old/export-data', {'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_E}, True, 'plat_id 由 43 平台通用对照修正为 0/3/43，dept_id 补字典来源、track_name 补模糊匹配语义')
e(456, P + '/old/export-detail', {'idx': IDX, 'plat_id': PLAT_E, 'asset_id': tsid_detail('导出明细的老歌')}, True, 'idx 修正为营销轮次序号语义并说明取值上限来源，plat_id 修正为 0/3/43')
e(450, P + '/old/export-year-data', {'year': YEAR_QE, 'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_E}, True, 'year 修正为 4 位年份数字，plat_id 修正为 0/3/43，track_name 补模糊匹配语义')
e(455, P + '/old/export-year-detail', {'year': YEAR_ED, 'plat_id': PLAT_E, 'asset_id': tsid_detail('导出年度明细的老歌')}, True, 'year 修正为 4 位年份数字，plat_id 修正为 0/3/43，asset_id 补 TSID 语义')
e(458, P + '/old/get-by-asset-id', {'year': YEAR_BY, 'asset_id': tsid_form('老歌')}, True, 'year 由错误的年份区间对象修正为单个 4 位年份数字，asset_id 补 TSID 语义')
e(454, P + '/old/get-detail', {'idx': IDX, 'plat_id': PLAT_D, 'asset_id': tsid_detail('查询明细的老歌')}, True, 'idx 由『明细序号』修正为营销轮次序号并说明取值上限来源，plat_id 修正为 0/3/43')
e(453, P + '/old/get-mkt-date-range-cnt', {'asset_id': tsid_detail('统计营销轮次数的老歌')}, True, '补充 TSID 语义与返回值用途（cnt 即营销轮次数，可作 idx 参数取值上限）')
e(459, P + '/old/get-track-mkt-by-asset-id', {'asset_id': '歌曲资产 ID，即 TSID（前端表单『歌曲TSID』），返回该老歌的营销基础信息（各平台曲目映射、营销日期列表）；新增/编辑表单回显数据源；必填。'}, True, '补充 TSID 语义与接口用途（表单回显）')
e(452, P + '/old/get-year-detail', {'year': YEAR_D, 'plat_id': PLAT_D, 'asset_id': tsid_detail('查询年度明细的老歌')}, True, 'year 修正为 4 位年份数字，plat_id 修正为 0/3/43，asset_id 补 TSID 语义')
e(465, P + '/old/query-acct-detail', {'asset_id': '歌曲资产 ID，即 TSID（前端列表『TSID』列），返回该老歌的营销投放账号明细列表（参与类型、账号昵称、视频链接、报价、DOU+、账号类型）；必填。'}, True, '补充 TSID 语义与返回明细字段说明')
e(447, P + '/old/query-data', {'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'plat_id 修正为 0/3/43，dept_id 补字典来源，track_name 补模糊匹配语义')
e(457, P + '/old/query-mgt', {'year': YEAR_M, 'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'year 修正为 4 位年份数字，plat_id 修正为 0/3/43，track_name 补模糊匹配语义')
e(449, P + '/old/query-prog', {'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'plat_id 修正为 0/3/43，dept_id 补字典来源，track_name 补模糊匹配语义')
e(446, P + '/old/query-year-data', {'year': YEAR_Q, 'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'year 由错误的年份范围对象修正为单个 4 位年份数字，plat_id 修正为 0/3/43')
e(448, P + '/old/query-year-prog', {'year': YEAR_QP, 'dept_id': DEPT, 'plat_id': PLAT_Q, 'track_name': TRACK_Q}, True, 'year 修正为 4 位年份数字，plat_id 修正为 0/3/43，track_name 补模糊匹配语义')
e(467, P + '/query-dept', {}, False, '无参接口，param_desc 保持空对象不变')
e(466, P + '/query-third-track-by-asset-id-and-plat-id', {'plat_id': '第三方平台，查询歌曲在该平台的对应曲目；可选值：43(TME雷达)、3(网易云)，仅这两个平台有实现，传其它平台 ID 返回空列表；必填，正整数。', 'asset_id': '歌曲资产 ID，即 TSID（前端表单『歌曲TSID』），要查询平台曲目映射的歌曲；取值来自列表接口返回的 asset_id 字段；必填。'}, True, 'plat_id 由 43 平台通用对照修正为实际支持的 3/43，asset_id 补 TSID 语义与取值来源')

YEAR_BODY = '营销年份（KPI 归档年份），4 位年份数字，如 2024；应与开启营销时间所在年份一致，前端由年度 KPI 页进入管理页时携带的年份筛选值；必填。'
YEAR_BODY_EDIT = '营销年份（KPI 归档年份），4 位年份数字，如 2024；推广成本按该年份维度更新；必填。'
MKT_DATE = '歌曲开启营销时间，前端『歌曲开启营销时间』日期项；格式 yyyy-MM-dd，如 2024-06-01；必填。'
MKT_DATE_ARR = '各轮开启营销时间列表，前端『第N轮开启营销时间』项；元素格式 yyyy-MM-dd，至少 1 项，如 ["2024-05-01","2024-06-01"]；提交后整体覆盖该歌曲已有营销日期，未包含的旧日期会被移除；必填。'
PLAT_TRACK_ARR = '各投放平台与平台歌曲的映射列表，至少 1 项；每项为 {plat_id, third_id_arr}：plat_id 可选值 43(TME雷达)、3(网易云)（本模块仅统计这两个平台）；third_id_arr 为该平台对应第三方歌曲 ID 数组，取值来自 query-third-track-by-asset-id-and-plat-id 接口返回的 track_third_id 字段；必填。'
PLAT_TRACK_ARR_EDIT = '各投放平台与平台歌曲的映射列表，至少 1 项；每项为 {plat_id, third_id_arr}：plat_id 可选值 43(TME雷达)、3(网易云)（本模块仅统计这两个平台）；third_id_arr 为该平台对应第三方歌曲 ID 数组，取值来自 query-third-track-by-asset-id-and-plat-id 接口返回的 track_third_id 字段；提交后整体覆盖原映射；必填。'
FILE = '账号明细 Excel 文件（.xls/.xlsx），multipart 文件上传；读取第一个工作表，列顺序依次为：序号、参与类型、账号昵称、视频链接、报价、DOU+、账号类型；必填。'

def asset_post(kind):
    return '歌曲资产 ID，即 TSID（前端表单『歌曲TSID』）；须为该模块尚未录入营销 KPI 的' + kind + '（已录入会添加失败），且在网易云/TME雷达平台至少有一个对应平台歌曲；必填。'

def asset_upload(kind):
    return '账号明细归属的歌曲资产 ID，即 TSID，须为已录入营销 KPI 的' + kind + '；上传后整体覆盖该歌曲已有账号明细；必填。'

def asset_edit(kind):
    return '歌曲资产 ID，即 TSID，要编辑的' + kind + '；取值来自 query-mgt 管理列表返回的 asset_id 字段；必填。'

def promo_add(ex):
    return '推广成本，前端『推广成本』金额项；单位元，非负数、最多两位小数，如 ' + ex + '；填写需具备推广成本新增权限（mkt_kpi:promo_cost:add）；可选，不传则不记录成本。'

def promo_edit(ex):
    return '推广成本，前端『推广成本』金额项；单位元，非负数、最多两位小数，如 ' + ex + '；填写需具备推广成本编辑权限（mkt_kpi:promo_cost:edit）；可选，不传则不修改成本。'

e(442, P + '/new', {'year': YEAR_BODY, 'asset_id': asset_post('新歌'), 'mkt_date': MKT_DATE, 'promo_cost': promo_add('50000.00'), 'plat_track_arr': PLAT_TRACK_ARR}, True, 'year 修正为 4 位年份数字，plat_track_arr 补嵌套结构与 third_id_arr 取值来源，promo_cost 补单位与权限条件')
e(443, P + '/new/upload-acct-detail', {'file': FILE, 'asset_id': asset_upload('新歌')}, True, 'file 补充 Excel 列模板说明，asset_id 补 TSID 语义与整体覆盖行为')
e(462, P + '/old', {'year': YEAR_BODY, 'asset_id': asset_post('老歌'), 'mkt_date': MKT_DATE, 'promo_cost': promo_add('12000.50'), 'plat_track_arr': PLAT_TRACK_ARR}, True, 'year 修正为 4 位年份数字，plat_track_arr 补嵌套结构与取值来源，promo_cost 删除错误的元素上限描述并补单位与权限条件')
e(463, P + '/old/upload-acct-detail', {'file': FILE, 'asset_id': asset_upload('老歌')}, True, 'file 补充 Excel 列模板说明，asset_id 补 TSID 语义与整体覆盖行为')
e(441, P + '/new/edit-by-asset-id', {'year': YEAR_BODY_EDIT, 'asset_id': asset_edit('新歌'), 'promo_cost': promo_edit('50000.00'), 'mkt_date_arr': MKT_DATE_ARR, 'plat_track_arr': PLAT_TRACK_ARR_EDIT}, True, 'year 修正为 4 位年份数字，mkt_date_arr/plat_track_arr 补整体覆盖语义与取值来源，promo_cost 补单位与权限条件')
e(461, P + '/old/edit-by-asset-id', {'year': YEAR_BODY_EDIT, 'asset_id': asset_edit('老歌'), 'promo_cost': promo_edit('12500.50'), 'mkt_date_arr': MKT_DATE_ARR, 'plat_track_arr': PLAT_TRACK_ARR_EDIT}, True, 'year 修正为 4 位年份数字，mkt_date_arr/plat_track_arr 补整体覆盖语义与取值来源，promo_cost 补单位与权限条件')

OUT = r'e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output\param_desc_draft\task_50_result.json'
with open(OUT, 'w', encoding='utf-8') as f:
    json.dump(D, f, ensure_ascii=False, indent=2)
print('COUNT=', len(D))
