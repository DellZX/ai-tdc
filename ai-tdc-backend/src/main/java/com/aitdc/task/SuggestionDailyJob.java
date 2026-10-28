package com.aitdc.task;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.aitdc.service.suggestion.SuggestionService;

/**
 * 建议词每日生成任务：每晚调 LLM 按全量能力清单批量生成一批建议词入库（source=ai）。
 *
 * <p>替代原"用户请求时实时生成"链路（实时生成太慢）：
 * 查询接口改为纯查表 + 曝光/点击去重，本任务负责补充新鲜词；
 * 生成与入库逻辑在 SuggestionService.generateBatchNow（管理端"立即生成"接口共用）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-28
 */
@Component
public class SuggestionDailyJob {

    private static final Logger log = LoggerFactory.getLogger(SuggestionDailyJob.class);

    private final SuggestionService suggestionService;

    public SuggestionDailyJob(SuggestionService suggestionService) {
        this.suggestionService = suggestionService;
    }

    /** 每天凌晨 2 点生成当日建议词批次 */
    @Scheduled(cron = "0 0 2 * * ?")
    public void generateDailySuggestions() {
        int count = suggestionService.generateBatchNow().size();
        log.info("Suggestion daily job done: inserted={}", count);
    }
}
