package com.aitdc.innovation;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import org.springframework.stereotype.Service;

@Service
public class InnovationContentService {

    private static final DateTimeFormatter MORNING_DATE_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy年MM月dd日");

    private static final Map<String, String> TOPIC_LABELS = Map.of(
            "tdc", "TDC系统使用",
            "copyright", "版权业务流程",
            "marketing", "营销推广",
            "ai-tdc", "AI-TDC智能助手"
    );

    public WeeklyReportContent buildWeeklyReport() {
        String content = "# AI周报\n\n"
                + "## 本周概览\n\n"
                + "- 欢迎使用AI-TDC智能工作台\n"
                + "- 本周为初始使用阶段，建议多尝试对话、知识库、Skill社区等功能\n\n"
                + "## 功能建议\n\n"
                + "- **知识库**：上传企业专业文档，提升AI回答准确性\n"
                + "- **Skill社区**：发现并安装有用的AI技能\n"
                + "- **数据沙箱**：连接TDC后可进行数据分析和看板制作\n"
                + "- **对话助手**：选择知识库后进行专业问答\n\n"
                + "## 下周规划\n\n"
                + "- 完善企业知识库建设\n"
                + "- 探索适合业务场景的Skill\n"
                + "- 积累工具使用数据以生成更精准的周报\n";
        return new WeeklyReportContent(content);
    }

    public OnboardingGuideContent buildOnboardingGuide(String topic) {
        String topicLabel = TOPIC_LABELS.getOrDefault(topic, topic);
        return new OnboardingGuideContent(topic, topicLabel, getFallbackGuide(topic));
    }

    public MorningBriefContent buildMorningBrief() {
        String date = LocalDate.now().format(MORNING_DATE_FORMATTER);
        String content = "# 音乐早报 - " + date + "\n\n"
                + "## 今日概览\n\n"
                + "- 系统运行正常\n"
                + "- 今日暂无实时榜单数据（TDC服务未连接）\n\n"
                + "## 建议\n\n"
                + "- 请连接TDC内网服务获取实时热歌榜和抖音趋势\n"
                + "- 可以上传企业文档到知识库，提升AI回答准确性\n";
        return new MorningBriefContent(date, content);
    }

    private String getFallbackGuide(String topic) {
        return switch (topic) {
            case "tdc" -> """
                    # 欢迎加入！TDC系统使用指南

                    ## 欢迎语
                    欢迎你！TDC（太合音乐数据中心）是我们公司核心的数据业务系统。

                    ## 核心概念
                    - **数据查询**：支持歌曲、艺人、版权等多维度数据检索
                    - **榜单分析**：查看热歌榜、抖音趋势等行业数据
                    - **权限管理**：根据岗位分配不同数据访问权限

                    ## 快速上手
                    1. 使用企业邮箱登录TDC系统
                    2. 从首页导航栏选择需要的功能模块
                    3. 首次使用建议先浏览帮助文档

                    ## 常见问题
                    - Q: 看不到某些数据？A: 请联系管理员开通权限
                    - Q: 数据导出限制？A: 单次导出有数量限制，可分批导出

                    祝你工作顺利！有问题随时在群里提问~
                    """;
            case "copyright" -> """
                    # 欢迎加入！版权业务流程指南

                    ## 欢迎语
                    欢迎你！版权是音乐行业的核心资产，让我们一起了解版权业务流程。

                    ## 核心概念
                    - **词曲版权**：包含作词、作曲的著作权
                    - **录音版权**：录音制品的邻接权
                    - **版权结算**：根据使用情况进行版税分配

                    ## 快速上手
                    1. 了解公司签约的版权资产目录
                    2. 熟悉版权查询和确权流程
                    3. 掌握版税结算基本规则

                    ## 常见问题
                    - Q: 如何确认一首歌的版权归属？A: 在版权系统中查询ISRC编码
                    - Q: 授权流程需要多久？A: 一般3-5个工作日

                    期待你在版权领域的成长！
                    """;
            case "marketing" -> """
                    # 欢迎加入！营销推广入门指南

                    ## 欢迎语
                    欢迎你！音乐营销是连接好音乐与听众的桥梁。

                    ## 核心概念
                    - **歌曲宣发**：新歌上线的全渠道推广
                    - **艺人营销**：艺人形象打造和粉丝运营
                    - **数据驱动**：基于流媒体数据调整营销策略

                    ## 快速上手
                    1. 熟悉公司旗下艺人及发片计划
                    2. 了解各大音乐平台和短视频平台规则
                    3. 学习使用数据分析工具评估营销效果

                    ## 常见问题
                    - Q: 如何判断一首歌有没有爆火潜力？A: 关注短视频BGM使用率和流媒体曲线
                    - Q: 营销预算如何分配？A: 根据歌曲类型和目标受众精准投放

                    期待你的创意打造下一首爆款！
                    """;
            default -> """
                    # 欢迎使用AI-TDC智能助手！

                    ## 欢迎语
                    你好！欢迎来到AI-TDC，这是太合音乐专为员工打造的AI智能工作台。

                    ## 核心功能
                    - **智能对话**：与AI助手交流，解答工作中的问题
                    - **知识库**：上传和查询企业专业文档
                    - **Skill社区**：发现和安装AI扩展技能
                    - **数据沙箱**：安全地进行数据分析

                    ## 快速上手
                    1. 从左侧菜单选择你需要的功能
                    2. 可以先去「知识库」看看有哪些企业资料
                    3. 去「Skill社区」逛逛，安装一些实用技能
                    4. 在「对话」页面开始你的第一次AI交流

                    ## 常见问题
                    - Q: AI回答不准确怎么办？A: 可以上传相关文档到知识库，AI会基于知识库回答
                    - Q: 数据安全吗？A: 数据沙箱采用Schema隔离，你的数据是安全的

                    祝你使用愉快，工作高效！有任何建议欢迎反馈~
                    """;
        };
    }

    public record WeeklyReportContent(String content) {
    }

    public record OnboardingGuideContent(String topic, String topicLabel, String content) {
    }

    public record MorningBriefContent(String date, String content) {
    }
}
